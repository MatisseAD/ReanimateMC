package fr.jachou.reanimatemc.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class StatsManager {
    private final YamlDataFile file;
    private final YamlConfiguration config;

    private int knockoutCount;
    private int reviveCount;
    private boolean dirty;

    public StatsManager(JavaPlugin plugin) {
        this.file = new YamlDataFile(plugin, "stats.yml");
        this.config = file.load(yaml -> {
            for (String key : List.of("knockouts", "revives")) {
                if (yaml.contains(key) && (!yaml.isInt(key) || yaml.getInt(key) < 0)) {
                    throw new IllegalArgumentException("Invalid counter " + key);
                }
            }
        });
        this.knockoutCount = config.getInt("knockouts", 0);
        this.reviveCount = config.getInt("revives", 0);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::flush, 600L, 600L);
    }

    public void addKnockout() {
        knockoutCount++;
        dirty = true;
    }

    public void addRevive() {
        reviveCount++;
        dirty = true;
    }

    public int getKnockoutCount() {
        return knockoutCount;
    }

    public int getReviveCount() {
        return reviveCount;
    }

    public void flush() {
        if (!dirty) return;
        config.set("knockouts", knockoutCount);
        config.set("revives", reviveCount);
        if (file.save(config)) dirty = false;
    }
}
