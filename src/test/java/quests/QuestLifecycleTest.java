package quests;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aliiensmp.aliienCommunityQuests.AliienCommunityQuests;
import com.aliiensmp.aliienCommunityQuests.commands.AdminCommands;
import com.aliiensmp.aliienCommunityQuests.config.Messages;
import com.aliiensmp.aliienCommunityQuests.config.Quests;
import com.aliiensmp.aliienCommunityQuests.config.records.ActiveQuestState;
import com.aliiensmp.aliienCommunityQuests.database.DatabaseProvider;
import com.aliiensmp.aliienCommunityQuests.enums.ObjectiveType;
import com.aliiensmp.aliienCommunityQuests.listeners.ConsumingListener;
import com.aliiensmp.aliienCommunityQuests.manager.QuestManager;

import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;

import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

class QuestLifecycleTest extends QuestFixture {
    final AliienCommunityQuests plugin = mock(AliienCommunityQuests.class);
    final DatabaseProvider database = mock(DatabaseProvider.class);
    final GlobalRegionScheduler scheduler = mock(GlobalRegionScheduler.class);
    final Server platform = mock(Server.class);
    final LinkedBlockingDeque<Consumer<ScheduledTask>> nextTick = new LinkedBlockingDeque<>();

    @BeforeEach
    void configure() throws Exception {
        when(plugin.getServer()).thenReturn(platform);
        when(platform.getGlobalRegionScheduler()).thenReturn(scheduler);
        when(plugin.getDatabaseProvider()).thenReturn(database);
        when(scheduler.run(eq(plugin), any()))
                .thenAnswer(
                        call -> {
                            nextTick.add(call.getArgument(1));
                            return null;
                        });
        Quests.load(
                config(
                        """
                        quests:
                          feast:
                            settings: {duration: 1h, objectives-amount: 2}
                            objectives:
                              eat: {type: CONSUMING, target: bread, amount: 80}
                              fish: {type: PLAYER_FISH, target: COD, amount: 5}
                              mine: {type: BLOCK_BREAK, target: STONE, amount: 10}
                            rewards: ['reward %player%']
                            rewards-top: ['bonus %player%']
                        """));
    }

    private ActiveQuestState saved(int eaten, long deadline) {
        return new ActiveQuestState(new HashMap<>(Map.of("eat", eaten)), new HashMap<>(), deadline);
    }

    private QuestManager restore(Map<String, ActiveQuestState> saves) {
        var manager = new QuestManager(plugin, new HashMap<>(saves));
        when(plugin.getQuestManager()).thenReturn(manager);
        return manager;
    }

    private void runPeriodic(long period) {
        ArgumentCaptor<Consumer<ScheduledTask>> task = ArgumentCaptor.captor();
        verify(scheduler).runAtFixedRate(eq(plugin), task.capture(), eq(20L), eq(period));
        task.getValue().accept(null);
    }

    @Test
    void restorePurgesDeletedQuestAndClampsOnlySelectedObjectives() {
        var state = saved(90, Long.MAX_VALUE);
        restore(Map.of("feast", state, "deleted", saved(1, 0)));
        verify(database).clearActiveQuestBackup("deleted");
        assertEquals(Set.of("feast"), QuestManager.ACTIVE_QUESTS.keySet());
        assertEquals(Map.of("eat", 80), state.objectiveProgress());
        assertEquals(
                Set.of("BREAD"), QuestManager.LISTENER_CACHE.get(ObjectiveType.CONSUMING).keySet());
        assertTrue(QuestManager.LISTENER_CACHE.get(ObjectiveType.PLAYER_FISH).isEmpty());
    }

    @Test
    void generationSelectsDistinctObjectivesAndPreservesAnExistingRound() {
        var manager = restore(Map.of());
        long before = System.currentTimeMillis();
        manager.generateMissingQuests();
        var state = QuestManager.ACTIVE_QUESTS.get("feast");
        assertEquals(2, state.objectiveProgress().size());
        assertTrue(Set.of("eat", "fish", "mine").containsAll(state.objectiveProgress().keySet()));
        assertTrue(state.objectiveProgress().values().stream().allMatch(amount -> amount == 0));
        assertTrue(state.endTime() >= before + 3_600_000L);
        assertTrue(state.endTime() <= System.currentTimeMillis() + 3_600_000L);
        manager.generateMissingQuests();
        assertSame(state, QuestManager.ACTIVE_QUESTS.get("feast"));
        verify(database)
                .saveActiveQuest("feast", state.objectiveProgress(), Map.of(), state.endTime());
        verify(plugin).broadcastQuestMessage(Messages.QUEST_STARTED);
    }

    @Test
    void rotationReplacesExpiredRoundAndDoesNotExpireFreshRound() {
        var expired = saved(12, 0);
        restore(Map.of("feast", expired));
        runPeriodic(20L);
        var fresh = QuestManager.ACTIVE_QUESTS.get("feast");
        assertNotSame(expired, fresh);
        assertTrue(fresh.endTime() > System.currentTimeMillis());
        runPeriodic(20L);
        assertSame(fresh, QuestManager.ACTIVE_QUESTS.get("feast"));
        verify(database).clearActiveQuestBackup("feast");
        verify(plugin).broadcastQuestMessage(Messages.QUEST_ENDED);
    }

    @Test
    void periodicBackupIncludesOutstandingProgressContributorsAndDeadline() {
        var state = saved(7, Long.MAX_VALUE);
        var contributor = UUID.randomUUID();
        state.participantsWithContributions().put(contributor, 7);
        restore(Map.of("feast", state));
        runPeriodic(6000L);
        verify(database)
                .saveActiveQuest("feast", Map.of("eat", 7), Map.of(contributor, 7), Long.MAX_VALUE);
    }

    @Test
    void completionRewardsThresholdPlayerOnlineAndQueuesBothRewardsForOfflineLeader() {
        var finisher = server.addPlayer();
        var leader = UUID.randomUUID();
        var belowThreshold = UUID.randomUUID();
        var state = saved(79, Long.MAX_VALUE);
        state.participantsWithContributions().put(leader, 77);
        state.participantsWithContributions().put(belowThreshold, 1);
        state.participantsWithContributions().put(finisher.getUniqueId(), 1);
        restore(Map.of("feast", state));
        when(platform.getPlayer(finisher.getUniqueId())).thenReturn(finisher);
        when(platform.getConsoleSender()).thenReturn(server.getConsoleSender());
        var deletion = new CompletableFuture<Boolean>();
        when(database.clearActiveQuestBackup("feast")).thenReturn(deletion);

        new ConsumingListener(plugin)
                .onConsuming(new PlayerItemConsumeEvent(finisher, new ItemStack(Material.BREAD)));
        assertTrue(QuestManager.ACTIVE_QUESTS.isEmpty());
        assertTrue(QuestManager.LISTENER_CACHE.get(ObjectiveType.CONSUMING).isEmpty());
        verify(plugin).broadcastQuestMessage(Messages.QUEST_COMPLETED);
        assertTrue(nextTick.isEmpty());
        deletion.complete(true);
        nextTick.remove().accept(null);
        verify(platform).dispatchCommand(server.getConsoleSender(), "reward " + finisher.getName());
        verify(database).grantRewards(Set.of(leader), "reward %player%");
        verify(database).grantRewards(Set.of(leader), "bonus %player%");
        verify(database, never()).grantRewards(eq(Set.of(belowThreshold)), anyString());
        nextTick.remove().accept(null);
        assertNotSame(state, QuestManager.ACTIVE_QUESTS.get("feast"));
        assertTrue(QuestManager.ACTIVE_QUESTS.containsKey("feast"));
    }

    @Test
    void oneEventAdvancesTwoActiveQuestsAndASecondSelectedObjectiveKeepsRoundOpen()
            throws Exception {
        Quests.load(
                config(
                        """
                        quests:
                          feast:
                            objectives:
                              eat: {type: CONSUMING, target: BREAD, amount: 1}
                              drink: {type: CONSUMING, target: MILK_BUCKET, amount: 1}
                          bakery:
                            objectives:
                              sample: {type: CONSUMING, target: bread, amount: 4}
                        """));
        var feast = saved(0, Long.MAX_VALUE);
        feast.objectiveProgress().put("drink", 0);
        var bakery =
                new ActiveQuestState(
                        new HashMap<>(Map.of("sample", 1)), new HashMap<>(), Long.MAX_VALUE);
        var manager = restore(Map.of("feast", feast, "bakery", bakery));
        var player = server.addPlayer();
        var listener = new ConsumingListener(plugin);
        var event = new PlayerItemConsumeEvent(player, new ItemStack(Material.BREAD));
        listener.onConsuming(event);
        assertEquals(Map.of("eat", 1, "drink", 0), feast.objectiveProgress());
        assertEquals(Map.of("sample", 2), bakery.objectiveProgress());
        verifyNoInteractions(database);

        QuestManager.ACTIVE_QUESTS.remove("bakery");
        manager.rebuildListenerCache();
        listener.onConsuming(event);
        assertEquals(Map.of(player.getUniqueId(), 1), bakery.participantsWithContributions());
        assertEquals(
                List.of(new QuestManager.ActiveObjectiveContext("feast", "eat", 1)),
                QuestManager.LISTENER_CACHE.get(ObjectiveType.CONSUMING).get("BREAD"));
    }

    @Test
    void failedBackupDeletionPreventsCompletionPayoutAndRegeneration() {
        var state = saved(79, Long.MAX_VALUE);
        restore(Map.of("feast", state));
        when(database.clearActiveQuestBackup("feast"))
                .thenReturn(
                        CompletableFuture.failedFuture(new IllegalStateException("write failed")));
        var player = server.addPlayer();
        new ConsumingListener(plugin)
                .onConsuming(new PlayerItemConsumeEvent(player, new ItemStack(Material.BREAD)));
        verify(database).clearActiveQuestBackup("feast");
        verifyNoMoreInteractions(database);
        assertTrue(nextTick.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reloadRebuildsListenerTargetsOnlyWhenConfigurationLoads(boolean success) throws Exception {
        restore(Map.of("feast", saved(7, Long.MAX_VALUE)));
        var revised =
                config(
                        """
                        quests:
                          feast:
                            objectives:
                              eat: {type: CONSUMING, target: CARROT, amount: 80}
                        """);
        when(plugin.loadConfig())
                .thenAnswer(
                        call -> {
                            // A later config file can fail after quests.yml has loaded.
                            Quests.load(revised);
                            return success;
                        });
        var console = server.getConsoleSender();
        new AdminCommands(plugin).onReload(console);
        var reply = nextTick.poll(5, TimeUnit.SECONDS);
        assertNotNull(reply, "Reload did not schedule its reply");
        reply.accept(null);
        assertTrue(console.nextMessage().contains(Messages.RELOAD_RELOADING));
        assertTrue(
                console.nextMessage()
                        .contains(success ? Messages.RELOAD_SUCCESS : Messages.RELOAD_FAIL));
        assertEquals(
                Set.of(success ? "CARROT" : "BREAD"),
                QuestManager.LISTENER_CACHE.get(ObjectiveType.CONSUMING).keySet());
        assertEquals(Map.of("eat", 7), QuestManager.ACTIVE_QUESTS.get("feast").objectiveProgress());
    }

    @Test
    void resetAllWaitsForEveryBackupDeletionBeforeGenerating() {
        restore(Map.of("feast", saved(1, Long.MAX_VALUE)));
        QuestManager.ACTIVE_QUESTS.put("second", saved(2, Long.MAX_VALUE));
        var first = new CompletableFuture<Boolean>();
        var second = new CompletableFuture<Boolean>();
        when(database.clearActiveQuestBackup("feast")).thenReturn(first);
        when(database.clearActiveQuestBackup("second")).thenReturn(second);
        new AdminCommands(plugin).onQuestResetAll(server.getConsoleSender());
        assertTrue(QuestManager.ACTIVE_QUESTS.isEmpty());
        first.complete(true);
        assertTrue(nextTick.isEmpty());
        second.complete(true);
        nextTick.remove().accept(null);
        assertEquals(Set.of("feast"), QuestManager.ACTIVE_QUESTS.keySet());
    }
}
