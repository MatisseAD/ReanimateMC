package fr.jachou.reanimatemc.managers;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Bukkit's loadConfiguration returns an empty document on parse errors. Never save it over player data. */
final class YamlDataFile {
    private final Path file;
    private final Logger logger;
    private boolean writable = true;

    YamlDataFile(JavaPlugin plugin, String name) {
        this.file = plugin.getDataFolder().toPath().resolve(name);
        this.logger = plugin.getLogger();
    }

    YamlConfiguration load(Consumer<YamlConfiguration> validate) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (Files.notExists(file)) return yaml;
        try {
            yaml.load(file.toFile());
            validate.accept(yaml);
            return yaml;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException ex) {
            writable = false;
            logger.log(Level.SEVERE, "Cannot read " + file + ". Saving disabled for this file until restart.", ex);
            return new YamlConfiguration();
        }
    }

    boolean save(YamlConfiguration yaml) {
        if (!writable) return false;
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            yaml.save(tmp.toFile());
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException ex) {
            logger.log(Level.SEVERE, "Could not save " + file, ex);
            return false;
        }
    }
}
