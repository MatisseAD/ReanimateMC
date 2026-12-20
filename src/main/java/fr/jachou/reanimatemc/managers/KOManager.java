package fr.jachou.reanimatemc.managers;

import fr.jachou.reanimatemc.utils.GameplayRules;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;

import fr.jachou.reanimatemc.ReanimateMC;
import fr.jachou.reanimatemc.api.PlayerKOEvent;
import fr.jachou.reanimatemc.api.PlayerReanimatedEvent;
import fr.jachou.reanimatemc.data.KOData;
import fr.jachou.reanimatemc.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public class KOManager {
    private final JavaPlugin plugin;
    private final Map<UUID, KOData> koPlayers = new HashMap<>();
    private final YamlDataFile offlineFile;
    private final YamlConfiguration offlineConfig;
    private static final String MARKER_TAG = "reanimatemc.marker";

    public KOManager(JavaPlugin plugin) {
        this.plugin = plugin;
        offlineFile = new YamlDataFile(plugin, "offlineko.yml");
        offlineConfig = offlineFile.load(yaml -> {
            for (String key : yaml.getKeys(false)) {
                UUID.fromString(key);
                if ((!yaml.isLong(key) && !yaml.isInt(key)) || yaml.getLong(key) < 0) {
                    throw new IllegalArgumentException("Invalid K.O. deadline for " + key);
                }
            }
        });
    }

    public void setKO(Player player) {
        setKO(player, plugin.getConfig().getInt("knockout.duration_seconds", 30));
    }

    public void setKO(Player player, int durationSeconds) {
        beginKO(player, System.currentTimeMillis() + Math.max(1, durationSeconds) * 1000L, false);
    }

    private void beginKO(Player player, long deadline, boolean restoring) {
        long now = System.currentTimeMillis();
        int durationSeconds = (int) Math.min(Integer.MAX_VALUE, GameplayRules.remainingSeconds(deadline, now));
        if (isKO(player) || !player.isOnline() || player.isDead()) return;
        PlayerKOEvent event = new PlayerKOEvent(player, durationSeconds);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled() || isKO(player) || !player.isOnline() || player.isDead()) return;

        KOData data = new KOData();
        data.setKo(true);
        data.setOriginallyGlowing(player.isGlowing());
        data.setOriginallySwimming(player.isSwimming());
        data.setCrawling(canCrawl(player) && plugin.getConfig().getBoolean("prone.auto_crawl"));
        if (plugin.getConfig().getBoolean("tablist.enabled")) {
            data.setOriginalListName(player.getPlayerListName());
            player.setPlayerListName(ChatColor.RED + "[KO] " + player.getName());
        }
        data.setEndTimestamp(deadline);
        LootManager.closeFor(player);
        koPlayers.put(player.getUniqueId(), data);
        player.setHealth(Math.min(1.0, player.getMaxHealth()));
        player.setGlowing(true);
        if (!plugin.getConfig().getBoolean("knockout.mobs_attack_ko", false)) {
            for (var nearby : player.getWorld().getNearbyEntities(player.getLocation(), 48, 48, 48)) {
                if (nearby instanceof Mob mob && player.equals(mob.getTarget())) mob.setTarget(null);
            }
        }
        applyKOEffects(player, data);
        data.setLabel(createMarker(player, 2.1));
        long ticks = Math.max(1, Math.min(20L * Integer.MAX_VALUE, (deadline - now - 1) / 50 + 1));
        data.setTaskId(Bukkit.getScheduler().runTaskLater(plugin, () -> expire(player, data), ticks).getTaskId());
        data.setBarTaskId(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (getKOData(player) != data) return;
            long seconds = getRemainingKOSeconds(player);
            if (seconds == 0) {
                expire(player, data);
                return;
            }
            applyKOEffects(player, data);
            if (!isChannelingSelfRevive(player)) {
                Utils.sendActionBar(player, ReanimateMC.lang.get("actionbar_ko_countdown", "time", String.valueOf(seconds)));
            }
            ArmorStand label = data.getLabel();
            if (label == null || !label.isValid()) {
                label = createMarker(player, 2.1);
                data.setLabel(label);
            }
            label.setCustomName(ChatColor.RED + "KO - " + seconds + "s");
            label.teleport(player.getLocation().add(0, 2.1, 0));
        }, 1L, 20L).getTaskId());
        player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("ko_set"));
        if (!restoring) ReanimateMC.getInstance().getStatsManager().addKnockout();
    }

    private void expire(Player player, KOData expected) {
        if (getKOData(player) != expected) return;
        clearKO(player);
        player.setHealth(0);
        player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("death_natural"));
    }

    private ArmorStand createMarker(Player player, double height) {
        ArmorStand marker = (ArmorStand) player.getWorld().spawnEntity(
                player.getLocation().add(0, height, 0), EntityType.ARMOR_STAND);
        marker.addScoreboardTag(MARKER_TAG);
        marker.setPersistent(false);
        marker.setInvisible(true);
        marker.setMarker(true);
        marker.setInvulnerable(true);
        marker.setCustomNameVisible(true);
        marker.setGravity(false);
        return marker;
    }

    public boolean canCrawl(Player player) {
        return plugin.getConfig().getBoolean("prone.enabled", true)
                && plugin.getConfig().getBoolean("prone.allow_crawl", false)
                && player.hasPermission("reanimatemc.crawl");
    }

    private void applyKOEffects(Player player, KOData data) {
        var config = plugin.getConfig();
        boolean prone = config.getBoolean("prone.enabled", true);
        boolean crawling = data.isCrawling() && canCrawl(player);
        int slow = crawling ? config.getInt("prone.crawl_slowness_level", 5)
                : config.getBoolean("knockout.movement_disabled", true) ? 255 : config.getInt("knockout.fatigue_level");
        maintainEffect(player, data, PotionEffectType.SLOWNESS, slow);
        maintainEffect(player, data, PotionEffectType.WEAKNESS, config.getInt("knockout.weakness_level"));
        maintainEffect(player, data, PotionEffectType.BLINDNESS, config.getBoolean("knockout.blindness") ? 1 : 0);
        maintainEffect(player, data, PotionEffectType.NAUSEA,
                crawling && config.getBoolean("knockout.crawl_nausea_enabled", true)
                        ? config.getInt("knockout.crawl_nausea_level", 1) : 0);
        if (prone && !player.isSwimming()) player.setSwimming(true);
    }

    // Short leases expire even after a crash. Leave effects supplied by other plugins alone.
    private void maintainEffect(Player player, KOData data, PotionEffectType type, int level) {
        PotionEffect current = player.getPotionEffect(type);
        Integer previous = data.getAppliedEffects().remove(type);
        if (current != null) {
            if (previous == null || current.getAmplifier() != previous || current.getDuration() > 60
                    || current.getDuration() < 0 || current.hasParticles()) return;
            if (level <= 0 || previous != level - 1) player.removePotionEffect(type);
        }
        if (level > 0) {
            int amplifier = Math.min(254, level - 1);
            player.addPotionEffect(new PotionEffect(type, 60, amplifier, false, false));
            data.getAppliedEffects().put(type, amplifier);
        }
    }

    public boolean isKO(Player player) {
        return koPlayers.containsKey(player.getUniqueId());
    }

    public KOData getKOData(Player player) {
        return koPlayers.get(player.getUniqueId());
    }

    public long getRemainingKOSeconds(Player player) {
        KOData data = getKOData(player);
        return data == null ? 0 : GameplayRules.remainingSeconds(data.getEndTimestamp(), System.currentTimeMillis());
    }

    public void revive(Player player, Player reviver) {
        revive(player, reviver, false);
    }

    private void revive(Player player, Player reviver, boolean self) {
        if (!isKO(player) || player.isDead()) return;
        clearKO(player);
        String effects = self ? "self_revive.effects_on_selfrevive." : "effects_on_revive.";
        double hp = plugin.getConfig().getDouble(self ? "self_revive.health_restored" : "reanimation.health_restored", self ? 2 : 4);
        player.setHealth(GameplayRules.bounded(hp, 1, player.getMaxHealth()));
        temporaryEffect(player, PotionEffectType.NAUSEA, effects + "nausea", 0);
        temporaryEffect(player, PotionEffectType.SLOWNESS, effects + "slowness", 1);
        temporaryEffect(player, PotionEffectType.RESISTANCE, effects + "resistance", self ? 0 : 1);
        player.sendMessage(ChatColor.GREEN + ReanimateMC.lang.get(self ? "selfrevive_success" : "revived"));
        ReanimateMC.getInstance().getStatsManager().addRevive();
        Bukkit.getPluginManager().callEvent(new PlayerReanimatedEvent(player, reviver, true));
    }

    private void temporaryEffect(Player player, PotionEffectType type, String key, int amplifier) {
        int seconds = plugin.getConfig().getInt(key);
        if (seconds > 0) player.addPotionEffect(new PotionEffect(type, Math.min(Integer.MAX_VALUE / 20, seconds) * 20, amplifier));
    }

    public void execute(Player victim) {
        if (!isKO(victim)) return;
        clearKO(victim);
        victim.setHealth(0);
        victim.sendMessage(ChatColor.RED + ReanimateMC.lang.get("executed"));
        if (plugin.getConfig().getBoolean("execution.message_broadcast", true)) {
            Bukkit.broadcastMessage(ChatColor.DARK_RED + ReanimateMC.lang.get("execution_broadcast", "player", victim.getName()));
        }
    }

    public void suicide(Player player) {
        if (!isKO(player)) return;
        clearKO(player);
        player.setHealth(0);
        player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("suicide_complete"));
    }

    public void clearKO(Player player) {
        KOData data = koPlayers.remove(player.getUniqueId());
        if (data == null) return;
        dispose(data);
        LootManager.closeFor(player);
        for (PotionEffectType type : List.copyOf(data.getAppliedEffects().keySet())) maintainEffect(player, data, type, 0);
        player.setGlowing(data.wasGlowing());
        player.setSwimming(data.wasSwimming());
        if (data.getOriginalListName() != null) player.setPlayerListName(data.getOriginalListName());
    }

    private void dispose(KOData data) {
        data.setKo(false);
        for (int id : new int[]{data.getTaskId(), data.getBarTaskId(), data.getEffectEnforcerId(),
                data.getSuicideTaskId(), data.getSelfReviveTaskId()}) {
            if (id >= 0) Bukkit.getScheduler().cancelTask(id);
        }
        if (data.getMount() != null) data.getMount().remove();
        if (data.getLabel() != null) data.getLabel().remove();
        if (data.getHelpMarker() != null) data.getHelpMarker().remove();
    }

    public void cancelAllTasks() {
        for (UUID uuid : List.copyOf(koPlayers.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) clearKO(player);
            else dispose(koPlayers.remove(uuid));
        }
    }

    public void toggleCrawl(Player player) {
        KOData data = getKOData(player);
        if (data == null || !canCrawl(player)) return;
        data.setCrawling(!data.isCrawling());
        applyKOEffects(player, data);
        player.sendMessage(ChatColor.GREEN + ReanimateMC.lang.get(data.isCrawling() ? "crawl_enabled" : "crawl_disabled"));
    }

    public void handleLogout(Player player) {
        KOData data = getKOData(player);
        if (data == null) return;
        offlineConfig.set(player.getUniqueId().toString(), data.getEndTimestamp());
        offlineFile.save(offlineConfig);
        clearKO(player);
    }

    public void resumeKO(Player player) {
        long deadline = takeDeadline(player.getUniqueId());
        if (deadline < 0) return;
        if (deadline <= System.currentTimeMillis()) player.setHealth(0);
        else beginKO(player, deadline, true);
    }

    public long pullOfflineKO(UUID uuid) {
        long deadline = takeDeadline(uuid);
        return deadline < 0 ? -1 : Math.min(Integer.MAX_VALUE, GameplayRules.remainingSeconds(deadline, System.currentTimeMillis()));
    }

    private long takeDeadline(UUID uuid) {
        String key = uuid.toString();
        if (!offlineConfig.contains(key)) return -1;
        long deadline = offlineConfig.getLong(key, -1);
        offlineConfig.set(key, null);
        offlineFile.save(offlineConfig);
        return deadline;
    }

    public int purgeOrphanedHolograms() {
        java.util.Set<UUID> tracked = new java.util.HashSet<>();
        for (KOData data : koPlayers.values()) {
            if (data.getLabel() != null) tracked.add(data.getLabel().getUniqueId());
            if (data.getHelpMarker() != null) tracked.add(data.getHelpMarker().getUniqueId());
        }
        int removed = 0;
        for (var world : Bukkit.getWorlds()) {
            for (ArmorStand stand : world.getEntitiesByClass(ArmorStand.class)) {
                if (stand.getScoreboardTags().contains(MARKER_TAG) && !tracked.contains(stand.getUniqueId())) {
                    stand.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    public java.util.Set<UUID> getKOPlayerUUIDs() {
        return java.util.Set.copyOf(koPlayers.keySet());
    }

    /** Called by PlayerDamageListener to track when the player last took damage. */
    public void trackLastDamage(Player player) {
        KOData data = koPlayers.get(player.getUniqueId());
        if (data != null) data.setLastDamageTime(System.currentTimeMillis());
    }

    /**
     * Attempts to start a self-revive for the given K.O.'d player.
     *
     * <p>Validates: system enabled, player is KO, not already channeling,
     * max uses not exceeded, cooldown not active, combat check, items present.
     * On success, starts a timed progress bar. Consuming items and applying
     * post-revive effects happen on completion.
     *
     * @return {@code true} if the channel started, {@code false} with message sent.
     */
    public boolean startSelfRevive(Player player) {
        if (!plugin.getConfig().getBoolean("self_revive.enabled", true)) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_disabled"));
            return false;
        }
        if (!isKO(player)) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("not_in_ko"));
            return false;
        }

        KOData data = koPlayers.get(player.getUniqueId());

        if (data.getSelfReviveTaskId() != -1) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_already_channeling"));
            return false;
        }

        int maxUses = plugin.getConfig().getInt("self_revive.max_uses_per_ko", 1);
        if (maxUses > 0 && data.getSelfReviveUses() >= maxUses) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_max_uses",
                    "max", String.valueOf(maxUses)));
            return false;
        }

        long cooldownMs = plugin.getConfig().getLong("self_revive.cooldown_seconds", 120) * 1000L;
        if (cooldownMs > 0 && hasSelfReviveCooldown(player, cooldownMs)) {
            long remaining = selfReviveCooldownRemaining(player, cooldownMs);
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_cooldown",
                    "time", String.valueOf(Math.max(1, remaining))));
            return false;
        }

        int combatBlock = plugin.getConfig().getInt("self_revive.combat_block_seconds", 0);
        if (combatBlock > 0) {
            long elapsed = System.currentTimeMillis() - data.getLastDamageTime();
            if (elapsed < combatBlock * 1000L) {
                long remaining = combatBlock - (elapsed / 1000L);
                player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_combat_block",
                        "time", String.valueOf(Math.max(1, remaining))));
                return false;
            }
        }

        List<ItemStack> requiredItems = selfReviveCost();
        if (requiredItems == null) {
            plugin.getLogger().warning("Invalid self_revive.required_items in config.yml");
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_disabled"));
            return false;
        }
        if (!hasItems(player, requiredItems)) return false;

        // All checks passed — start channel
        player.sendMessage(ChatColor.GREEN + ReanimateMC.lang.get("selfrevive_start"));
        int totalTicks = Math.max(1, plugin.getConfig().getInt("self_revive.duration_ticks", 200));
        final int[] elapsed = {0};
        int taskId = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (getKOData(player) != data) return;
            if (!player.isOnline() || player.isDead() || !player.hasPermission("reanimatemc.selfrevive")
                    || !plugin.getConfig().getBoolean("self_revive.enabled", true)) {
                cancelSelfRevive(player, false);
                return;
            }
            elapsed[0]++;
            int pct = (int) ((elapsed[0] / (double) totalTicks) * 100);
            String bar = buildSelfReviveBar(pct);
            Utils.sendActionBar(player, ChatColor.YELLOW + ReanimateMC.lang.get(
                    "selfrevive_progress_bar", "bar", bar, "pct", String.valueOf(pct)));

            if (elapsed[0] >= totalTicks) {
                cancelSelfRevive(player, false);
                if (!hasItems(player, requiredItems)) return;
                for (ItemStack item : requiredItems) player.getInventory().removeItem(item);
                data.incrementSelfReviveUses();
                if (cooldownMs > 0) setSelfReviveCooldownStart(player);
                revive(player, player, true);
            }
        }, 0L, 1L).getTaskId();

        data.setSelfReviveTaskId(taskId);
        return true;
    }

    /**
     * Cancels an in-progress self-revive channel.
     *
     * @param sendMessage whether to notify the player of the cancellation.
     */
    public void cancelSelfRevive(Player player, boolean sendMessage) {
        KOData data = koPlayers.get(player.getUniqueId());
        if (data == null || data.getSelfReviveTaskId() == -1) return;
        Bukkit.getScheduler().cancelTask(data.getSelfReviveTaskId());
        data.setSelfReviveTaskId(-1);
        if (sendMessage) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_cancelled"));
        }
    }

    /** Returns true if the player is currently channeling a self-revive. */
    public boolean isChannelingSelfRevive(Player player) {
        KOData data = koPlayers.get(player.getUniqueId());
        return data != null && data.getSelfReviveTaskId() != -1;
    }

    private List<ItemStack> selfReviveCost() {
        if (!plugin.getConfig().getBoolean("self_revive.require_items", true)) return List.of();
        List<?> entries = plugin.getConfig().getList("self_revive.required_items");
        Map<Material, Integer> amounts = new java.util.LinkedHashMap<>();
        if (entries == null || entries.isEmpty()) return null;
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> values)) return null;
            Material material = Material.matchMaterial(String.valueOf(values.get("material")));
            Object amount = values.containsKey("amount") ? values.get("amount") : 1;
            if (material == null || !material.isItem() || material.isAir()
                    || !GameplayRules.addRequirement(amounts, material, amount)) return null;
        }
        return amounts.entrySet().stream().map(e -> new ItemStack(e.getKey(), e.getValue())).toList();
    }

    private boolean hasItems(Player player, List<ItemStack> required) {
        for (ItemStack item : required) {
            if (!player.getInventory().containsAtLeast(item, item.getAmount())) {
                player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("selfrevive_missing_items",
                        "item", item.getType().name().replace('_', ' ').toLowerCase(java.util.Locale.ROOT),
                        "amount", String.valueOf(item.getAmount())));
                return false;
            }
        }
        return true;
    }

    private String buildSelfReviveBar(int pct) {
        int total  = 10;
        int filled = (int) Math.round(pct / 10.0);
        return ChatColor.YELLOW + "█".repeat(filled) + ChatColor.DARK_GRAY + "█".repeat(total - filled);
    }

    private final Map<UUID, Long> selfReviveCooldownMap = new HashMap<>();

    private void setSelfReviveCooldownStart(Player player) {
        UUID id = player.getUniqueId();
        long started = System.currentTimeMillis();
        selfReviveCooldownMap.put(id, started);
        long seconds = plugin.getConfig().getInt("self_revive.cooldown_seconds", 120);
        Bukkit.getScheduler().runTaskLater(plugin, () -> selfReviveCooldownMap.remove(id, started), seconds * 20L);
    }

    private boolean hasSelfReviveCooldown(Player player, long cooldownMs) {
        Long start = selfReviveCooldownMap.get(player.getUniqueId());
        if (start == null) return false;
        return (System.currentTimeMillis() - start) < cooldownMs;
    }

    private long selfReviveCooldownRemaining(Player player, long cooldownMs) {
        Long start = selfReviveCooldownMap.get(player.getUniqueId());
        if (start == null) return 0;
        long elapsed = System.currentTimeMillis() - start;
        return Math.max(0, (cooldownMs - elapsed) / 1000L);
    }

    public void sendDistressForced(Player player) {
        KOData data = getKOData(player);
        if (data == null || data.isDistressForced() || !plugin.getConfig().getBoolean("knockout.distress.enabled", true)) return;
        data.setDistressForced(true);
        broadcastDistress(player, data);
    }

    public void sendDistress(Player player) {
        if (!isKO(player)) return;
        if (!ReanimateMC.getInstance().getConfig().getBoolean("knockout.distress.enabled", true)) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("distress_disabled"));
            return;
        }
        if (!player.hasPermission("reanimatemc.distress") && !player.isOp()) {
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("no_permission"));
            return;
        }

        KOData data = koPlayers.get(player.getUniqueId());
        long cooldownMs = ReanimateMC.getInstance().getConfig()
                .getLong("knockout.distress.cooldown_seconds", 15) * 1000L;
        long now = System.currentTimeMillis();
        long elapsed = now - data.getLastDistressTime();
        if (elapsed < cooldownMs) {
            long remaining = (cooldownMs - elapsed) / 1000L;
            player.sendMessage(ChatColor.RED + ReanimateMC.lang.get("distress_cooldown",
                    "time", String.valueOf(Math.max(1, remaining))));
            return;
        }
        broadcastDistress(player, data);
    }

    private void broadcastDistress(Player player, KOData data) {
        data.setLastDistressTime(System.currentTimeMillis());
        if (data.getHelpMarker() != null) data.getHelpMarker().remove();
        ArmorStand marker = createMarker(player, 0);
        marker.setGlowing(true);
        marker.setCustomName(ChatColor.RED + "HELP!");
        data.setHelpMarker(marker);

        String msg = ReanimateMC.lang.get("distress_broadcast", "player", player.getName(),
                "x", String.valueOf(player.getLocation().getBlockX()),
                "y", String.valueOf(player.getLocation().getBlockY()),
                "z", String.valueOf(player.getLocation().getBlockZ()));
        Bukkit.broadcastMessage(ChatColor.GOLD + msg);
        player.sendMessage(ChatColor.GREEN + ReanimateMC.lang.get("distress_sent"));
    }
}