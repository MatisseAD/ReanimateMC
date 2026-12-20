package fr.jachou.reanimatemc.managers;

import fr.jachou.reanimatemc.data.ReanimatorNPC;
import fr.jachou.reanimatemc.data.SavedNPC;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** Keep offline owners' entries across successive restarts. */
public final class NPCPersistenceManager {
    private final YamlDataFile dataFile;
    private final Map<UUID, List<SavedNPC>> pending = new HashMap<>();

    public NPCPersistenceManager(JavaPlugin plugin) {
        dataFile = new YamlDataFile(plugin, "npc_data.yml");
        dataFile.load(yaml -> {
            if (yaml.getKeys(false).isEmpty()) return;
            List<?> entries = yaml.getList("npcs");
            if (entries == null) throw new IllegalArgumentException("Missing NPC list");
            List<SavedNPC> parsed = new ArrayList<>();
            for (Object entry : entries) {
                if (!(entry instanceof Map<?, ?> row)) throw new IllegalArgumentException("Invalid NPC entry");
                SavedNPC saved = SavedNPC.read(row);
                ReanimatorNPC.ReanimatorType.valueOf(saved.type());
                if (!saved.expired(System.currentTimeMillis())) parsed.add(saved);
            }
            parsed.forEach(this::queue);
        });
    }

    public void queue(SavedNPC saved) {
        pending.computeIfAbsent(saved.owner(), k -> new ArrayList<>()).add(saved);
    }

    public List<SavedNPC> take(UUID owner) {
        List<SavedNPC> result = pending.remove(owner);
        return result == null ? List.of() : result;
    }

    public static SavedNPC snapshot(ReanimatorNPC npc) {
        double hp = npc.getEntity() instanceof LivingEntity entity ? entity.getHealth() : -1;
        return new SavedNPC(npc.getOwnerId(), npc.getType().name(), npc.getExpiresAt(), npc.getTargetPlayerId(), hp);
    }

    public void save(Iterable<ReanimatorNPC> npcs) {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> entries = new ArrayList<>();
        pending.values().stream().flatMap(List::stream).filter(saved -> !saved.expired(now))
                .map(SavedNPC::serialize).forEach(entries::add);
        for (ReanimatorNPC npc : npcs) {
            if (npc.isValid() && !npc.isExpired() && !npc.getEntity().isDead()) entries.add(snapshot(npc).serialize());
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("npcs", entries);
        dataFile.save(yaml);
    }
}
