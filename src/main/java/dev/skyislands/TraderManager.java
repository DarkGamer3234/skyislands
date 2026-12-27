package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Every so often a small island with a campfire, a wandering trader and two trader llamas appears
 * near a random player for a while. The trader sells the usual vanilla goods (saplings, flowers...).
 */
public final class TraderManager {

    private static final int GOLD = 0xFFC83D;

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final Random random = new Random();

    public TraderManager(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("trader-island.enabled", true)) {
            return;
        }
        long ticks = Math.max(1L, plugin.getConfig().getLong("trader-island.interval-minutes", 45L)) * 1200L;
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!manager.isStarted()) {
                    return;
                }
                List<Player> candidates = new ArrayList<>();
                for (Player p : manager.world().getPlayers()) {
                    if (p.getGameMode() == GameMode.SURVIVAL) {
                        candidates.add(p);
                    }
                }
                if (!candidates.isEmpty()) {
                    spawn(candidates.get(random.nextInt(candidates.size())));
                }
            }
        }.runTaskTimer(plugin, ticks, ticks);
    }

    /** @return false if no free spot was found. */
    public boolean spawn(Player near) {
        Location site = AirdropManager.findSite(manager, random, near, 50, 100);
        if (site == null) {
            return false;
        }
        World w = site.getWorld();
        int cx = site.getBlockX();
        int y = site.getBlockY();
        int cz = site.getBlockZ();
        int stayMinutes = Math.max(1, plugin.getConfig().getInt("trader-island.stay-minutes", 15));

        IslandShaper.Shape s = IslandShaper.build(w, random, cx, y, cz, 4, 4,
                (layer, depth, f, rnd) -> layer == 0 ? Material.GRASS_BLOCK : (layer <= 2 ? Material.DIRT : Material.STONE));
        IslandShaper.put(w, cx, y, cz, Material.GRASS_BLOCK);
        IslandShaper.put(w, cx, y + 1, cz, Material.CAMPFIRE);

        IslandShaper.Spot tree = s.take(random, 0.55, 0.8);
        if (tree != null) {
            w.generateTree(new Location(w, tree.x(), tree.y() + 1, tree.z()), TreeType.TREE);
        }
        Material[] flowers = {Material.DANDELION, Material.POPPY, Material.CORNFLOWER, Material.OXEYE_DAISY};
        for (int i = 0; i < 6; i++) {
            IslandShaper.Spot f = s.take(random, 0.2, 0.9);
            if (f != null && w.getBlockAt(f.x(), f.y() + 1, f.z()).getType().isAir()) {
                IslandShaper.put(w, f.x(), f.y() + 1, f.z(), flowers[random.nextInt(flowers.length)]);
            }
        }

        List<UUID> spawned = new ArrayList<>();
        Entity trader = w.spawnEntity(new Location(w, cx + 1.5, y + 1, cz + 0.5), EntityType.WANDERING_TRADER);
        if (trader instanceof WanderingTrader wt) {
            wt.setDespawnDelay(stayMinutes * 1200);
        }
        spawned.add(trader.getUniqueId());
        for (int i = 0; i < 2; i++) {
            Entity llama = w.spawnEntity(new Location(w, cx - 1.5, y + 1, cz + (i == 0 ? 1.5 : -1.5)),
                    EntityType.TRADER_LLAMA);
            spawned.add(llama.getUniqueId());
        }

        Bukkit.broadcast(Component.text("A wandering trader has set up camp near " + near.getName() + "! Coordinates: "
                + cx + ", " + y + ", " + cz + ". They leave in " + stayMinutes + " minutes.", NamedTextColor.GOLD));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_WANDERING_TRADER_REAPPEARED, 1.0f, 1.0f);
        }

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t > stayMinutes * 1200) {
                    cancel();
                    return;
                }
                AirdropManager.beam(w, cx, y, cz, GOLD, true);
                t += 10;
            }
        }.runTaskTimer(plugin, 0L, 10L);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            boolean any = false;
            for (UUID id : spawned) {
                Entity e = Bukkit.getEntity(id);
                if (e != null) {
                    e.remove();
                    any = true;
                }
            }
            if (any) {
                Bukkit.broadcast(Component.text("The wandering trader has packed up and left.", NamedTextColor.GRAY));
            }
        }, stayMinutes * 1200L);
        return true;
    }
}
