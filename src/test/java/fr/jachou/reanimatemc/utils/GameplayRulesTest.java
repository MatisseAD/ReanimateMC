package fr.jachou.reanimatemc.utils;

import org.junit.jupiter.api.Test;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class GameplayRulesTest {
    @Test void deadlinesUseCeilingAndNeverBecomeDurations() {
        long now = 1_800_000_000_000L;
        assertEquals(0, GameplayRules.remainingSeconds(now - 1, now));
        assertEquals(0, GameplayRules.remainingSeconds(now, now));
        assertEquals(1, GameplayRules.remainingSeconds(now + 1, now));
        assertEquals(1, GameplayRules.remainingSeconds(now + 1000, now));
        assertEquals(2, GameplayRules.remainingSeconds(now + 1001, now));
    }

    @Test void commandRulesMatchWholeTokensOnly() {
        List<String> rules = List.of("rmc sr", "msg", "/ReanimateMC distress", " ");
        assertTrue(GameplayRules.commandAllowed("/rMc   SR", rules));
        assertTrue(GameplayRules.commandAllowed("/msg Alice hey", rules));
        assertTrue(GameplayRules.commandAllowed("/reanimatemc distress", rules));
        assertFalse(GameplayRules.commandAllowed("/rmc", rules));
        assertFalse(GameplayRules.commandAllowed("/rmc sr2", rules));
        assertFalse(GameplayRules.commandAllowed("/rmc reload", rules));
        assertFalse(GameplayRules.commandAllowed("/other:msg", rules));
        assertFalse(GameplayRules.commandAllowed("/", rules));
    }

    @Test void repeatedItemsAreAddedBeforeTestingAvailability() {
        Map<String, Integer> items = new HashMap<>();
        assertTrue(GameplayRules.addRequirement(items, "apple", 2));
        assertTrue(GameplayRules.addRequirement(items, "apple", 3));
        assertTrue(GameplayRules.addRequirement(items, "bread", 1));
        assertEquals(Map.of("apple", 5, "bread", 1), items);
    }

    @Test void invalidAmountsCannotDiscountItems() {
        Map<String, Integer> items = new HashMap<>(Map.of("apple", 1));
        for (Object value : List.of(-1, 0, "two", 1.5, Integer.MAX_VALUE, Long.MAX_VALUE)) {
            assertFalse(GameplayRules.addRequirement(items, "apple", value));
        }
        assertEquals(1, items.get("apple"));
    }

    @Test void infiniteSummonsAndOverflowCannotBeBilled() {
        assertFalse(GameplayRules.canExtend(-1, 60));
        assertFalse(GameplayRules.canExtend(1, Long.MAX_VALUE));
        assertFalse(GameplayRules.canExtend(Long.MAX_VALUE - 900, 1));
        assertFalse(GameplayRules.canExtend(1000, -1));
        assertTrue(GameplayRules.canExtend(Long.MAX_VALUE - 1000, 1));
    }

    @Test void protectorsCannotTransferMoreThanOneHit() {
        assertEquals(0, GameplayRules.bounded(Double.NaN, 0, 1));
        assertEquals(0, GameplayRules.bounded(-0.2, 0, 1));
        assertEquals(0.75, GameplayRules.bounded(.75, 0, 1));
        assertEquals(1, GameplayRules.bounded(2, 0, 1));
    }
}
