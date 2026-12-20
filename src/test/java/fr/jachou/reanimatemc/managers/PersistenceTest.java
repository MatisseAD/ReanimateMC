package fr.jachou.reanimatemc.managers;

import fr.jachou.reanimatemc.data.SavedNPC;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PersistenceTest {
    @TempDir Path temp;

    private JavaPlugin plugin() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(temp.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        return plugin;
    }

    @Test void expiredKOIsConsumedExactlyOnceOnJoin() throws Exception {
        UUID id = UUID.randomUUID();
        Files.writeString(temp.resolve("offlineko.yml"), id + ": " + (System.currentTimeMillis() - 10));
        KOManager manager = new KOManager(plugin());
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        manager.resumeKO(player);
        manager.resumeKO(player);
        verify(player, times(1)).setHealth(0);
        assertEquals(-1, new KOManager(plugin()).pullOfflineKO(id));
    }

    @Test void futureKOUsesRemainingTimeAndNotUnixTime() throws Exception {
        UUID id = UUID.randomUUID();
        Files.writeString(temp.resolve("offlineko.yml"), id + ": " + (System.currentTimeMillis() + 30000));
        long remaining = new KOManager(plugin()).pullOfflineKO(id);
        assertTrue(remaining > 0 && remaining <= 30);
    }

    @Test void offlineNPCSurvivesTwoRestartsWithOriginalTargetAndDeadline() {
        JavaPlugin plugin = plugin();
        UUID owner = UUID.randomUUID();
        var healer = new SavedNPC(owner, "HEALER", System.currentTimeMillis() + 30000, UUID.randomUUID(), 18.5);
        var permanent = new SavedNPC(owner, "GOLEM", -1, null, 50.0);
        var expired = new SavedNPC(owner, "PROTECTOR", System.currentTimeMillis() - 1, null, 100);
        var manager = new NPCPersistenceManager(plugin);
        manager.queue(healer);
        manager.queue(permanent);
        manager.queue(expired);
        manager.save(List.of());
        new NPCPersistenceManager(plugin).save(List.of());
        var reloaded = new NPCPersistenceManager(plugin);
        assertEquals(List.of(healer, permanent), reloaded.take(owner));
        assertTrue(reloaded.take(owner).isEmpty());
    }

    @Test void unreadableNPCDataIsNotErasedOnShutdown() throws Exception {
        Path file = temp.resolve("npc_data.yml");
        String broken = "npcs: [{owner: broken}]";
        Files.writeString(file, broken);
        JavaPlugin plugin = plugin();
        plugin.getLogger().setUseParentHandlers(false);
        new NPCPersistenceManager(plugin).save(List.of());
        assertEquals(broken, Files.readString(file));
    }

    @Test void unexpectedNPCListShapeIsPreserved() throws Exception {
        Path file = temp.resolve("npc_data.yml");
        String broken = "npcs: [unexpected]";
        Files.writeString(file, broken);
        JavaPlugin plugin = plugin();
        plugin.getLogger().setUseParentHandlers(false);
        new NPCPersistenceManager(plugin).save(List.of());
        assertEquals(broken, Files.readString(file));
    }

    @Test void malformedYamlCannotBeOverwrittenWithAnEmptyDocument() throws Exception {
        Path file = temp.resolve("offlineko.yml");
        String broken = "invalid: [";
        Files.writeString(file, broken);
        JavaPlugin plugin = plugin();
        plugin.getLogger().setUseParentHandlers(false);
        var data = new YamlDataFile(plugin, "offlineko.yml");
        var yaml = data.load(ignored -> fail("Should not parse"));
        yaml.set(UUID.randomUUID().toString(), System.currentTimeMillis());
        assertFalse(data.save(yaml));
        assertEquals(broken, Files.readString(file));
    }
}
