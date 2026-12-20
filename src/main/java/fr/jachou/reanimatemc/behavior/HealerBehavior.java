package fr.jachou.reanimatemc.behavior;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.data.ReanimatorNPC;
import fr.jachou.reanimatemc.managers.KOManager;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import fr.jachou.reanimatemc.utils.GameplayRules;

/**
 * HEALER — support reanimator.
 *
 * <p>Behavior priorities (evaluated every behavior tick):
 * <ol>
 *   <li>Never attack — target is always cleared.</li>
 *   <li>If owner or any ally is below {@code low_hp_threshold} HP and healer is
 *       beyond {@code periodic_heal_range}, move toward the most-injured target
 *       in range. Otherwise stay near owner.</li>
 *   <li>Heal tick (throttled by {@code periodic_heal_interval}).</li>
 *   <li>Visual aura on each periodic healing pulse.</li>
 * </ol>
 *
 * <p>Movement constraint — the healer will not pursue a KO'd ally beyond
 * {@code max_leash_distance} blocks from the owner. If an ally falls outside
 * that radius the healer stays near the owner and relies on the KO priority
 * path in {@link fr.jachou.reanimatemc.managers.NPCSummonManager} to handle
 * when {@code canReviveAllies()} is true and the ally is set as a target.
 *
 * <p>Config keys (all under {@code npc_summon.healer.*}):
 * <ul>
 *   <li>{@code max_hp} — golem max HP (default 120)</li>
 *   <li>{@code max_leash_distance} — max blocks from owner the healer will wander (default 12)</li>
 *   <li>{@code low_hp_threshold} — HP below which the healer moves toward a target (default 16)</li>
 *   <li>{@code periodic_heal_interval} — seconds between heal ticks (default 10)</li>
 *   <li>{@code periodic_heal_amount} — HP healed to owner per tick (default 2)</li>
 *   <li>{@code periodic_heal_range} — max distance from golem to owner to apply heal (default 8)</li>
 *   <li>{@code ally_heal_amount} — HP healed to each ally per tick (default 1)</li>
 *   <li>{@code ally_heal_range} — radius to scan allies (default 12)</li>
 *   <li>{@code heal_self} — healer restores its own HP (default true)</li>
 *   <li>{@code self_heal_amount} — HP per tick to self (default 1)</li>
 *   <li>{@code heal_golems} — healer restores HP to allied golems (default true)</li>
 *   <li>{@code golem_heal_amount} — HP per tick to each allied golem (default 3)</li>
 *   <li>{@code aura_hp_threshold} — owner HP below which Regeneration fires (default 6)</li>
 *   <li>{@code bonus_hp_on_revive} — extra HP granted to revived player (default 4)</li>
 *   <li>{@code scan_radius} — radius for KO ally auto-scan (default 16)</li>
 *   <li>{@code aura_particle_enabled} — show circular heal aura (default true)</li>
 *   <li>{@code aura_particle_radius} — circle radius in blocks (default 3)</li>
 * </ul>
 */
public class HealerBehavior implements NPCBehavior {

    private final KOManager koManager;

    public HealerBehavior(KOManager koManager) {
        this.koManager = koManager;
    }

    @Override
    public void onIdleTick(ReanimatorNPC npc, Mob mob, Player owner) {
        mob.setTarget(null);
        npc.incrementIdleTick();
        int interval = Math.max(1, (int) cfg("healer.periodic_heal_interval", 10));
        boolean heal = npc.getIdleTick() % interval == 0;
        if (!heal && npc.getIdleTick() % 3 != 0) return;

        double scan = cfg("healer.scan_radius", 16);
        double leash = cfg("healer.max_leash_distance", 12);
        double range = cfg("healer.ally_heal_range", 12);
        double radius = Math.max(scan, range);
        Location here = mob.getLocation();
        Location home = owner.getLocation();
        var nearby = mob.getWorld().getNearbyEntities(here, radius, radius, radius);
        List<Player> allies = nearby.stream()
                .filter(Player.class::isInstance).map(Player.class::cast)
                .filter(p -> p != owner && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR)
                .filter(p -> isAlly(owner, p))
                .toList();
        if (npc.getTargetPlayerId() == null) {
            allies.stream().filter(koManager::isKO)
                    .filter(p -> p.getLocation().distanceSquared(home) <= leash * leash)
                    .filter(p -> p.getLocation().distanceSquared(here) <= scan * scan)
                    .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(here)))
                    .ifPresent(ko -> npc.setTargetPlayerId(ko.getUniqueId()));
        }

        Player injured = owner.getHealth() < owner.getMaxHealth() ? owner : null;
        double fraction = owner.getHealth() / owner.getMaxHealth();
        for (Player ally : allies) {
            if (koManager.isKO(ally) || ally.getLocation().distanceSquared(here) > range * range) continue;
            double health = ally.getHealth() / ally.getMaxHealth();
            if (health < fraction && ally.getLocation().distanceSquared(home) <= leash * leash) {
                injured = ally;
                fraction = health;
            }
            if (heal) heal(ally, cfg("healer.ally_heal_amount", 1));
        }
        if (injured != null && injured.getHealth() < cfg("healer.low_hp_threshold", 16)
                && here.distanceSquared(home) <= leash * leash) {
            mob.getPathfinder().moveTo(injured.getLocation());
        }
        boolean low = owner.getHealth() < cfg("healer.aura_hp_threshold", 6);
        if (low && !owner.hasPotionEffect(PotionEffectType.REGENERATION)) {
            owner.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 60, 0, true, true));
        }
        npc.setHealerAuraActive(low);
        if (!heal) return;

        if (here.distance(home) <= cfg("healer.periodic_heal_range", 8)) {
            heal(owner, cfg("healer.periodic_heal_amount", 2));
        }
        if (cfgBool("healer.heal_self", true)) heal(mob, cfg("healer.self_heal_amount", 1));
        if (cfgBool("healer.heal_golems", true)) {
            var manager = ReanimateMC.getInstance().getNpcSummonManager();
            for (var entity : nearby) {
                if (!(entity instanceof IronGolem golem) || entity == mob || golem.isDead()
                        || here.distanceSquared(entity.getLocation()) > range * range) continue;
                ReanimatorNPC other = manager.getNPCByEntity(golem);
                if (other == null) continue;
                Player otherOwner = Bukkit.getPlayer(other.getOwnerId());
                if (otherOwner != null && isAlly(owner, otherOwner)) heal(golem, cfg("healer.golem_heal_amount", 3));
            }
        }
        if (cfgBool("healer.aura_particle_enabled", true)) {
            spawnHealAura(mob, (int) cfg("healer.aura_particle_radius", 3));
        }
    }

    private boolean isAlly(Player owner, Player other) {
        var team = owner.getScoreboard().getEntryTeam(owner.getName());
        return team == null || team.hasEntry(other.getName());
    }

    private void heal(LivingEntity entity, double amount) {
        if (amount <= 0 || entity.isDead() || entity.getHealth() >= entity.getMaxHealth()) return;
        entity.setHealth(Math.min(entity.getMaxHealth(), entity.getHealth() + amount));
        entity.getWorld().spawnParticle(Particle.HEART, entity.getLocation().add(0, 1.5, 0), 3, 0.3, 0.2, 0.3);
    }

    private void spawnHealAura(Mob mob, int radius) {
        new BukkitRunnable() {
            int step      = 0;
            final int steps = 16;
            @Override
            public void run() {
                if (step >= steps || !mob.isValid()) { cancel(); return; }
                double angle = 2 * Math.PI * step / steps;
                double x     = mob.getLocation().getX() + radius * Math.cos(angle);
                double z     = mob.getLocation().getZ() + radius * Math.sin(angle);
                double y     = mob.getLocation().getY() + 0.3;
                World world  = mob.getWorld();
                world.spawnParticle(Particle.HEART,         x, y,        z, 1, 0, 0, 0, 0);
                world.spawnParticle(Particle.HAPPY_VILLAGER, x, y + 0.4, z, 1, 0, 0, 0, 0);
                step++;
            }
        }.runTaskTimer(ReanimateMC.getInstance(), 0L, 1L);
    }

    // ── NPCBehavior contract ──────────────────────────────────────────────────

    @Override
    public void onSpawn(ReanimatorNPC npc, IronGolem golem) {
        // Health is initialized for every NPC before NPCSummonedEvent.
    }

    @Override
    public void onRevive(ReanimatorNPC npc, Player target, Player reviver) {
        double bonus     = cfg("healer.bonus_hp_on_revive", 4.0);
        double targetMax = Objects.requireNonNull(target.getAttribute(Attribute.MAX_HEALTH)).getValue();
        target.setHealth(Math.min(targetMax, target.getHealth() + bonus));
        target.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                target.getLocation().add(0, 1, 0), 8, 0.4, 0.4, 0.4);
    }

    @Override public boolean canRevive()       { return true; }
    @Override public boolean canReviveAllies() { return true; }

    @Override
    public String buildNameplate(ReanimatorNPC npc, double hp, double maxHp, long remSec) {
        return ChatColor.AQUA + "✚ " + npc.getType().getDisplayName()
                + ChatColor.DARK_GRAY + " [" + ChatColor.WHITE + npc.getOwnerName() + ChatColor.DARK_GRAY + "]"
                + ChatColor.GRAY + " | " + ChatColor.RED + "❤ " + (int) hp
                + timeSuffix(remSec);
    }

    @Override public Particle getSpawnParticle() { return Particle.HAPPY_VILLAGER; }
    @Override public Sound    getSpawnSound()    { return Sound.BLOCK_BEACON_ACTIVATE; }
    @Override public double   getMaxHp() {
        return ReanimateMC.getInstance().getConfig().getDouble("npc_summon.healer.max_hp", 120.0);
    }

    private String timeSuffix(long remSec) {
        if (remSec == Long.MAX_VALUE || remSec < 0) return "";
        return ChatColor.GRAY + " | " + ChatColor.YELLOW + "⏱ " + formatTime(remSec);
    }

    private String formatTime(long s) {
        return s >= 60 ? (s / 60) + "m" + (s % 60) + "s" : s + "s";
    }

    private double cfg(String key, double def) {
        double value = ReanimateMC.getInstance().getConfig().getDouble("npc_summon." + key, def);
        double max = key.endsWith("_interval") ? Integer.MAX_VALUE : key.endsWith("_amount") ? 1024 : 128;
        return GameplayRules.bounded(value, 0, max);
    }

    private boolean cfgBool(String key, boolean def) {
        return ReanimateMC.getInstance().getConfig().getBoolean("npc_summon." + key, def);
    }
}
