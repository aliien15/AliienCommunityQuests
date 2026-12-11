package probe;

import com.aliiensmp.aliienCommunityQuests.AliienCommunityQuests;
import com.aliiensmp.aliienCommunityQuests.config.records.ActiveQuestState;
import com.aliiensmp.aliienCommunityQuests.manager.QuestManager;
import com.google.gson.Gson;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class QuestsProbe extends JavaPlugin {
    private final Map<String, Boolean> assertions = new LinkedHashMap<>();
    private ActiveQuestState original;
    private String questId;

    @Override
    public void onEnable() {
        var plugin = JavaPlugin.getPlugin(AliienCommunityQuests.class);
        Bukkit.getGlobalRegionScheduler()
                .runAtFixedRate(
                        this,
                        task -> {
                            try {
                                if (!plugin.isEnabled())
                                    throw new IllegalStateException("Quest plugin disabled");
                                if (plugin.getQuestManager() == null) return;
                                if (original == null) {
                                    var entry =
                                            QuestManager.ACTIVE_QUESTS.entrySet().iterator().next();
                                    questId = entry.getKey();
                                    original = entry.getValue();
                                    assertions.put(
                                            "generatedObjectives",
                                            !original.objectiveProgress().isEmpty());
                                    assertions.put(
                                            "commandRegistered",
                                            Bukkit.dispatchCommand(
                                                    Bukkit.getConsoleSender(),
                                                    "cq admin reset unknown-probe-quest"));
                                    assertions.put(
                                            "unknownResetPreservesQuest",
                                            original == QuestManager.ACTIVE_QUESTS.get(questId));
                                    Bukkit.dispatchCommand(
                                            Bukkit.getConsoleSender(), "cq admin reset " + questId);
                                    assertions.put(
                                            "resetRemovedQuest",
                                            !QuestManager.ACTIVE_QUESTS.containsKey(questId));
                                    return;
                                }
                                var replacement = QuestManager.ACTIVE_QUESTS.get(questId);
                                if (replacement == null) return;
                                assertions.put(
                                        "regeneratedQuest",
                                        replacement != original
                                                && !replacement.objectiveProgress().isEmpty()
                                                && replacement.objectiveProgress().values().stream()
                                                        .allMatch(n -> n == 0));
                                task.cancel();
                                finish(
                                        assertions.values().stream()
                                                .allMatch(Boolean::booleanValue));
                            } catch (Throwable failure) {
                                getLogger()
                                        .log(
                                                java.util.logging.Level.SEVERE,
                                                "Quest probe failed",
                                                failure);
                                task.cancel();
                                finish(false);
                            }
                        },
                        1,
                        5);
    }

    private void finish(boolean success) {
        var dir = getDataFolder().toPath();
        try {
            Files.createDirectories(dir);
            var pending = dir.resolve("result.tmp");
            Files.writeString(
                    pending,
                    new Gson()
                            .toJson(
                                    Map.of(
                                            "minecraft",
                                            Bukkit.getMinecraftVersion(),
                                            "platform",
                                            Bukkit.getName().toLowerCase(Locale.ROOT),
                                            "assertions",
                                            assertions,
                                            "success",
                                            success)));
            Files.move(pending, dir.resolve("result.json"), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
