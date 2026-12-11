package quests;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.Test;

import java.util.Objects;

class QuestPermissionsTest extends QuestFixture {
    @Test
    void menuIsPublicAndAdminGrantProvidesResetAndReload() throws Exception {
        try (var descriptor =
                Objects.requireNonNull(getClass().getResourceAsStream("/plugin.yml"))) {
            new PluginDescriptionFile(descriptor)
                    .getPermissions()
                    .forEach(server.getPluginManager()::addPermission);
        }
        var player = server.addPlayer();
        player.setOp(false);
        assertTrue(player.hasPermission("aliien.communityquests.menu"));
        assertFalse(player.hasPermission("aliien.communityquests.admin.reset"));
        assertFalse(player.hasPermission("aliien.communityquests.admin.reload"));
        player.addAttachment(
                be.seeseemelk.mockbukkit.MockBukkit.createMockPlugin(),
                "aliien.communityquests.admin",
                true);
        assertTrue(player.hasPermission("aliien.communityquests.admin.reset"));
        assertTrue(player.hasPermission("aliien.communityquests.admin.reload"));
        assertTrue(player.hasPermission("aliien.communityquests.admin.resetall"));
    }
}
