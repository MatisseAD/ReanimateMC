package fr.jachou.reanimatemc.managers;

import fr.jachou.reanimatemc.ReanimateMC;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class LootManager {
    private static final Map<UUID, UUID> looters = new HashMap<>();

    private LootManager() {}

    public static boolean canLoot(Player looter, Player target) {
        var plugin = ReanimateMC.getInstance();
        return target != null && target != looter && target.isOnline() && looter.isOnline()
                && !target.isDead() && !looter.isDead() && looter.hasPermission("reanimatemc.loot")
                && plugin.getConfig().getBoolean("looting.enabled") && plugin.getKoManager().isKO(target)
                && !plugin.getKoManager().isKO(looter) && target.getWorld() == looter.getWorld()
                && looter.getLocation().distanceSquared(target.getLocation()) <= 16 && looter.hasLineOfSight(target);
    }

    public static void startLoot(Player looter, Player target) {
        if (!canLoot(looter, target)) return;
        var view = looter.openInventory(target.getInventory());
        if (view != null && target.getInventory().equals(view.getTopInventory())) {
            looters.put(looter.getUniqueId(), target.getUniqueId());
            looter.sendMessage(ReanimateMC.lang.get("loot_opening", "player", target.getName()));
        }
    }

    public static boolean isLooting(Player looter) {
        return looters.containsKey(looter.getUniqueId());
    }

    public static Player getLootTarget(Player looter) {
        UUID targetId = looters.get(looter.getUniqueId());
        return targetId == null ? null : Bukkit.getPlayer(targetId);
    }

    public static void stopLoot(Player looter) {
        looters.remove(looter.getUniqueId());
    }

    public static void closeFor(Player player) {
        for (var entry : Map.copyOf(looters).entrySet()) {
            if (!entry.getValue().equals(player.getUniqueId()) && !entry.getKey().equals(player.getUniqueId())) continue;
            Player viewer = Bukkit.getPlayer(entry.getKey());
            looters.remove(entry.getKey());
            if (viewer != null) viewer.closeInventory();
        }
    }
}
