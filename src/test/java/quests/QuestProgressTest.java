package quests;

import static org.junit.jupiter.api.Assertions.*;

import be.seeseemelk.mockbukkit.MockBukkit;

import com.aliiensmp.aliienCommunityQuests.config.records.ActiveQuestState;
import com.aliiensmp.aliienCommunityQuests.enums.ObjectiveType;
import com.aliiensmp.aliienCommunityQuests.listeners.BlockBreakListener;
import com.aliiensmp.aliienCommunityQuests.listeners.SmeltingListener;
import com.aliiensmp.aliienCommunityQuests.manager.QuestManager;

import org.bukkit.Material;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

class QuestProgressTest extends QuestFixture {
    @Test
    void creditsOnlyMatchingOreToThePlayerWhoMinedIt() {
        var state =
                new ActiveQuestState(
                        new HashMap<>(Map.of("mine", 0)), new HashMap<>(), Long.MAX_VALUE);
        QuestManager.ACTIVE_QUESTS.put("quarry", state);
        QuestManager.LISTENER_CACHE.put(
                ObjectiveType.BLOCK_BREAK,
                Map.of(
                        "IRON_ORE",
                        List.of(new QuestManager.ActiveObjectiveContext("quarry", "mine", 37))));
        var block = server.addSimpleWorld("quarry").getBlockAt(1, 64, 1);
        var player = server.addPlayer();
        var listener = new BlockBreakListener(null);
        block.setType(Material.STONE);
        listener.onBlockBreak(new BlockBreakEvent(block, player));
        assertEquals(0, state.objectiveProgress().get("mine"));
        assertTrue(state.participantsWithContributions().isEmpty());
        block.setType(Material.DEEPSLATE_IRON_ORE);
        listener.onBlockBreak(new BlockBreakEvent(block, player));
        assertEquals(1, state.objectiveProgress().get("mine"));
        assertEquals(Map.of(player.getUniqueId(), 1), state.participantsWithContributions());
    }

    @Test
    void smeltingCreditsEachPlayerOnlyForIngotsStillNeeded() {
        var state =
                new ActiveQuestState(
                        new HashMap<>(Map.of("smelt", 0)), new HashMap<>(), Long.MAX_VALUE);
        QuestManager.ACTIVE_QUESTS.put("foundry", state);
        QuestManager.LISTENER_CACHE.put(
                ObjectiveType.SMELTING,
                Map.of(
                        "IRON_INGOT",
                        List.of(new QuestManager.ActiveObjectiveContext("foundry", "smelt", 5))));
        var events = server.getPluginManager();
        events.registerEvents(new SmeltingListener(null), MockBukkit.createMockPlugin());
        var furnace = server.addSimpleWorld("foundry").getBlockAt(1, 64, 1);
        furnace.setType(Material.FURNACE);
        var first = server.addPlayer();
        var second = server.addPlayer();

        events.callEvent(new FurnaceExtractEvent(first, furnace, Material.IRON_INGOT, 3, 0));
        events.callEvent(new FurnaceExtractEvent(second, furnace, Material.IRON_INGOT, 4, 0));
        events.callEvent(new FurnaceExtractEvent(first, furnace, Material.IRON_INGOT, 1, 0));

        assertEquals(5, state.objectiveProgress().get("smelt"));
        assertEquals(
                Map.of(first.getUniqueId(), 3, second.getUniqueId(), 2),
                state.participantsWithContributions());
    }
}
