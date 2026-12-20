package fr.jachou.reanimatemc.listeners;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.managers.KOManager;
import fr.jachou.reanimatemc.data.KOData;
import fr.jachou.reanimatemc.managers.LootManager;
import fr.jachou.reanimatemc.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ReanimationListener implements Listener {
    private final KOManager koManager;
    private final Map<UUID, BukkitTask> activeReviveTasks = new HashMap<>();
    private final Map<UUID, Long> nextRescue = new HashMap<>();
    private final Map<UUID, Long> nextRescuer = new HashMap<>();

    private boolean coolingDown(Player rescuer, Player target) {
        long now = System.currentTimeMillis();
        long deadline = Math.max(nextRescue.getOrDefault(target.getUniqueId(), 0L),
                nextRescuer.getOrDefault(rescuer.getUniqueId(), 0L));
        if (deadline <= now) return false;
        rescuer.sendMessage(ChatColor.RED + ReanimateMC.lang.get("revive_cooldown",
                "time", String.valueOf(1 + (deadline - now - 1) / 1000)));
        return true;
    }

    private void cooldown(Map<UUID, Long> deadlines, UUID id, String path) {
        int seconds = ReanimateMC.getInstance().getConfig().getInt(path);
        if (seconds <= 0) return;
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        deadlines.put(id, deadline);
        Bukkit.getScheduler().runTaskLater(ReanimateMC.getInstance(), () -> deadlines.remove(id, deadline), seconds * 20L);
    }

    public ReanimationListener(KOManager koManager) {
        this.koManager = koManager;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Player)) return;

        if (event.getHand() != EquipmentSlot.HAND) return;

        Player target = (Player) event.getRightClicked();
        Player reviver = event.getPlayer();

        // Ignore NPCs
        if (Utils.isNPC(target) || Utils.isNPC(reviver)) return;

        // Only interact with KO players
        if (!koManager.isKO(target) || koManager.isKO(reviver)) return;
        if (!reviver.isSneaking() && reviver.getInventory().getItemInMainHand().getType().isAir()
                && LootManager.canLoot(reviver, target)) {
            event.setCancelled(true);
            LootManager.startLoot(reviver, target);
            return;
        }
        if (!reviver.hasPermission("reanimatemc.revive")) {
            reviver.sendMessage(ChatColor.RED + ReanimateMC.lang.get("no_permission"));
            return;
        }

        // Must be sneaking
        if (!reviver.isSneaking()) {
            reviver.sendMessage(ChatColor.RED + ReanimateMC.lang.get("not_sneaking"));
            return;
        }

        // Check if reviver is already running a revive task
        if (activeReviveTasks.containsKey(reviver.getUniqueId())) {
            reviver.sendMessage(ChatColor.YELLOW + ReanimateMC.lang.get("npc_already_reviving"));
            return;
        }

        if (coolingDown(reviver, target)) return;

        // Check required item (if configured)
        boolean requireSpecial = ReanimateMC.getInstance().getConfig()
                .getBoolean("reanimation.require_special_item", true);
        String requiredItemName = ReanimateMC.getInstance().getConfig()
                .getString("reanimation.required_item", "GOLDEN_APPLE");
        ItemStack inHand = reviver.getInventory().getItemInMainHand();

        if (requireSpecial) {
            if (inHand.getType().isAir() || !inHand.getType().toString().equalsIgnoreCase(requiredItemName)) {
                reviver.sendMessage(ChatColor.RED +
                        ReanimateMC.lang.get("special_item_required", "item", requiredItemName));
                return;
            }
        }

        // All preliminary checks passed. Begin the holding process.
        int durationTicks = ReanimateMC.getInstance().getConfig()
                .getInt("reanimation.duration_ticks", 100);
        StartReviveTask task = new StartReviveTask(reviver, target, requireSpecial ? inHand.getType() : null, durationTicks);
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskTimer(
                ReanimateMC.getInstance(),
                task,
                0L,
                1L
        );
        task.setTaskReference(bukkitTask);

        // Store so we can cancel if needed
        activeReviveTasks.put(reviver.getUniqueId(), bukkitTask);
        reviver.sendMessage(ChatColor.GREEN + ReanimateMC.lang.get("revive_start"));
    }

    /**
     * Inner class representing the repeating task that checks each tick whether the reviver
     * is still valid (sneaking, holding item, still target in sight, target still KO).
     * If duration fully passes, completes the revival; else cancels on any failure.
     */
    private class StartReviveTask implements Runnable {
        private final Player reviver;
        private final Player target;
        private final KOData session;
        private final org.bukkit.Location startPos;
        private final Material requiredItem;
        private final int totalTicks;
        private int ticksElapsed = 0;
        private BukkitTask taskRef;

        StartReviveTask(Player reviver, Player target, Material requiredItem, int totalTicks) {
            this.reviver = reviver;
            this.target = target;
            this.requiredItem = requiredItem;
            this.session = koManager.getKOData(target);
            this.startPos = reviver.getLocation();
            this.totalTicks = Math.max(1, totalTicks);
        }

        void setTaskReference(BukkitTask ref) {
            this.taskRef = ref;
        }

        @Override
        public void run() {
            if (!reviver.isOnline() || !target.isOnline() || reviver.isDead() || target.isDead()
                    || koManager.isKO(reviver) || koManager.getKOData(target) != session
                    || reviver.getWorld() != target.getWorld() || !reviver.hasPermission("reanimatemc.revive")
                    || !reviver.hasLineOfSight(target)) {
                cancelRevive(ReanimateMC.lang.get("revive_cancelled"));
                return;
            }
            if (!reviver.isSneaking()) {
                cancelRevive(ReanimateMC.lang.get("revive_cancelled_sneak"));
                return;
            }

            // Reviver must stay still
            if (reviver.getWorld() != startPos.getWorld() || startPos.distanceSquared(reviver.getLocation()) > 0.0025) {
                cancelRevive(ReanimateMC.lang.get("revive_cancelled_moved"));
                return;
            }
            if (requiredItem != null && reviver.getInventory().getItemInMainHand().getType() != requiredItem) {
                cancelRevive(ReanimateMC.lang.get("special_item_required", "item", requiredItem.name()));
                return;
            }

            RayTraceResult ray = reviver.getWorld().rayTraceEntities(
                    reviver.getEyeLocation(),
                    reviver.getEyeLocation().getDirection(),
                    4.0,
                    entity -> entity instanceof Player && entity.equals(target)
            );
            if (ray == null || !(ray.getHitEntity() instanceof Player)
                    || !((Player) ray.getHitEntity()).getUniqueId().equals(target.getUniqueId())) {
                cancelRevive(ReanimateMC.lang.get("revive_cancelled"));
                return;
            }

            ticksElapsed++;
            int percent = (int) (((double) ticksElapsed / totalTicks) * 100);
            Utils.sendActionBar(reviver,
                    ChatColor.YELLOW + ReanimateMC.lang.get("actionbar_revive_progress", "percent", percent + "%"));

            if (ticksElapsed >= totalTicks) {
                if (requiredItem != null) {
                    ItemStack stack = reviver.getInventory().getItemInMainHand();
                    stack.setAmount(stack.getAmount() - 1);
                    reviver.getInventory().setItemInMainHand(stack.getAmount() == 0 ? null : stack);
                }
                cooldown(nextRescue, target.getUniqueId(), "reanimation.cooldown");
                cooldown(nextRescuer, reviver.getUniqueId(), "reanimation.revive_cooldown");
                koManager.revive(target, reviver);
                target.sendMessage(ChatColor.GREEN +
                        ReanimateMC.lang.get("revived_by", "player", reviver.getName()));
                reviver.sendMessage(ChatColor.GREEN +
                        ReanimateMC.lang.get("revived_confirmation", "player", target.getName()));

                taskRef.cancel();
                activeReviveTasks.remove(reviver.getUniqueId());
            }
        }

        private void cancelRevive(String message) {
            if (reviver.isOnline()) reviver.sendMessage(ChatColor.RED + message);
            taskRef.cancel();
            activeReviveTasks.remove(reviver.getUniqueId());
        }
    }
}