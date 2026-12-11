package quests;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.inventory.InventoryMock;

import com.aliiensmp.aliienCommunityQuests.AliienCommunityQuests;
import com.aliiensmp.aliienCommunityQuests.commands.PlayerCommands;
import com.aliiensmp.aliienCommunityQuests.config.*;
import com.aliiensmp.aliienCommunityQuests.config.records.ActiveQuestState;
import com.aliiensmp.aliienCommunityQuests.database.DatabaseProvider;
import com.aliiensmp.aliienCommunityQuests.manager.QuestManager;
import com.aliiensmp.aliienCommunityQuests.menu.Menu;
import com.aliiensmp.core.menu.MenuHolder;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.junit.jupiter.api.*;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

class QuestMenuTest extends QuestFixture {
    final List<Integer> originalSlots = MainMenu.QUEST_SLOTS;
    final ArrayDeque<Consumer<ScheduledTask>> tasks = new ArrayDeque<>();
    final DatabaseProvider database = mock(DatabaseProvider.class);
    final AliienCommunityQuests plugin = mock(AliienCommunityQuests.class);
    final Player player = mock(Player.class);
    final UUID viewer = UUID.randomUUID();
    final Menu menu = new Menu(plugin);
    Inventory inventory;

    @Override
    ServerMock createServer() {
        // MockBukkit 3 implements the string-title chest factory only.
        return MockBukkit.mock(
                new ServerMock() {
                    @Override
                    public InventoryMock createInventory(
                            InventoryHolder owner, int size, Component title) {
                        return createInventory(
                                owner,
                                size,
                                PlainTextComponentSerializer.plainText().serialize(title));
                    }
                });
    }

    @BeforeEach
    void configureMenu() throws Exception {
        var scheduler = mock(EntityScheduler.class);
        when(player.getUniqueId()).thenReturn(viewer);
        when(player.getName()).thenReturn("Alex");
        when(player.getScheduler()).thenReturn(scheduler);
        when(plugin.getDatabaseProvider()).thenReturn(database);
        when(scheduler.run(eq(plugin), any(), isNull()))
                .thenAnswer(
                        call -> {
                            tasks.add(call.getArgument(1));
                            return null;
                        });
        when(player.openInventory(any(Inventory.class)))
                .thenAnswer(
                        call -> {
                            inventory = call.getArgument(0);
                            return null;
                        });
        when(database.getPendingRewards(viewer))
                .thenReturn(CompletableFuture.completedFuture(List.of("reward %player%")));
        MainMenu.QUEST_SLOTS = List.of(10, 10, 99);
        MainMenu.load(
                config(
                        """
                        items:
                          prev: {action: PREVIOUS_PAGE, slots: [0], name: 'Page %target_page%'}
                          next: {action: NEXT_PAGE, slots: [8], name: 'Page %target_page%'}
                          stash: {action: REWARDS, slots: [4], name: 'Stash %pending_rewards%'}
                        """));
        Formatting.load(config("actions: {BLOCK_BREAK: Mine}"));
        Quests.load(
                config(
                        """
                        quests:
                          inactive: {menu-options: {material: COAL}}
                          quarry:
                            settings: {objective-format: '%target% %current%/%amount%'}
                            menu-options:
                              material: IRON_ORE
                              name: 'Share %contribution%'
                              lore: ['%active_objectives%', 'Goal %amount_mine%']
                            objectives:
                              mine: {type: BLOCK_BREAK, target: IRON_ORE, amount: 8}
                              spare: {type: BLOCK_BREAK, target: COAL_ORE, amount: 100}
                          forest: {menu-options: {material: OAK_LOG}}
                        """));
        QuestManager.ACTIVE_QUESTS.put(
                "forest", new ActiveQuestState(Map.of(), Map.of(), Long.MAX_VALUE));
        QuestManager.ACTIVE_QUESTS.put(
                "quarry",
                new ActiveQuestState(Map.of("mine", 3), Map.of(viewer, 2), Long.MAX_VALUE));
    }

    @AfterEach
    void restoreMenu() throws Exception {
        MainMenu.QUEST_SLOTS = originalSlots;
        MainMenu.ITEMS_LIST.clear();
        Formatting.load(config("{}"));
    }

    private void open(int page) {
        menu.open(player, page);
        tasks.remove().accept(null);
    }

    private void click(int slot) {
        var holder = assertInstanceOf(MenuHolder.class, inventory.getHolder());
        holder.getGui().getItems().get(slot).action().accept(mock(InventoryClickEvent.class));
        tasks.remove().accept(null);
    }

    private String name(int slot) {
        return PlainTextComponentSerializer.plainText()
                .serialize(inventory.getItem(slot).getItemMeta().displayName());
    }

    @Test
    void questCardShowsOnlySelectedObjectivesAndViewersShare() {
        new PlayerCommands(plugin).onDefault(player);
        tasks.remove().accept(null);
        assertEquals(Material.IRON_ORE, inventory.getItem(10).getType());
        assertEquals("Share 25.00", name(10));
        var lore =
                inventory.getItem(10).getItemMeta().lore().stream()
                        .map(PlainTextComponentSerializer.plainText()::serialize)
                        .toList();
        assertEquals(List.of("Mine Iron Ore 3/8", "Goal 8"), lore);
        assertEquals("Stash 1", name(4));
    }

    @Test
    void pageBoundsAndNavigationUseDistinctValidSlotsAndConfiguredQuestOrder() {
        open(999);
        assertEquals(Material.OAK_LOG, inventory.getItem(10).getType());
        assertNull(inventory.getItem(8));
        assertEquals("Page 1", name(0));
        click(0);
        assertEquals(Material.IRON_ORE, inventory.getItem(10).getType());
        assertNull(inventory.getItem(0));
        assertEquals("Page 2", name(8));
        click(8);
        assertEquals(Material.OAK_LOG, inventory.getItem(10).getType());
    }

    @Test
    void claimDispatchesCommandsAndRefreshesCountAfterDeletionCompletes() {
        var platform = mock(Server.class);
        when(plugin.getServer()).thenReturn(platform);
        when(platform.getConsoleSender()).thenReturn(server.getConsoleSender());
        var deletion = new CompletableFuture<Boolean>();
        when(database.clearPendingRewards(viewer)).thenReturn(deletion);
        open(1);
        click(4);
        verify(platform).dispatchCommand(server.getConsoleSender(), "reward Alex");
        verify(database).clearPendingRewards(viewer);
        assertTrue(tasks.isEmpty());
        when(database.getPendingRewards(viewer))
                .thenReturn(CompletableFuture.completedFuture(List.of()));
        deletion.complete(true);
        tasks.remove().accept(null);
        assertEquals("Stash 0", name(4));
        click(4);
        verify(database, times(1)).clearPendingRewards(viewer);
        verify(platform, times(1)).dispatchCommand(any(), anyString());
    }
}
