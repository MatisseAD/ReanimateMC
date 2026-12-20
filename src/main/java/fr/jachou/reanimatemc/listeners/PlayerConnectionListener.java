package fr.jachou.reanimatemc.listeners;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.managers.KOManager;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.entity.Player;

public class PlayerConnectionListener implements Listener {
    private final KOManager koManager;

    public PlayerConnectionListener(KOManager manager) {
        this.koManager = manager;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        koManager.handleLogout(player);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        koManager.resumeKO(player);
        ReanimateMC.getInstance().getNpcSummonManager().restore(player);
    }

    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent event) {
        var plugin = ReanimateMC.getInstance();
        plugin.getServer().getScheduler().runTask(plugin, () -> plugin.getNpcSummonManager().restore(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        koManager.clearKO(event.getEntity());
    }
}
