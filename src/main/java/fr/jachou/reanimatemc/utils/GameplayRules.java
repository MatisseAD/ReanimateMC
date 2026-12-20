package fr.jachou.reanimatemc.utils;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Server-independent rules shared by commands, sessions and delayed tasks. */
public final class GameplayRules {
    private GameplayRules() {}

    public static long remainingSeconds(long deadline, long now) {
        return deadline <= now ? 0 : 1 + (deadline - now - 1) / 1000;
    }

    public static boolean canExtend(long deadline, long seconds) {
        return deadline > 0 && seconds > 0 && seconds <= (Long.MAX_VALUE - deadline) / 1000;
    }

    public static boolean commandAllowed(String command, List<String> rules) {
        String actual = normalize(command);
        for (String rule : rules) {
            String allowed = normalize(rule);
            if (!allowed.isEmpty() && (actual.equals(allowed) || actual.startsWith(allowed + " "))) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String command) {
        return command.trim().replaceFirst("^/", "").replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static <T> boolean addRequirement(Map<T, Integer> costs, T item, Object quantity) {
        if (item == null || !(quantity instanceof Number number)) return false;
        int amount = number.intValue();
        int previous = costs.getOrDefault(item, 0);
        if (amount <= 0 || amount != number.doubleValue() || amount > Integer.MAX_VALUE - previous) return false;
        costs.put(item, previous + amount);
        return true;
    }

    public static double bounded(double value, double min, double max) {
        return Double.isFinite(value) ? Math.min(max, Math.max(min, value)) : min;
    }
}
