package fr.jachou.reanimatemc.hooks;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Economy operations fail closed when Vault or its provider is unavailable. */
public final class VaultHook {
    private final JavaPlugin plugin;

    public VaultHook(JavaPlugin plugin) {
        this.plugin = plugin;
        Provider current = provider();
        if (current != null) plugin.getLogger().info("Vault economy hooked: " + current.economy.getName());
    }

    // Keep Vault types off this class's field and method signatures, including for reflective callers.
    private record Provider(Economy economy) {
        static Provider lookup(JavaPlugin plugin) {
            var registration = plugin.getServer().getServicesManager().getRegistration(Economy.class);
            if (registration == null) return null;
            Economy economy = registration.getProvider();
            return economy != null && economy.isEnabled() ? new Provider(economy) : null;
        }
    }

    /** Providers may register after startup or be withdrawn while the server is running. */
    private Provider provider() {
        return plugin.getServer().getPluginManager().isPluginEnabled("Vault") ? Provider.lookup(plugin) : null;
    }

    public boolean isEnabled() {
        return provider() != null;
    }

    public double getBalance(Player player) {
        Provider current = provider();
        return current == null ? 0 : current.economy.getBalance(player);
    }

    public boolean withdraw(Player player, double amount) {
        if (!Double.isFinite(amount) || amount < 0) return false;
        Provider current = provider();
        return current != null && current.economy.has(player, amount)
                && current.economy.withdrawPlayer(player, amount).transactionSuccess();
    }

    public boolean deposit(Player player, double amount) {
        if (!Double.isFinite(amount) || amount < 0) return false;
        Provider current = provider();
        return current != null && current.economy.depositPlayer(player, amount).transactionSuccess();
    }

    public String format(double amount) {
        Provider current = provider();
        return current == null ? String.valueOf(amount) : current.economy.format(amount);
    }
}
