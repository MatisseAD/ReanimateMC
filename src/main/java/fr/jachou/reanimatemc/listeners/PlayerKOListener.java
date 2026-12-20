package fr.jachou.reanimatemc.listeners;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.data.KOData;
import fr.jachou.reanimatemc.managers.KOManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityToggleSwimEvent;
import org.bukkit.event.player.*;

import fr.jachou.reanimatemc.utils.GameplayRules;
import java.util.List;

public class PlayerKOListener implements Listener {

    private final KOManager koManager;

    public PlayerKOListener(KOManager koManager) {
        this.koManager = koManager;
    }

    // ── Crawl state persistence ───────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onToggleSwim(EntityToggleSwimEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player)) return;
        Player player = (Player) entity;
        if (!koManager.isKO(player)) return;
        if (!event.isSwimming() && ReanimateMC.getInstance().getConfig().getBoolean("prone.enabled", true)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerSneak(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        if (!koManager.isKO(player)) return;
        KOData data = koManager.getKOData(player);

        if (event.isSneaking()) {
            // Ignore repeated sneak-down if timer is already running (crawl spam fix)
            long now = System.currentTimeMillis();
            int window = ReanimateMC.getInstance().getConfig().getInt("knockout.distress.bedrock_doubletap_ms", 400);
            if (window > 0 && now - data.getLastSneakTime() <= window) {
                data.setLastSneakTime(0);
                cancelSurrender(player, data, false);
                // Releasing the first tap usually sent the signal already.
                if (now - data.getLastDistressTime() > window) koManager.sendDistress(player);
                return;
            }
            data.setLastSneakTime(now);
            if (data.getSuicideTaskId() != -1) return;

            long seconds = ReanimateMC.getInstance().getConfig()
                    .getLong("knockout.suicide_hold_seconds", 3);
            int task = Bukkit.getScheduler().runTaskLater(
                    ReanimateMC.getInstance(),
                    () -> {
                        if (koManager.getKOData(player) != data) return;
                        data.setSuicideTaskId(-1);
                        if (player.isOnline() && player.isSneaking()) koManager.suicide(player);
                    },
                    Math.max(1, seconds) * 20L
            ).getTaskId();
            data.setSuicideTaskId(task);
            player.sendMessage(ReanimateMC.lang.get("suicide_start", "time", String.valueOf(seconds)));

        } else {
            // Sneak-up: explicit resistance (Java Edition reliable path)
            cancelSurrender(player, data, true);
        }
    }

    // ── Surrender cancel: Q / drop key (Bedrock primary cancel) ──────────────
    //
    // Some mobile clients do not reliably send sneak-up while prone.

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDropItem(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (!koManager.isKO(player)) return;
        KOData data = koManager.getKOData(player);

        // Always cancel the drop while KO
        event.setCancelled(true);

        // If a surrender is active, cancel it (resist)
        if (data.getSuicideTaskId() != -1) {
            cancelSurrender(player, data, true);
        } else {
            // No active surrender — send distress if drop_key_trigger enabled
            if (ReanimateMC.getInstance().getConfig()
                    .getBoolean("knockout.distress.drop_key_trigger", true)) {
                koManager.sendDistress(player);
            }
        }
    }

    // ── Surrender cancel: RIGHT_CLICK_AIR with empty hand (Bedrock secondary) ─

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR) return;
        Player player = event.getPlayer();
        if (!koManager.isKO(player)) return;
        KOData data = koManager.getKOData(player);
        if (data.getSuicideTaskId() == -1) return;
        if (player.getInventory().getItemInMainHand().getType() != org.bukkit.Material.AIR) return;
        event.setCancelled(true);
        cancelSurrender(player, data, true);
    }

    // ── Surrender cancel: arm-swing (Bedrock tertiary fallback) ──────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onAnimation(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player player = event.getPlayer();
        if (!koManager.isKO(player)) return;
        KOData data = koManager.getKOData(player);
        if (data.getSuicideTaskId() == -1) return;
        // No distress on arm-swing — too easy to trigger accidentally
        cancelSurrender(player, data, false);
    }

    // ── Distress: F key (Java Edition) ───────────────────────────────────────

    @EventHandler(ignoreCancelled = true)
    public void onRegainHealth(org.bukkit.event.entity.EntityRegainHealthEvent event) {
        if (event.getEntity() instanceof Player player && koManager.isKO(player)) event.setCancelled(true);
    }

    @EventHandler
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (!koManager.isKO(event.getPlayer())) return;
        event.setCancelled(true);
        koManager.sendDistress(event.getPlayer());
    }

    // ── Movement: cancel surrender on move ───────────────────────────────────

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!koManager.isKO(player)) return;
        KOData data = koManager.getKOData(player);

        org.bukkit.Location from = event.getFrom();
        org.bukkit.Location to   = event.getTo();
        if (to == null) return;

        boolean movedH = Math.abs(to.getX() - from.getX()) > 0.001
                || Math.abs(to.getZ() - from.getZ()) > 0.001;
        boolean movedY = to.getY() > from.getY() + 0.01;

        boolean movementDisabled = ReanimateMC.getInstance().getConfig()
                .getBoolean("knockout.movement_disabled", true);
        boolean crawling = data.isCrawling() && koManager.canCrawl(player);
        boolean surrenderRequireStill = ReanimateMC.getInstance().getConfig()
                .getBoolean("knockout.surrender_require_still", true);
        boolean crawlAllowJump = ReanimateMC.getInstance().getConfig()
                .getBoolean("prone.crawl_allow_jump", false);

        if (!movedH && !movedY) return;
        if (!crawling && movementDisabled) {
            org.bukkit.Location locked = from.clone();
            locked.setYaw(to.getYaw());
            locked.setPitch(to.getPitch());
            locked.setY(Math.min(to.getY(), from.getY()));
            event.setTo(locked);
        } else if (crawling && movedY && !crawlAllowJump && player.getVelocity().getY() > 0.1) {
            org.bukkit.Location noJump = to.clone();
            noJump.setY(from.getY());
            event.setTo(noJump);
        }
        if (surrenderRequireStill) cancelSurrender(player, data, false);
        if (ReanimateMC.getInstance().getConfig().getBoolean("self_revive.cancel_on_move", true)) {
            koManager.cancelSelfRevive(player, true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        boolean restricted = ReanimateMC.getInstance().getConfig()
                .getBoolean("knockout.enable_commands_allowed");
        if (!koManager.isKO(player) || player.isOp() || !restricted) return;

        List<String> allowed = ReanimateMC.getInstance().getConfig()
                .getStringList("knockout.allowed_commands");
        if (!GameplayRules.commandAllowed(event.getMessage(), allowed)) {
            event.setCancelled(true);
            player.sendMessage(ReanimateMC.lang.get("no_permission_ko"));
        }
    }

    /** Explicit cancellation can trigger distress, subject to the configured cooldown. */
    private void cancelSurrender(Player player, KOData data, boolean sendDistress) {
        if (data.getSuicideTaskId() == -1) return;
        Bukkit.getScheduler().cancelTask(data.getSuicideTaskId());
        data.setSuicideTaskId(-1);

        // Message is always sent so the player knows the surrender was cancelled
        player.sendMessage(ReanimateMC.lang.get("ko_shift_click_cancelled"));

        if (sendDistress) koManager.sendDistress(player);
    }
}
