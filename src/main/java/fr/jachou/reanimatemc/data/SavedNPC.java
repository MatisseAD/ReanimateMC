package fr.jachou.reanimatemc.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Absolute deadlines keep running while the server is offline. -1 denotes no expiry. */
public record SavedNPC(UUID owner, String type, long expiresAt, UUID target, double health) {
    public static SavedNPC read(Map<?, ?> entry) {
        UUID owner = UUID.fromString(String.valueOf(entry.get("owner")));
        Object raw = entry.get("expiresAt");
        if (!(raw instanceof Long || raw instanceof Integer) || ((Number) raw).longValue() < -1) {
            throw new IllegalArgumentException("Invalid NPC deadline");
        }
        UUID target = entry.get("target") == null ? null : UUID.fromString(entry.get("target").toString());
        double hp = -1;
        if (entry.containsKey("health")) {
            if (!(entry.get("health") instanceof Number number) || !Double.isFinite(number.doubleValue())
                    || number.doubleValue() <= 0) throw new IllegalArgumentException("Invalid NPC health");
            hp = number.doubleValue();
        }
        return new SavedNPC(owner, String.valueOf(entry.get("type")), ((Number) raw).longValue(), target, hp);
    }

    public boolean expired(long now) {
        return expiresAt > 0 && expiresAt <= now;
    }

    public Map<String, Object> serialize() {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("owner", owner.toString());
        entry.put("type", type);
        entry.put("expiresAt", expiresAt);
        if (target != null) entry.put("target", target.toString());
        if (health > 0) entry.put("health", health);
        return entry;
    }
}
