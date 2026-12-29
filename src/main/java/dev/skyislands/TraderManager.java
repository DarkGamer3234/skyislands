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
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Every so often a small island with a campfire, a wandering trader and two trader llamas appears
 * near a random player. When the stay is over the trader, the llamas AND the island all disappear.
 * Active camps are saved, so they are still cleaned up after a restart.
 */
public final class TraderManager {

    private static final int GOLD = 0xFFC83D;

    private static final class Site {
        final String world;
        final int x;
        final int y;
        final int z;
        final long expiresAt;
        boolean warned;
        final List<UUID> entities = new ArrayList<>();

        Site(String world, int x, int y, int z, long expiresAt) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.expiresAt = expiresAt;
        }
    }

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final Random random = new Random();
    private final File file;
    private final List<Site> sites = new ArrayList<>();

    public TraderManager(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.file = new File(plugin.getDataFolder(), "traders.yml");
    }

    public void start() {
        load();
        if (plugin.getConfig().getBoolean("trader-island.enabled", true)) {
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
        // Beams, the 1-minute warning and the clean-up of expired camps (also after a restart).
        new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        }.runTaskTimer(plugin, 40L, 10L);
    }

    public void shutdown() {
        save();
    }

    // ------------------------------------------------------------------ lifecycle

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

        Site camp = new Site(w.getName(), cx, y, cz, System.currentTimeMillis() + stayMinutes * 60_000L);
        Entity trader = w.spawnEntity(new Location(w, cx + 1.5, y + 1, cz + 0.5), EntityType.WANDERING_TRADER);
        if (trader instanceof WanderingTrader wt) {
            wt.setDespawnDelay((stayMinutes + 10) * 1200); // we remove it ourselves; this is just a backup
        }
        camp.entities.add(trader.getUniqueId());
        for (int i = 0; i < 2; i++) {
            Entity llama = w.spawnEntity(new Location(w, cx - 1.5, y + 1, cz + (i == 0 ? 1.5 : -1.5)),
                    EntityType.TRADER_LLAMA);
            camp.entities.add(llama.getUniqueId());
        }
        sites.add(camp);
        save();

        Bukkit.broadcast(Component.text("A wandering trader has set up camp near " + near.getName() + "! Coordinates: "
                + cx + ", " + y + ", " + cz + ". They leave in " + stayMinutes + " minutes.", NamedTextColor.GOLD));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_WANDERING_TRADER_REAPPEARED, 1.0f, 1.0f);
        }
        return true;
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Site s : new ArrayList<>(sites)) {
            World w = Bukkit.getWorld(s.world);
            if (w == null) {
                continue;
            }
            if (now >= s.expiresAt) {
                despawn(s, w);
                continue;
            }
            if (!s.warned && s.expiresAt - now <= 60_000L) {
                s.warned = true;
                Bukkit.broadcast(Component.text("The wandering trader at " + s.x + ", " + s.y + ", " + s.z
                        + " is leaving in 1 minute, and their island goes with them!", NamedTextColor.GOLD));
            }
            if (!w.getPlayers().isEmpty()) {
                AirdropManager.beam(w, s.x, s.y, s.z, GOLD, true);
            }
        }
    }

    /** Removes the trader, the llamas and the island. */
    private void despawn(Site s, World w) {
        sites.remove(s);
        save();
        w.getChunkAt(s.x >> 4, s.z >> 4); // make sure the area is loaded so the entities can be found

        for (UUID id : s.entities) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.remove();
            }
        }
        Location centre = new Location(w, s.x + 0.5, s.y, s.z + 0.5);
        for (Entity e : w.getNearbyEntities(centre, 14, 24, 14)) {
            if (e instanceof WanderingTrader || e.getType() == EntityType.TRADER_LLAMA) {
                e.remove();
            }
        }
        clearIsland(w, s.x, s.y, s.z);
        Bukkit.broadcast(Component.text("The wandering trader has packed up and left, and their island has drifted away.",
                NamedTextColor.GRAY));
    }

    /** Wipes the box around the camp over a few ticks (island, tree, flowers, campfire). */
    private void clearIsland(World w, int cx, int cy, int cz) {
        final int r = 10;
        final int top = Math.min(w.getMaxHeight() - 1, cy + 14);
        final int bottom = Math.max(w.getMinHeight(), cy - 12);
        new BukkitRunnable() {
            int y = top;

            @Override
            public void run() {
                for (int i = 0; i < 4 && y >= bottom; i++, y--) {
                    for (int x = cx - r; x <= cx + r; x++) {
                        for (int z = cz - r; z <= cz + r; z++) {
                            Block b = w.getBlockAt(x, y, z);
                            if (!b.getType().isAir()) {
                                b.setType(Material.AIR, false);
                            }
                        }
                    }
                }
                if (y < bottom) {
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // ------------------------------------------------------------------ persistence

    private void load() {
        sites.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = y.getConfigurationSection("sites");
        if (sec == null) {
            return;
        }
        for (String key : sec.getKeys(false)) {
            ConfigurationSection c = sec.getConfigurationSection(key);
            if (c == null) {
                continue;
            }
            Site s = new Site(c.getString("world", "world"), c.getInt("x"), c.getInt("y"), c.getInt("z"),
                    c.getLong("expires"));
            for (String id : c.getStringList("entities")) {
                try {
                    s.entities.add(UUID.fromString(id));
                } catch (IllegalArgumentException ignored) {
                    // skip
                }
            }
            sites.add(s);
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        int i = 0;
        for (Site s : sites) {
            String p = "sites." + i++;
            y.set(p + ".world", s.world);
            y.set(p + ".x", s.x);
            y.set(p + ".y", s.y);
            y.set(p + ".z", s.z);
            y.set(p + ".expires", s.expiresAt);
            List<String> ids = new ArrayList<>();
            for (UUID id : s.entities) {
                ids.add(id.toString());
            }
            y.set(p + ".entities", ids);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save traders.yml: " + e.getMessage());
        }
    }
}
