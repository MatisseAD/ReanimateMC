package fr.jachou.reanimatemc.listeners;

import fr.jachou.reanimatemc.managers.KOManager;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public class TotemListener implements Listener {
    private final KOManager koManager;
    public TotemListener(KOManager koManager) {
        this.koManager = koManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUseTotem(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        Player player = event.getPlayer();
        if (!koManager.isKO(player)) {
            return;
        }

        EquipmentSlot slot = event.getHand();
        if (event.useItemInHand() == Event.Result.DENY || event.getMaterial() != Material.TOTEM_OF_UNDYING
                || (slot != EquipmentSlot.HAND && slot != EquipmentSlot.OFF_HAND)) return;
        // The hand can have changed since the interaction was created.
        ItemStack item = player.getInventory().getItem(slot);
        if (item.getType() != Material.TOTEM_OF_UNDYING || item.getAmount() < 1) return;
        event.setCancelled(true);
        item.setAmount(item.getAmount() - 1);
        player.getInventory().setItem(slot, item.getAmount() == 0 ? null : item);

        koManager.revive(player, player);
    }
}
