package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

public final class IslandListener implements Listener {

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final GameManager game;

    public IslandListener(SkyIslandsPlugin plugin, IslandManager manager, GameManager game) {
        this.plugin = plugin;
        this.manager = manager;
        this.game = game;
    }

    // ------------------------------------------------------------------ join / respawn / void

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // One tick later so the player is fully in the world before we move them.
        Bukkit.getScheduler().runTask(plugin, () -> handleJoin(p));
    }

    public void handleJoin(Player p) {
        if (!p.isOnline()) {
            return;
        }
        if (p.hasPermission("skyislands.admin") && !plugin.problems().isEmpty()) {
            for (String problem : plugin.problems()) {
                p.sendMessage(Component.text("[SkyIslands] " + problem, NamedTextColor.RED));
            }
        }
        if (!manager.isStarted()) {
            // Pre-game: everyone spectates the lobby show until the host runs /skyadmin start.
            game.enterLobby(p);
            if (p.hasPermission("skyislands.admin") && !manager.isWorldConfirmed() && plugin.picker() != null) {
                plugin.picker().prompt(p);
            }
            return;
        }
        if (manager.removeLobbyPlayer(p.getUniqueId())) {
            // They logged out in the lobby and the game started while they were away.
            p.setGameMode(GameMode.SURVIVAL);
            p.resetPlayerTime();
        }
        Island is = manager.getIsland(p.getUniqueId());
        boolean created = false;
        if (is == null) {
            is = manager.createIsland(p.getUniqueId(), p.getName());
            created = true;
        } else if (is.owner.equals(p.getUniqueId()) && !p.getName().equals(is.ownerName)) {
            is.ownerName = p.getName();
            manager.save();
        }
        manager.applyColor(p, is);
        if (plugin.capsules() != null) {
            plugin.capsules().giveStarter(p);
        }

        if (created || !manager.isSkyWorld(p.getWorld())) {
            p.teleportAsync(manager.homeOf(is));
        }
        if (created) {
            String hex = ColorUtil.hex(is.color);
            plugin.msg(p, "<green>Welcome! Your own island is ready. Your colour is <color:" + hex + ">" + hex
                    + "</color>. Type <white>/island help</white> to see what you can do.");
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (e.isBedSpawn() || e.isAnchorSpawn()) {
            return;
        }
        IslandManager.Spawn spawn = manager.spawnFor(p);
        if (spawn == null) {
            return;
        }
        e.setRespawnLocation(spawn.location());
        notifyRelocation(p, spawn);
    }

    /** Tells a player their island was destroyed and where they ended up. */
    private void notifyRelocation(Player p, IslandManager.Spawn spawn) {
        if (spawn.host() != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.msg(p,
                    "<yellow>Your island was destroyed! You landed on <player>'s island instead. You can build here "
                            + "as their guest, so be nice!",
                    net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("player",
                            spawn.host().ownerName)), 5L);
        } else if (spawn.rebuilt()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.msg(p,
                    "<yellow>Your island was destroyed and there's nobody else around, so a fresh one was built."), 5L);
        }
    }

    @EventHandler
    public void onVoid(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) {
            return;
        }
        if (e.getCause() != EntityDamageEvent.DamageCause.VOID || !manager.isSkyWorld(p.getWorld())) {
            return;
        }
        if (!plugin.getConfig().getBoolean("void-teleport", true)) {
            return;
        }
        e.setCancelled(true);
        Island is = manager.getIsland(p.getUniqueId());
        if (is == null || is.resetting) {
            return; // keep falling while the island is being rebuilt
        }
        IslandManager.Spawn spawn = manager.spawnFor(p);
        if (spawn == null) {
            return;
        }
        p.setFallDistance(0f);
        p.teleportAsync(spawn.location());
        p.sendActionBar(Component.text("Back home you go!", NamedTextColor.GRAY));
        notifyRelocation(p, spawn);
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (manager.nether() != null && p.getWorld().equals(manager.nether())
                && manager.isStarted() && manager.markNetherSeen(p.getUniqueId())) {
            game.netherIntro(p);
        }
    }

    // ------------------------------------------------------------------ nether portals

    @EventHandler
    public void onPortal(PlayerPortalEvent e) {
        World nether = manager.nether();
        if (nether == null || e.getCause() != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
            return;
        }
        Location from = e.getFrom();
        World fromWorld = from.getWorld();
        World target;
        double scale;
        if (fromWorld.equals(manager.world())) {
            target = nether;
            scale = 1.0 / 8.0;
        } else if (fromWorld.equals(nether)) {
            target = manager.world();
            scale = 8.0;
        } else {
            return;
        }
        double y = from.getY();
        if (target.equals(nether)) {
            y = Math.max(20, Math.min(100, y));
        }
        e.setTo(new Location(target, from.getX() * scale, y, from.getZ() * scale, from.getYaw(), from.getPitch()));
        e.setCanCreatePortal(true);
        e.setSearchRadius(128);
        e.setCreationRadius(16);
    }

    /** A tamed pet that falls into the void is teleported back to its owner instead of dying. */
    @EventHandler
    public void onPetVoid(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.VOID || e.getEntity() instanceof Player) {
            return;
        }
        if (!(e.getEntity() instanceof Tameable pet) || !pet.isTamed()
                || !plugin.getConfig().getBoolean("pets.void-rescue", true)
                || !manager.isSkyWorld(pet.getWorld())) {
            return;
        }
        java.util.UUID ownerId = pet.getOwnerUniqueId();
        if (ownerId == null) {
            return;
        }
        Player owner = Bukkit.getPlayer(ownerId);
        Location target = null;
        if (owner != null && owner.getWorld().equals(pet.getWorld())) {
            target = owner.getLocation();
        } else {
            Island home = manager.getIsland(ownerId);
            if (home != null) {
                target = manager.homeOf(home);
            }
        }
        if (target == null) {
            return; // nowhere safe to send it
        }
        e.setCancelled(true);
        pet.setFallDistance(0f);
        pet.setVelocity(new Vector(0, 0, 0));
        pet.teleportAsync(target);
        if (owner != null) {
            owner.sendActionBar(Component.text("Your pet fell off the island - it's back with you!",
                    NamedTextColor.GRAY));
        }
    }

    // ------------------------------------------------------------------ protection

    private void deny(Player p) {
        p.sendActionBar(Component.text("This isn't your island.", NamedTextColor.RED));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (plugin.capsules() != null && plugin.capsules().canSteal(e.getBlock())) {
            return; // Time Capsules can be stolen, island protection doesn't apply to them
        }
        if (!manager.canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!manager.canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (!manager.canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (!manager.canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) {
            return;
        }
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_BLOCK && a != Action.PHYSICAL) {
            return;
        }
        Location loc = e.getClickedBlock().getLocation();
        Player p = e.getPlayer();
        if (manager.canBuild(p, loc)) {
            return;
        }
        if (a == Action.PHYSICAL) {
            Material t = e.getClickedBlock().getType();
            if (t == Material.FARMLAND || t == Material.TURTLE_EGG) {
                e.setCancelled(true);
            }
            return;
        }
        e.setUseInteractedBlock(Event.Result.DENY);
        ItemStack held = e.getItem();
        if (held != null && usesOnBlocks(held.getType())) {
            e.setUseItemInHand(Event.Result.DENY);
        }
        deny(p);
    }

    private static boolean usesOnBlocks(Material m) {
        String n = m.name();
        return m == Material.BONE_MEAL || m == Material.FLINT_AND_STEEL || m == Material.FIRE_CHARGE
                || m == Material.ARMOR_STAND || m == Material.ITEM_FRAME || m == Material.GLOW_ITEM_FRAME
                || m == Material.PAINTING || m == Material.END_CRYSTAL || m == Material.SHEARS
                || m == Material.MINECART
                || n.endsWith("_SPAWN_EGG") || n.endsWith("_HOE") || n.endsWith("_AXE")
                || n.endsWith("_SHOVEL") || n.endsWith("_BOAT") || n.endsWith("_RAFT")
                || n.endsWith("_MINECART") || n.endsWith("BUCKET");
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (!manager.canBuild(e.getPlayer(), e.getRightClicked().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (!manager.canBuild(e.getPlayer(), e.getRightClicked().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        if (e.getRemover() instanceof Player p && !manager.canBuild(p, e.getEntity().getLocation())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamageEntity(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player) {
            return;
        }
        Player attacker = null;
        if (e.getDamager() instanceof Player p) {
            attacker = p;
        } else if (e.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
        }
        if (attacker == null) {
            return;
        }
        Entity victim = e.getEntity();
        if (!manager.canBuild(attacker, victim.getLocation())) {
            e.setCancelled(true);
            deny(attacker);
        }
    }
}
