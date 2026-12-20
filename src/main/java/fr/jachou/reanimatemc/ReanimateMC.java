/* LICENSE BEGIN
    * This file is part of ReanimateMC.
    * ReanimateMC is under the proprietary of Frouzie.
    * You are not allowed to redistribute it and/or modify it.
LICENSE END
 */

package fr.jachou.reanimatemc;


import fr.jachou.reanimatemc.commands.ReanimateMCCommand;
import fr.jachou.reanimatemc.externals.Metrics;
import fr.jachou.reanimatemc.gui.ConfigGUI;
import fr.jachou.reanimatemc.hooks.PlaceholderHook;
import fr.jachou.reanimatemc.hooks.VaultHook;
import fr.jachou.reanimatemc.listeners.*;
import fr.jachou.reanimatemc.managers.KOManager;
import fr.jachou.reanimatemc.managers.NPCSummonManager;
import fr.jachou.reanimatemc.managers.StatsManager;
import fr.jachou.reanimatemc.utils.Lang;
import fr.jachou.reanimatemc.utils.updater.UpdateChecker;
import fr.jachou.reanimatemc.utils.updater.UpdateNotifier;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.InvalidConfigurationException;

import java.io.File;
import java.io.IOException;

public class ReanimateMC extends JavaPlugin {

    private static ReanimateMC instance;
    private KOManager koManager;
    private StatsManager statsManager;
    private NPCSummonManager npcSummonManager;
    private VaultHook vault;
    public static Lang lang;
    private ConfigGUI configGui;
    private UpdateNotifier notifier;
    private Runnable unregisterExpansion;

    public StatsManager getStatsManager() {
        return statsManager;
    }

    public static ReanimateMC getInstance() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig(); // Création (si nécessaire) du fichier config.yml
        if (!reloadSettings()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // Langues
        lang = new Lang(this);

        // Statistics manager
        statsManager = new StatsManager(this);

        // Inclure les Metrics
        int pluginId = 20034;
        new Metrics(this, pluginId);

        // Initialisation du gestionnaire des états K.O.
        koManager = new KOManager(this);

        // Vault hook (soft dependency)
        vault = new VaultHook(this);

        // Initialisation du gestionnaire de NPCs
        npcSummonManager = new NPCSummonManager(this, koManager, vault);

        // PlaceholderAPI expansion (soft dependency)
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            PlaceholderHook expansion = new PlaceholderHook(this, koManager, npcSummonManager);
            if (expansion.register()) {
                unregisterExpansion = expansion::unregister;
                getLogger().info("PlaceholderAPI expansion registered.");
            }
        }

        // Instantiate and register GUI listener
        configGui = new ConfigGUI(this);
        getServer().getPluginManager().registerEvents(configGui, this);

        // Enregistrement des écouteurs d’événements
        getServer().getPluginManager().registerEvents(new PlayerDamageListener(koManager, npcSummonManager), this);
        getServer().getPluginManager().registerEvents(new NPCDamageListener(npcSummonManager), this);
        getServer().getPluginManager().registerEvents(new KOProtectionListener(koManager), this);
        getServer().getPluginManager().registerEvents(new ReanimationListener(koManager), this);
        getServer().getPluginManager().registerEvents(new ExecutionListener(koManager), this);
        getServer().getPluginManager().registerEvents(new LootListener(), this);
        getServer().getPluginManager().registerEvents(new PlayerKOListener(koManager), this);
        getServer().getPluginManager().registerEvents(new TotemListener(koManager), this);
        getServer().getPluginManager().registerEvents(new PlayerConnectionListener(koManager), this);
        getServer().getPluginManager().registerEvents(new GolemManager(), this);

        // Enregistrement de la commande principale
        ReanimateMCCommand commandHandler = new ReanimateMCCommand(koManager, configGui, npcSummonManager);
        getCommand("reanimatemc").setExecutor(commandHandler);
        getCommand("reanimatemc").setTabCompleter(commandHandler);
        // Standalone aliases so /selfrevive and /sr work directly
        if (getCommand("selfrevive") != null) {
            getCommand("selfrevive").setExecutor(commandHandler);
            getCommand("selfrevive").setTabCompleter(commandHandler);
        }
        if (getCommand("cancelselfrevive") != null) {
            getCommand("cancelselfrevive").setExecutor(commandHandler);
            getCommand("cancelselfrevive").setTabCompleter(commandHandler);
        }

        Bukkit.getConsoleSender().sendMessage("ReanimateMC running on version " + getDescription().getVersion() + "!");
        notifier = new UpdateNotifier(new UpdateChecker(getDescription().getVersion()));
        Bukkit.getScheduler().runTaskTimer(this, notifier::notifyIfOutdated, 100L, 12L * 60 * 60 * 20);
        for (Player player : Bukkit.getOnlinePlayers()) koManager.resumeKO(player);

        if (!getConfig().getBoolean("setup_completed", false)) {
            Bukkit.getScheduler().runTaskLater(this, () -> {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("reanimatemc.admin") || p.hasPermission("*")) {
                        p.sendMessage(ChatColor.GOLD + lang.get("first_run_message"));
                    }
                }
            }, 40L);
        }

        getServer().getPluginManager().registerEvents(new SetupReminderListener(this), this);
    }

    public boolean reloadSettings() {
        // JavaPlugin.reloadConfig silently loads defaults after malformed YAML.
        // Validate first so merging new defaults cannot erase an administrator's file.
        try {
            new YamlConfiguration().load(new File(getDataFolder(), "config.yml"));
        } catch (IOException | InvalidConfigurationException ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "Invalid config.yml. File left unchanged.", ex);
            return false;
        }
        reloadConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        if (lang != null) lang.loadLanguage();
        return true;
    }

    @Override
    public void onDisable() {
        if (configGui != null) configGui.closeAll();
        if (unregisterExpansion != null) unregisterExpansion.run();
        if (npcSummonManager != null) npcSummonManager.cleanup();
        if (koManager != null) {
            for (Player player : Bukkit.getOnlinePlayers()) koManager.handleLogout(player);
            koManager.cancelAllTasks();
        }
        if (statsManager != null) statsManager.flush();
        instance = null;
        lang = null;
    }

    public KOManager getKoManager() {
        return koManager;
    }

    public UpdateNotifier getNotifier() {
        return notifier;
    }

    public NPCSummonManager getNpcSummonManager() {
        return npcSummonManager;
    }

    public VaultHook getVault() {
        return vault;
    }
}
