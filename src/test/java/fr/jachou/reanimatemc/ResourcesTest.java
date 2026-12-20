package fr.jachou.reanimatemc;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ResourcesTest {
    private static final Pattern PLACEHOLDER = Pattern.compile("%[a-z_]+%");

    private YamlConfiguration load(String resource) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/" + resource))) {
            yaml.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return yaml;
    }

    private Set<String> placeholders(String text) {
        return PLACEHOLDER.matcher(text).results().map(MatchResult::group).collect(Collectors.toSet());
    }

    @Test void localizedMessagesMatchEnglishKeysAndParameters() throws Exception {
        var english = load("lang/en.yml");
        for (String code : List.of("de", "es", "fr", "it", "kr", "pt", "ru", "zh")) {
            var language = load("lang/" + code + ".yml");
            for (String key : english.getKeys(false)) {
                String message = language.getString(key);
                assertNotNull(message, code + "." + key);
                assertEquals(placeholders(english.getString(key)), placeholders(message), code + "." + key);
            }
        }
    }

    @Test void descriptorIsFilteredAndCommandsRegistered() throws Exception {
        var plugin = load("plugin.yml");
        assertEquals(ReanimateMC.class.getName(), plugin.getString("main"));
        assertTrue(plugin.getString("version").matches("[0-9]+[.][0-9]+[.][0-9]+.*"));
        assertTrue(plugin.getStringList("commands.selfrevive.aliases").contains("sr"));
        assertTrue(plugin.getStringList("commands.reanimatemc.aliases").contains("rmc"));
        assertEquals("op", plugin.getString("permissions.reanimatemc.loot.default"));
        var config = load("config.yml");
        assertTrue(config.getInt("knockout.duration_seconds") > 0);
        assertFalse(config.getMapList("self_revive.required_items").isEmpty());
    }
}
