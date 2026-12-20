package fr.jachou.reanimatemc.utils.updater;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {
    @Test void comparesPluginVersionsNumerically() {
        assertTrue(UpdateChecker.isOutdated("1.2.9", "v1.2.13"));
        assertTrue(UpdateChecker.isOutdated("1.2.13", "2.0"));
        assertFalse(UpdateChecker.isOutdated("1.2.13", "1.2.13"));
        assertFalse(UpdateChecker.isOutdated("1.2.13", "1.2.12-1.21.4"));
        assertFalse(UpdateChecker.isOutdated("1.2.13", "unknown"));
    }

    @Test void stripsBukkitSuffixOnly() {
        assertEquals("1.21.4", UpdateChecker.normalizeGameVersion("1.21.4-R0.1-SNAPSHOT"));
        assertEquals("1.21.6", UpdateChecker.normalizeGameVersion("1.21.6"));
    }
}
