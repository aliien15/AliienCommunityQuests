package quests;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import be.seeseemelk.mockbukkit.MockBukkit;

import com.aliiensmp.aliienCommunityQuests.AliienCommunityQuests;
import com.aliiensmp.aliienCommunityQuests.config.records.ActiveQuestState;
import com.aliiensmp.aliienCommunityQuests.enums.ObjectiveType;
import com.aliiensmp.aliienCommunityQuests.manager.QuestManager;

import io.papermc.paper.event.player.PlayerTradeEvent;

import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.*;
import org.bukkit.event.HandlerList;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

class QuestEventTest extends QuestFixture {
    final AliienCommunityQuests plugin = mock(AliienCommunityQuests.class);

    @BeforeEach
    void registerPluginListeners() {
        var host = MockBukkit.createMockPlugin();
        when(plugin.getPluginLoader()).thenReturn(host.getPluginLoader());
        when(plugin.getName()).thenReturn("AliienCommunityQuests");
        when(plugin.getServer()).thenReturn(server);
        when(plugin.isEnabled()).thenReturn(true);
        doCallRealMethod().when(plugin).registerListeners();
        plugin.registerListeners();
    }

    @AfterEach
    void unregisterPluginListeners() {
        HandlerList.unregisterAll(plugin);
    }

    private ActiveQuestState track(ObjectiveType type, String target) {
        var state =
                new ActiveQuestState(
                        new HashMap<>(Map.of("goal", 0)), new HashMap<>(), Long.MAX_VALUE);
        QuestManager.ACTIVE_QUESTS.put("quest", state);
        QuestManager.LISTENER_CACHE.put(
                type,
                Map.of(
                        target,
                        List.of(new QuestManager.ActiveObjectiveContext("quest", "goal", 100))));
        return state;
    }

    private void assertCredit(ActiveQuestState state, Player player, int expected) {
        assertEquals(expected, state.objectiveProgress().get("goal"));
        assertEquals(Map.of(player.getUniqueId(), expected), state.participantsWithContributions());
    }

    @Test
    void craftingCountsOneRecipeNormallyAndTheLimitingIngredientOnShiftClick() {
        var state = track(ObjectiveType.ITEM_CRAFT, "STICK");
        var player = server.addPlayer();
        var event = mock(CraftItemEvent.class);
        when(event.getHandlers()).thenReturn(CraftItemEvent.getHandlerList());
        var inventory = mock(CraftingInventory.class);
        when(event.getWhoClicked()).thenReturn(player);
        when(event.getInventory()).thenReturn(inventory);
        when(inventory.getMatrix())
                .thenReturn(
                        new ItemStack[] {
                            new ItemStack(Material.OAK_PLANKS, 5),
                            null,
                            new ItemStack(Material.AIR),
                            new ItemStack(Material.OAK_PLANKS, 2)
                        });
        server.getPluginManager().callEvent(event);
        assertTrue(state.participantsWithContributions().isEmpty());
        when(event.getCurrentItem()).thenReturn(new ItemStack(Material.STICK, 4));
        server.getPluginManager().callEvent(event);
        assertCredit(state, player, 4);
        when(event.isShiftClick()).thenReturn(true);
        server.getPluginManager().callEvent(event);
        assertCredit(state, player, 12);
    }

    @Test
    void fishingRequiresLandedItemAndCountsEachCatchOnce() {
        var state = track(ObjectiveType.PLAYER_FISH, "COD");
        var player = server.addPlayer();
        var hook = mock(FishHook.class);
        var item = mock(Item.class);
        when(item.getItemStack()).thenReturn(new ItemStack(Material.COD, 3));
        server.getPluginManager()
                .callEvent(new PlayerFishEvent(player, item, hook, PlayerFishEvent.State.BITE));
        server.getPluginManager()
                .callEvent(
                        new PlayerFishEvent(
                                player, player, hook, PlayerFishEvent.State.CAUGHT_FISH));
        assertTrue(state.participantsWithContributions().isEmpty());
        server.getPluginManager()
                .callEvent(
                        new PlayerFishEvent(player, item, hook, PlayerFishEvent.State.CAUGHT_FISH));
        assertCredit(state, player, 1);
    }

    @Test
    void breedingRequiresPlayerBreederAndUsesOffspringSpecies() {
        var state = track(ObjectiveType.BREEDING, "MULE");
        var breeder = server.addPlayer();
        var offspring = mock(Mule.class);
        when(offspring.getType()).thenReturn(EntityType.MULE);
        var horse = mock(Horse.class);
        var donkey = mock(Donkey.class);
        server.getPluginManager()
                .callEvent(new EntityBreedEvent(offspring, horse, donkey, null, null, 0));
        assertTrue(state.participantsWithContributions().isEmpty());
        server.getPluginManager()
                .callEvent(new EntityBreedEvent(offspring, horse, donkey, breeder, null, 0));
        assertCredit(state, breeder, 1);
    }

    @Test
    void environmentalDeathIsIgnoredAndPlayerKillUsesVictimSpecies() {
        var state = track(ObjectiveType.ENTITY_KILL, "ZOMBIE");
        var killer = server.addPlayer();
        var zombie = mock(Zombie.class);
        when(zombie.getType()).thenReturn(EntityType.ZOMBIE);
        var event = new EntityDeathEvent(zombie, mock(DamageSource.class), List.of());
        server.getPluginManager().callEvent(event);
        assertTrue(state.participantsWithContributions().isEmpty());
        when(zombie.getKiller()).thenReturn(killer);
        server.getPluginManager().callEvent(event);
        assertCredit(state, killer, 1);
    }

    @Test
    void tamingCreditsOwnerForTamedSpecies() {
        var state = track(ObjectiveType.TAMING, "WOLF");
        var owner = server.addPlayer();
        var wolf = mock(Wolf.class);
        when(wolf.getType()).thenReturn(EntityType.WOLF);
        server.getPluginManager().callEvent(new EntityTameEvent(wolf, owner));
        assertCredit(state, owner, 1);
    }

    @Test
    void enchantingCreditsItemTypeToEnchanter() {
        var state = track(ObjectiveType.ENCHANTING, "IRON_PICKAXE");
        var player = server.addPlayer();
        var event = mock(EnchantItemEvent.class);
        when(event.getHandlers()).thenReturn(EnchantItemEvent.getHandlerList());
        when(event.getEnchanter()).thenReturn(player);
        when(event.getItem()).thenReturn(new ItemStack(Material.IRON_PICKAXE));
        server.getPluginManager().callEvent(event);
        assertCredit(state, player, 1);
    }

    @Test
    void tradingCreditsResultQuantityRegardlessOfPrice() {
        var state = track(ObjectiveType.VILLAGER_TRADING, "BREAD");
        var trader = server.addPlayer();
        var recipe = new MerchantRecipe(new ItemStack(Material.BREAD, 6), 5);
        recipe.addIngredient(new ItemStack(Material.EMERALD, 2));
        server.getPluginManager()
                .callEvent(new PlayerTradeEvent(trader, mock(Villager.class), recipe, true, true));
        assertCredit(state, trader, 6);
    }
}
