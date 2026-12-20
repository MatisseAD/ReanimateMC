package fr.jachou.reanimatemc;

import com.destroystokyo.paper.entity.Pathfinder;
import fr.jachou.reanimatemc.api.NPCSummonedEvent;
import fr.jachou.reanimatemc.api.PlayerKOEvent;
import fr.jachou.reanimatemc.data.ReanimatorNPC.ReanimatorType;
import fr.jachou.reanimatemc.hooks.VaultHook;
import fr.jachou.reanimatemc.listeners.ExecutionListener;
import fr.jachou.reanimatemc.listeners.PlayerDamageListener;
import fr.jachou.reanimatemc.managers.LootManager;
import fr.jachou.reanimatemc.managers.NPCSummonManager;
import java.util.List;
import java.util.Map;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Mob;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PluginTest {
    private ServerMock server;
    private ReanimateMC plugin;

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(ReanimateMC.class);
    }

    @AfterEach void stop() {
        MockBukkit.unmock();
    }

    @Test void pluginStartsWithoutOptionalIntegrations() {
        assertTrue(plugin.isEnabled());
        assertFalse(plugin.getVault().isEnabled());
        assertTrue(server.dispatchCommand(server.getConsoleSender(), "rmc version"));
    }

    @Test void koSessionCleansUpAndPreservesPreviousGlow() {
        var player = server.addPlayer();
        player.setGlowing(true);
        var manager = plugin.getKoManager();
        manager.setKO(player);
        var data = manager.getKOData(player);
        assertNotNull(data);
        assertEquals(1, player.getHealth());
        assertTrue(server.getScheduler().isQueued(data.getBarTaskId()));
        manager.revive(player, player);
        assertTrue(player.isGlowing());
        assertFalse(manager.isKO(player));
        assertEquals(4, player.getHealth());
        assertFalse(server.getScheduler().isQueued(data.getBarTaskId()));
        assertFalse(data.getLabel().isValid());
        assertEquals(1, plugin.getStatsManager().getReviveCount());
    }

    @Test void rejectedKOLeavesHealthUntouched() {
        var player = server.addPlayer();
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void reject(PlayerKOEvent event) {
                event.setCancelled(true);
            }
        }, plugin);
        plugin.getKoManager().setKO(player);
        assertFalse(plugin.getKoManager().isKO(player));
        assertEquals(20, player.getHealth());
    }

    @Test void removingItemsDuringChannelPreventsSelfRevival() {
        var player = server.addPlayer();
        var manager = plugin.getKoManager();
        plugin.getConfig().set("self_revive.duration_ticks", 3);
        manager.setKO(player);
        player.getInventory().addItem(new ItemStack(Material.GOLDEN_APPLE, 2));
        assertTrue(manager.startSelfRevive(player));
        player.getInventory().clear();
        server.getScheduler().performTicks(4);
        assertTrue(manager.isKO(player));
        assertFalse(manager.isChannelingSelfRevive(player));
        player.getInventory().addItem(new ItemStack(Material.GOLDEN_APPLE, 3));
        assertTrue(manager.startSelfRevive(player));
        server.getScheduler().performTicks(4);
        assertFalse(manager.isKO(player));
        assertEquals(2, player.getHealth());
        assertEquals(1, player.getInventory().getItem(0).getAmount());
    }

    @Test void paidSummonsAreRefusedWithoutVault() {
        var player = server.addPlayer();
        player.addAttachment(plugin, "reanimatemc.summon", true);
        player.addAttachment(plugin, "reanimatemc.summon.use.golem", true);
        plugin.getConfig().set("npc_summon.golem.summon_cost", 20);
        var manager = plugin.getNpcSummonManager();
        assertFalse(manager.summon(player, ReanimatorType.GOLEM, null));
        assertTrue(manager.getPlayerSummons(player).isEmpty());
    }

    @Test void teamSummonCreatesOnePerDistinctRecipient() {
        var caster = server.addPlayer();
        var a = server.addPlayer();
        var b = server.addPlayer();
        caster.addAttachment(plugin, "reanimatemc.summon", true);
        caster.addAttachment(plugin, "reanimatemc.summon.use.golem", true);
        var manager = plugin.getNpcSummonManager();
        var type = ReanimatorType.GOLEM;
        assertEquals(2, manager.summonTeam(caster, type, List.of(a, b, a)));
        assertTrue(manager.getPlayerSummons(caster).isEmpty());
        assertEquals(1, manager.getPlayerSummons(a).size());
        assertEquals(1, manager.getPlayerSummons(b).size());
        assertFalse(manager.summon(caster, type, null));
        assertEquals(1, manager.dismissAll(b));
        assertTrue(manager.getPlayerSummons(b).isEmpty());
    }

    @Test void scheduledReviveCannotLeakIntoNextSession() {
        var player = server.addPlayer();
        var manager = plugin.getKoManager();
        plugin.getConfig().set("self_revive.duration_ticks", 3);
        plugin.getConfig().set("self_revive.require_items", false);
        manager.setKO(player);
        assertTrue(manager.startSelfRevive(player));
        int task = manager.getKOData(player).getSelfReviveTaskId();
        manager.revive(player, player);
        assertFalse(server.getScheduler().isQueued(task));
        manager.setKO(player);
        server.getScheduler().performTicks(4);
        assertTrue(manager.isKO(player));
        assertEquals(1, plugin.getStatsManager().getReviveCount());
    }

    @Test void invalidItemConfigurationNeverGrantsFreeRevives() {
        var player = server.addPlayer();
        var manager = plugin.getKoManager();
        manager.setKO(player);
        plugin.getConfig().set("self_revive.required_items", List.of(Map.of("material", "NO_SUCH_ITEM")));
        assertFalse(manager.startSelfRevive(player));
        plugin.getConfig().set("self_revive.required_items", List.of());
        assertFalse(manager.startSelfRevive(player));
        assertFalse(manager.isChannelingSelfRevive(player));
    }

    @Test void bypassPermissionAndCancelledEventsPreserveLethalDamage() {
        var player = server.addPlayer();
        var hit = mock(EntityDamageEvent.class);
        when(hit.getEntity()).thenReturn(player);
        when(hit.getFinalDamage()).thenReturn(25.0);
        var listener = new PlayerDamageListener(plugin.getKoManager(), plugin.getNpcSummonManager());
        var bypass = player.addAttachment(plugin, "reanimatemc.bypass", true);
        listener.onPlayerDamage(hit);
        assertFalse(plugin.getKoManager().isKO(player));
        player.removeAttachment(bypass);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void reject(PlayerKOEvent event) {
                event.setCancelled(true);
            }
        }, plugin);
        listener.onPlayerDamage(hit);
        verify(hit, never()).setCancelled(true);
        assertFalse(plugin.getKoManager().isKO(player));
        assertEquals(20, player.getHealth());
    }

    @Test void cancelledSummonLeavesNoNpcOrCooldown() {
        var player = server.addPlayer();
        player.addAttachment(plugin, "reanimatemc.summon", true);
        player.addAttachment(plugin, "reanimatemc.summon.use.golem", true);
        var listener = new Listener() {
            @EventHandler
            public void reject(NPCSummonedEvent event) {
                event.setCancelled(true);
            }
        };
        server.getPluginManager().registerEvents(listener, plugin);
        var manager = plugin.getNpcSummonManager();
        var type = ReanimatorType.GOLEM;
        assertFalse(manager.summon(player, type, null));
        assertTrue(manager.getPlayerSummons(player).isEmpty());
        HandlerList.unregisterAll(listener);
        assertTrue(manager.summon(player, type, null));
        assertEquals(80, ((IronGolem) manager.getPlayerSummons(player).get(0).getEntity()).getHealth());
    }

    @Test void reloadedSettingsAndMenuStayInSync() {
        var player = server.addPlayer();
        player.setOp(true);
        assertTrue(server.dispatchCommand(player, "rmc reload"));
        assertTrue(server.dispatchCommand(player, "rmc config"));
        var menu = player.getOpenInventory().getTopInventory();
        assertNotNull(menu.getHolder());
        assertEquals(Material.REPEATER, menu.getItem(4).getType());
        assertEquals(Material.RED_TERRACOTTA, menu.getItem(22).getType());
        assertEquals(Material.WRITABLE_BOOK, menu.getItem(47).getType());
        assertEquals(Material.LIME_TERRACOTTA, menu.getItem(40).getType());
    }

    @Test void countdownExpiresAndClearsTheSession() {
        var player = server.addPlayer();
        var manager = plugin.getKoManager();
        manager.setKO(player, 1);
        var data = manager.getKOData(player);
        server.getScheduler().performTicks(20);
        assertFalse(manager.isKO(player));
        assertEquals(0, player.getHealth());
        assertFalse(server.getScheduler().isQueued(data.getBarTaskId()));
    }

    @Test void disabledMovementDoesNotTieSelfReviveCancellationToSurrender() {
        var player = server.addPlayer();
        plugin.getConfig().set("knockout.surrender_require_still", false);
        plugin.getConfig().set("self_revive.require_items", false);
        var manager = plugin.getKoManager();
        manager.setKO(player);
        assertTrue(manager.startSelfRevive(player));
        var from = player.getLocation();
        var move = new PlayerMoveEvent(player, from, from.clone().add(1, 0, 0));
        server.getPluginManager().callEvent(move);
        assertEquals(from.getX(), move.getTo().getX());
        assertFalse(manager.isChannelingSelfRevive(player));
    }

    @Test void unauthorisedPlayersCannotLootOrRevive() {
        var target = server.addPlayer();
        var rescuer = server.addPlayer();
        plugin.getKoManager().setKO(target);
        rescuer.addAttachment(plugin, "reanimatemc.revive", false);
        assertFalse(LootManager.canLoot(rescuer, target));
        rescuer.setSneaking(true);
        var click = new PlayerInteractEntityEvent(rescuer, target, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(click);
        assertTrue(plugin.getKoManager().isKO(target));
        assertEquals(ReanimateMC.lang.get("no_permission"), ChatColor.stripColor(rescuer.nextMessage()));
    }

    @Test void oneHitCannotFinishAnExecution() {
        var player = server.addPlayer();
        var attacker = spy(server.addPlayer());
        doReturn(true).when(attacker).hasLineOfSight(player);
        var manager = plugin.getKoManager();
        manager.setKO(player);
        var event = mock(EntityDamageByEntityEvent.class);
        when(event.getDamager()).thenReturn(attacker);
        when(event.getEntity()).thenReturn(player);
        when(event.getFinalDamage()).thenReturn(1.0);
        new ExecutionListener(manager).onEntityDamageByEntity(event);
        verify(event).setCancelled(true);
        server.getScheduler().performTicks(42);
        assertTrue(manager.isKO(player));
    }

    @Test void repeatedLegalHitsFinishOnceAndOnlyForTheOriginalSession() {
        var victim = server.addPlayer();
        var attacker = spy(server.addPlayer());
        doReturn(true).when(attacker).hasLineOfSight(victim);
        var manager = plugin.getKoManager();
        manager.setKO(victim);
        var hit = mock(EntityDamageByEntityEvent.class);
        when(hit.getDamager()).thenReturn(attacker);
        when(hit.getEntity()).thenReturn(victim);
        when(hit.getFinalDamage()).thenReturn(1.0);
        var listener = new ExecutionListener(manager);
        for (int i = 0; i < 4; i++) {
            listener.onEntityDamageByEntity(hit);
            server.getScheduler().performTicks(10);
        }
        assertFalse(manager.isKO(victim));
        assertEquals(0, victim.getHealth());
    }

    @Test void teamPaymentsOnlyCoverSuccessfulUniqueSummons() {
        var caster = server.addPlayer();
        var a = server.addPlayer();
        var b = server.addPlayer();
        caster.addAttachment(plugin, "reanimatemc.summon", true);
        caster.addAttachment(plugin, "reanimatemc.summon.use.golem", true);
        var wallet = mock(VaultHook.class);
        when(wallet.isEnabled()).thenReturn(true);
        when(wallet.getBalance(caster)).thenReturn(100.0);
        when(wallet.withdraw(caster, 10.0)).thenReturn(true);
        var manager = new NPCSummonManager(plugin, plugin.getKoManager(), wallet);
        plugin.getConfig().set("npc_summon.golem.summon_cost", 10.0);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void reject(NPCSummonedEvent event) {
                if (b.getUniqueId().equals(event.getNpc().getOwnerId())) event.setCancelled(true);
            }
        }, plugin);
        var type = ReanimatorType.GOLEM;
        assertEquals(1, manager.summonTeam(caster, type, List.of(a, b, a)));
        verify(wallet).withdraw(caster, 10.0);
        assertEquals(1, manager.getPlayerSummons(a).size());
        assertTrue(manager.getPlayerSummons(b).isEmpty());
        manager.cleanup();
    }

    @Test void logoutAndReturnDoNotAddAnotherKnockout() {
        var player = server.addPlayer();
        var manager = plugin.getKoManager();
        manager.setKO(player);
        long end = manager.getKOData(player).getEndTimestamp();
        manager.handleLogout(player);
        assertFalse(manager.isKO(player));
        manager.resumeKO(player);
        assertEquals(end, manager.getKOData(player).getEndTimestamp());
        assertEquals(1, plugin.getStatsManager().getKnockoutCount());
    }

    @Test void switchingItemsAbortsCommandRevive() {
        var owner = server.addPlayer();
        var victim = server.addPlayer();
        owner.setOp(true);
        // MockBukkit lacks pathfinding and particle rendering. Exercise the real channel and inventory logic.
        var world = new WorldMock() {
            @Override public void spawnParticle(Particle particle, double x, double y, double z, int count,
                                                 double dx, double dy, double dz, double extra) {}
            @Override public void spawnParticle(Particle particle, Location loc, int count,
                                                 double dx, double dy, double dz) {}

            @Override public Entity spawnEntity(Location loc, EntityType type) {
                var spawned = super.spawnEntity(loc, type);
                if (!(spawned instanceof IronGolem golem)) return spawned;
                var spy = spy(golem);
                doReturn(mock(Pathfinder.class))
                        .when(spy).getPathfinder();
                return spy;
            }
        };
        world.setName("healer-test");
        server.addWorld(world);
        owner.teleport(world.getSpawnLocation());
        victim.teleport(world.getSpawnLocation());
        var npcs = plugin.getNpcSummonManager();
        var kind = ReanimatorType.HEALER;
        assertTrue(npcs.summon(owner, kind, null));
        plugin.getConfig().set("npc_summon.healer.revive_duration_ticks", 3);
        plugin.getKoManager().setKO(victim);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_APPLE, 2));
        assertTrue(npcs.startCommandRevive(owner, victim));
        owner.getInventory().setItemInMainHand(new ItemStack(Material.STICK));
        server.getScheduler().performTicks(4);
        assertTrue(plugin.getKoManager().isKO(victim));
        assertEquals(Material.STICK, owner.getInventory().getItemInMainHand().getType());
        owner.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_APPLE, 2));
        assertTrue(npcs.startCommandRevive(owner, victim));
        assertFalse(npcs.startCommandRevive(owner, victim));
        server.getScheduler().performTicks(4);
        assertFalse(plugin.getKoManager().isKO(victim));
        assertEquals(8, victim.getHealth());
        assertEquals(1, owner.getInventory().getItemInMainHand().getAmount());
    }

    @Test void restoredGolemRetainsOwnerAndHealth() {
        var owner = server.addPlayer();
        owner.setOp(true);
        var npcs = plugin.getNpcSummonManager();
        var kind = ReanimatorType.GOLEM;
        assertTrue(npcs.summon(owner, kind, null));
        var original = npcs.getPlayerSummons(owner).get(0);
        ((IronGolem) original.getEntity()).setHealth(25);
        npcs.cleanup();
        var restored = new NPCSummonManager(plugin, plugin.getKoManager(), plugin.getVault());
        restored.restore(owner);
        restored.restore(owner);
        assertEquals(1, restored.getPlayerSummons(owner).size());
        var npc = restored.getPlayerSummons(owner).get(0);
        assertEquals(original.getExpiresAt(), npc.getExpiresAt());
        assertEquals(25, ((IronGolem) npc.getEntity()).getHealth());
        restored.cleanup();
    }

    @Test void failedWithdrawalDoesNotLeaveAFreeNpc() {
        var player = server.addPlayer();
        player.addAttachment(plugin, "reanimatemc.summon", true);
        player.addAttachment(plugin, "reanimatemc.summon.use.golem", true);
        var wallet = mock(VaultHook.class);
        when(wallet.isEnabled()).thenReturn(true);
        when(wallet.getBalance(player)).thenReturn(100.0);
        when(wallet.format(10.0)).thenReturn("10");
        when(wallet.withdraw(player, 10.0)).thenReturn(false);
        var manager = new NPCSummonManager(plugin, plugin.getKoManager(), wallet);
        plugin.getConfig().set("npc_summon.golem.summon_cost", 10.0);
        var kind = ReanimatorType.GOLEM;
        assertFalse(manager.summon(player, kind, null));
        verify(wallet).withdraw(player, 10.0);
        assertTrue(manager.getPlayerSummons(player).isEmpty());
        manager.cleanup();
    }

    @Test void commandAllowlistRecognizesSubcommandsAndStandaloneAliases() {
        var player = server.addPlayer();
        plugin.getConfig().set("knockout.enable_commands_allowed", true);
        plugin.getKoManager().setKO(player);
        for (String command : List.of("/rmc distress", "/sr", "/rmc cancelsr", "/msg Alex help")) {
            var event = new PlayerCommandPreprocessEvent(player, command);
            server.getPluginManager().callEvent(event);
            assertFalse(event.isCancelled(), command);
        }
        var blocked = new PlayerCommandPreprocessEvent(player, "/rmc reload");
        server.getPluginManager().callEvent(blocked);
        assertTrue(blocked.isCancelled());
    }

    @Test void lootRequiresPermissionProximityAndAValidSession() {
        var target = server.addPlayer();
        var viewer = spy(server.addPlayer());
        doReturn(true).when(viewer).hasLineOfSight(target);
        plugin.getKoManager().setKO(target);
        assertFalse(LootManager.canLoot(viewer, target));
        viewer.addAttachment(plugin, "reanimatemc.loot", true);
        assertTrue(LootManager.canLoot(viewer, target));
        plugin.getConfig().set("looting.enabled", false);
        assertFalse(LootManager.canLoot(viewer, target));
        plugin.getConfig().set("looting.enabled", true);
        target.teleport(target.getLocation().add(6, 0, 0));
        assertFalse(LootManager.canLoot(viewer, target));
        target.teleport(viewer.getLocation());
        plugin.getKoManager().revive(target, viewer);
        assertFalse(LootManager.canLoot(viewer, target));
    }

    @Test void oneSignalPerSessionEvenWithMultipleProtectors() {
        var player = server.addPlayer();
        var manager = plugin.getKoManager();
        manager.setKO(player);
        manager.sendDistressForced(player);
        var marker = manager.getKOData(player).getHelpMarker();
        assertNotNull(marker);
        manager.sendDistressForced(player);
        assertSame(marker, manager.getKOData(player).getHelpMarker());
        manager.revive(player, player);
        assertFalse(marker.isValid());
    }

    @Test void manualRescueConsumesExactlyOneItemAndEnforcesCooldown() {
        var victim = server.addPlayer();
        var rescuer = spy(server.addPlayer());
        doReturn(true).when(rescuer).hasLineOfSight(victim);
        var world = new WorldMock() {
            @Override
            public org.bukkit.util.RayTraceResult rayTraceEntities(Location start, org.bukkit.util.Vector direction,
                    double range, java.util.function.Predicate<? super Entity> filter) {
                if (!filter.test(victim) || start.distance(victim.getLocation()) > range) return null;
                return new org.bukkit.util.RayTraceResult(victim.getLocation().toVector(), victim);
            }
        };
        world.setName("rescue-test");
        server.addWorld(world);
        rescuer.teleport(world.getSpawnLocation());
        victim.teleport(world.getSpawnLocation());
        rescuer.setSneaking(true);
        rescuer.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_APPLE, 3));
        plugin.getConfig().set("reanimation.duration_ticks", 3);
        var manager = plugin.getKoManager();
        manager.setKO(victim);
        server.getPluginManager().callEvent(new PlayerInteractEntityEvent(rescuer, victim, EquipmentSlot.HAND));
        server.getScheduler().performTicks(4);
        assertFalse(manager.isKO(victim));
        assertEquals(2, rescuer.getInventory().getItemInMainHand().getAmount());
        manager.setKO(victim);
        server.getPluginManager().callEvent(new PlayerInteractEntityEvent(rescuer, victim, EquipmentSlot.HAND));
        server.getScheduler().performTicks(4);
        assertTrue(manager.isKO(victim));
        assertEquals(2, rescuer.getInventory().getItemInMainHand().getAmount());
    }

    @Test void realMenuClicksRespectInventoryBoundaryAndPermissionChanges() {
        var player = server.addPlayer();
        var permission = player.addAttachment(plugin, "reanimatemc.config", true);
        assertTrue(server.dispatchCommand(player, "rmc config"));
        var menu = player.getOpenInventory();
        var top = menu.getTopInventory();
        assertEquals(54, top.getSize());
        var bottomClick = new org.bukkit.event.inventory.InventoryClickEvent(menu,
                org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, 54 + 1,
                org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(bottomClick);
        server.getScheduler().performTicks(2);
        assertTrue(bottomClick.isCancelled());
        assertTrue(plugin.getConfig().getBoolean("knockout.enabled"));
        var toggle = new org.bukkit.event.inventory.InventoryClickEvent(menu,
                org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, 10,
                org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(toggle);
        server.getScheduler().performTicks(2);
        assertFalse(plugin.getConfig().getBoolean("knockout.enabled"));
        player.removeAttachment(permission);
        server.getPluginManager().callEvent(toggle);
        server.getScheduler().performTicks(2);
        assertFalse(plugin.getConfig().getBoolean("knockout.enabled"));
    }

    @Test void statisticsSurviveFlushAndDoNotOverwriteInvalidCounters() throws Exception {
        var file = plugin.getDataFolder().toPath().resolve("stats.yml");
        var stats = plugin.getStatsManager();
        stats.addKnockout();
        stats.addRevive();
        stats.flush();
        var copy = new fr.jachou.reanimatemc.managers.StatsManager(plugin);
        assertEquals(1, copy.getKnockoutCount());
        assertEquals(1, copy.getReviveCount());

        String invalid = "knockouts: wrong";
        java.nio.file.Files.writeString(file, invalid);
        var reloaded = new fr.jachou.reanimatemc.managers.StatsManager(plugin);
        reloaded.addRevive();
        reloaded.flush();
        assertEquals(invalid, java.nio.file.Files.readString(file));
    }

    @Test void knockoutClearsExistingMobTargetsOnlyForTheVictim() {
        var victim = server.addPlayer();
        var other = server.addPlayer();
        var world = victim.getWorld();
        Mob first = (Mob) world.spawnEntity(victim.getLocation(), EntityType.ZOMBIE);
        Mob second = (Mob) world.spawnEntity(victim.getLocation(), EntityType.ZOMBIE);
        first.setTarget(victim);
        second.setTarget(other);
        plugin.getKoManager().setKO(victim);
        assertNull(first.getTarget());
        assertEquals(other, second.getTarget());
    }

    @Test void totemRespectsItemCancellationAndUsesTheCurrentHand() {
        var player = server.addPlayer();
        plugin.getKoManager().setKO(player);
        var inv = player.getInventory();
        var totem = new ItemStack(Material.TOTEM_OF_UNDYING);
        var click = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR, totem, null,
                BlockFace.SELF, EquipmentSlot.OFF_HAND);
        inv.setItemInOffHand(new ItemStack(Material.STICK));
        server.getPluginManager().callEvent(click);
        assertTrue(plugin.getKoManager().isKO(player));
        assertEquals(Material.STICK, inv.getItemInOffHand().getType());
        inv.setItemInOffHand(totem);
        click.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        server.getPluginManager().callEvent(click);
        assertTrue(plugin.getKoManager().isKO(player));
        click.setUseItemInHand(org.bukkit.event.Event.Result.DEFAULT);
        server.getPluginManager().callEvent(click);
        assertFalse(plugin.getKoManager().isKO(player));
        assertTrue(inv.getItemInOffHand().getType().isAir());
    }

    @Test void conversionCanRequireSeparateItemsAndConsumesOnlyTheConversionItem() {
        var player = server.addPlayer();
        player.addAttachment(plugin, "reanimatemc.summon", true);
        player.addAttachment(plugin, "reanimatemc.summon.use.golem", true);
        plugin.getConfig().set("npc_summon.require_item", true);
        var golem = player.getWorld().spawnEntity(player.getLocation(), EntityType.IRON_GOLEM);
        var inv = player.getInventory();
        inv.setItemInMainHand(new ItemStack(Material.GOLD_INGOT, 2));
        server.getPluginManager().callEvent(new PlayerInteractEntityEvent(player, golem, EquipmentSlot.HAND));
        player.setSneaking(true);
        server.getPluginManager().callEvent(new PlayerInteractEntityEvent(player, golem, EquipmentSlot.HAND));
        assertTrue(golem.isValid());
        assertEquals(2, inv.getItemInMainHand().getAmount());
        inv.setItemInOffHand(new ItemStack(Material.NETHER_STAR));
        server.getPluginManager().callEvent(new PlayerInteractEntityEvent(player, golem, EquipmentSlot.HAND));
        assertFalse(golem.isValid());
        assertEquals(1, inv.getItemInMainHand().getAmount());
        assertEquals(Material.NETHER_STAR, inv.getItemInOffHand().getType());
        assertEquals(1, plugin.getNpcSummonManager().getPlayerGolems(player));
    }
}
