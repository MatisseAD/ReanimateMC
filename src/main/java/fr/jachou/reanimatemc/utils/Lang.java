package fr.jachou.reanimatemc.utils;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import org.bukkit.configuration.InvalidConfigurationException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public final class Lang {

    private final Map<String, String> messages = new HashMap<>();
    private final JavaPlugin plugin;

    public Lang(JavaPlugin plugin) {
        this.plugin = plugin;
        loadLanguage();
    }

    public void loadLanguage() {
        String language = plugin.getConfig().getString("language", "en");
        if (!language.matches("[a-zA-Z0-9_-]+")) language = "en";
        File folder = new File(plugin.getDataFolder(), "lang");
        File file = new File(folder, language + ".yml");
        YamlConfiguration english = bundled("en");
        YamlConfiguration defaults = language.equals("en") ? english : bundled(language);
        if (!file.exists() && defaults == null) {
            plugin.getLogger().warning("Unknown language " + language + ", using English.");
            language = "en";
            file = new File(folder, "en.yml");
            defaults = english;
        }
        messages.clear();
        copyMessages(english);
        copyMessages(defaults);
        try {
            if (!file.exists()) plugin.saveResource("lang/" + language + ".yml", false);
            YamlConfiguration disk = new YamlConfiguration();
            disk.load(file);
            copyMessages(disk);
            if (defaults != null && !disk.getKeys(false).containsAll(defaults.getKeys(false))) {
                disk.setDefaults(defaults);
                disk.options().copyDefaults(true);
                disk.save(file);
            }
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Cannot load language file " + file, ex);
        }
    }

    private YamlConfiguration bundled(String language) {
        try (InputStream stream = plugin.getResource("lang/" + language + ".yml")) {
            if (stream == null) return null;
            return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (IOException e) {
            plugin.getLogger().warning("Cannot read bundled language " + language);
            return null;
        }
    }

    private void copyMessages(YamlConfiguration config) {
        if (config == null) return;
        for (String key : config.getKeys(false)) {
            if (config.isString(key)) messages.put(key, config.getString(key));
        }
    }

    public String get(String key) {
        return messages.getOrDefault(key, key);
    }

    public String get(String key, String... args) {
        String msg = get(key);
        for (int i = 0; i + 1 < args.length; i += 2) {
            msg = msg.replace("%" + args[i] + "%", args[i + 1]);
        }
        return msg;
    }
}
