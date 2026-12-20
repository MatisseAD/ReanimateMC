package fr.jachou.reanimatemc.listeners;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.data.KOData;
import fr.jachou.reanimatemc.managers.KOManager;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ExecutionListener implements Listener {
    private final KOManager koManager;
    private final Map<UUID, Attempt> pending = new HashMap<>();

    public ExecutionListener(KOManager koManager) {
        this.koManager = koManager;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && koManager.isKO(attacker)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof Player victim) || !koManager.isKO(victim)) return;
        if (!ReanimateMC.getInstance().getConfig().getBoolean("execution.enabled")) return;

        event.setCancelled(true);
        if (!attacker.hasPermission("reanimatemc.execute") || event.getFinalDamage() <= 0) return;
        koManager.trackLastDamage(victim);
        if (ReanimateMC.getInstance().getConfig().getBoolean("self_revive.cancel_on_damage", true)) {
            koManager.cancelSelfRevive(victim, true);
        }
        Attempt current = pending.get(victim.getUniqueId());
        if (current != null) {
            if (current.attacker == attacker) current.lastHit = current.elapsed;
            return;
        }
        Attempt attempt = new Attempt(victim, attacker);
        pending.put(victim.getUniqueId(), attempt);
        attacker.sendMessage(ChatColor.RED + ReanimateMC.lang.get("execution_in_progress"));
        attempt.runTaskTimer(ReanimateMC.getInstance(), 1L, 1L);
    }

    // The server receives attack packets, not a continuous mouse state.
    private final class Attempt extends BukkitRunnable {
        private final Player victim;
        private final Player attacker;
        private final KOData session;
        private final int duration;
        private int elapsed;
        private int lastHit;

        Attempt(Player victim, Player attacker) {
            this.victim = victim;
            this.attacker = attacker;
            session = koManager.getKOData(victim);
            duration = Math.max(1, ReanimateMC.getInstance().getConfig().getInt("execution.hold_duration_ticks", 40));
        }

        @Override public void run() {
            elapsed++;
            boolean valid = victim.isOnline() && attacker.isOnline() && !attacker.isDead() && !victim.isDead()
                    && koManager.getKOData(victim) == session && !koManager.isKO(attacker)
                    && ReanimateMC.getInstance().getConfig().getBoolean("execution.enabled")
                    && attacker.hasPermission("reanimatemc.execute") && elapsed - lastHit <= 15
                    && attacker.getWorld() == victim.getWorld()
                    && attacker.getLocation().distanceSquared(victim.getLocation()) <= 16
                    && attacker.hasLineOfSight(victim);
            if (valid && elapsed < duration) return;
            pending.remove(victim.getUniqueId());
            cancel();
            if (valid) koManager.execute(victim);
        }
    }
}
