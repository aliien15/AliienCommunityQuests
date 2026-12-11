package quests;

import static org.junit.jupiter.api.Assertions.*;

import com.aliiensmp.aliienCommunityQuests.config.Formatting;
import com.aliiensmp.aliienCommunityQuests.config.Quests;
import com.aliiensmp.aliienCommunityQuests.config.records.Objective;
import com.aliiensmp.aliienCommunityQuests.enums.ObjectiveType;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class QuestConfigTest extends QuestFixture {
    @Test
    void loadsOwnerDefinedQuestAndRefreshesTargetLabels() throws Exception {
        Quests.load(
                config(
                        """
                        quests:
                          quarry:
                            menu-options: {name: Quarry Day, material: IRON_PICKAXE}
                            objectives:
                              mine: {type: BLOCK_BREAK, target: IRON_ORE, amount: 37}
                        """));
        var quest = Quests.QUEST_LIST.getFirst();
        assertEquals("quarry", quest.id());
        assertEquals("Quarry Day", quest.name());
        assertEquals(Material.IRON_PICKAXE, quest.material());
        var objective = quest.objectives().getFirst();
        assertEquals(37, objective.amount());
        Formatting.load(
                config(
                        """
                        actions: {BLOCK_BREAK: Excavate}
                        targets: {IRON_ORE: Quarry Iron}
                        """));
        assertEquals("Excavate Quarry Iron", Formatting.formatObjective(objective));
        Formatting.load(config("unlisted-target-format: LOWERCASE"));
        assertEquals("Complete iron ore", Formatting.formatObjective(objective));
        Quests.load(config("quests: {}"));
        assertTrue(Quests.QUEST_LIST.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
        "raw, iRon_ORE_2",
        "UPPERCASE, IRON ORE 2",
        "small_caps, ɪʀᴏɴ ᴏʀᴇ 2",
        "unknown, Iron Ore 2"
    })
    void formatsUnlistedTargetsAndIgnoresUnrecognizedActionKeys(String style, String expected)
            throws Exception {
        Formatting.load(
                config(
                        "unlisted-target-format: "
                                + style
                                + "\nactions: {bogus: Ignore, block_break: Cut}"));
        var objective = new Objective("mine", ObjectiveType.BLOCK_BREAK, "iRon_ORE_2", 3);
        assertEquals("Cut " + expected, Formatting.formatObjective(objective));
    }
}
