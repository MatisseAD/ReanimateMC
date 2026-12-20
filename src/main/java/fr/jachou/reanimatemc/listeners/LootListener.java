package fr.jachou.reanimatemc.listeners;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.managers.LootManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryInteractEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class LootListener implements Listener {
    @EventHandler
    public void onClick(InventoryClickEvent event) {
        validate(event);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        validate(event);
    }

    private void validate(InventoryInteractEvent event) {
        if (!(event.getWhoClicked() instanceof Player viewer) || !LootManager.isLooting(viewer)) return;
        if (!LootManager.canLoot(viewer, LootManager.getLootTarget(viewer))) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(ReanimateMC.getInstance(), () -> {
                if (LootManager.isLooting(viewer)) viewer.closeInventory();
            });
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) LootManager.stopLoot(player);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        LootManager.closeFor(event.getPlayer());
    }
}
