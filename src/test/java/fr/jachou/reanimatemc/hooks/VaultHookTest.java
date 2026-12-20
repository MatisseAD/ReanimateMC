package fr.jachou.reanimatemc.hooks;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VaultHookTest {
    @Test void tracksProviderRegistrationAndWithdrawalAtRuntime() {
        var plugin = mock(JavaPlugin.class);
        var server = mock(Server.class);
        var plugins = mock(PluginManager.class);
        var services = mock(ServicesManager.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getPluginManager()).thenReturn(plugins);
        when(server.getServicesManager()).thenReturn(services);
        when(plugins.isPluginEnabled("Vault")).thenReturn(true);
        var hook = new VaultHook(plugin);
        assertFalse(hook.isEnabled());

        var economy = mock(Economy.class);
        var player = mock(Player.class);
        var registration = new RegisteredServiceProvider<>(Economy.class, economy, ServicePriority.Normal, plugin);
        when(services.getRegistration(Economy.class)).thenReturn(registration);
        when(economy.isEnabled()).thenReturn(true);
        when(economy.has((OfflinePlayer) player, 5)).thenReturn(true);
        when(economy.withdrawPlayer((OfflinePlayer) player, 5))
                .thenReturn(new EconomyResponse(5, 15, EconomyResponse.ResponseType.SUCCESS, null));
        assertTrue(hook.isEnabled());
        assertFalse(hook.withdraw(player, -1));
        assertFalse(hook.withdraw(player, Double.NaN));
        assertTrue(hook.withdraw(player, 5));

        when(services.getRegistration(Economy.class)).thenReturn(null);
        assertFalse(hook.withdraw(player, 5));
        assertFalse(hook.isEnabled());
        verify(economy, times(1)).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
    }
}
