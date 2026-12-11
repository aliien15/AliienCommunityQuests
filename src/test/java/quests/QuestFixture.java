package quests;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;

import com.aliiensmp.aliienCommunityQuests.config.Quests;
import com.aliiensmp.aliienCommunityQuests.manager.QuestManager;
import com.aliiensmp.core.lib.boostedyaml.YamlDocument;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

abstract class QuestFixture {
    @TempDir Path directory;
    ServerMock server;

    @BeforeEach
    void start() {
        server = createServer();
    }

    ServerMock createServer() {
        return MockBukkit.mock();
    }

    YamlDocument config(String yaml) throws Exception {
        Path path = Files.createTempFile(directory, "config", ".yml");
        Files.writeString(path, yaml);
        return YamlDocument.create(path.toFile());
    }

    @AfterEach
    void stop() {
        QuestManager.ACTIVE_QUESTS.clear();
        QuestManager.LISTENER_CACHE.clear();
        Quests.QUEST_LIST.clear();
        MockBukkit.unmock();
    }
}
