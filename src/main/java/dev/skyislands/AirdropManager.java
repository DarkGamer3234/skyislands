package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Every so often a small island with a chest of good loot appears near a random player, with a
 * light beam above it and a chat announcement with its coordinates - first come, first served.
 */
public final class AirdropManager {

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final Random random = new Random();

    public AirdropManager(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("airdrops.enabled", true)) {
            return;
        }
        long ticks = Math.max(1L, plugin.getConfig().getLong("airdrops.interval-minutes", 20L)) * 1200L;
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
                    drop(candidates.get(random.nextInt(candidates.size())));
                }
            }
        }.runTaskTimer(plugin, ticks, ticks);
    }

    /** Drops an airdrop near the given player. @return false if no free spot was found. */
    public boolean drop(Player near) {
        World w = manager.world();
        Location base = near.getLocation();
        int x = 0;
        int y = 0;
        int z = 0;
        boolean found = false;
        for (int attempt = 0; attempt < 8 && !found; attempt++) {
            double ang = random.nextDouble() * Math.PI * 2;
            int dist = 40 + random.nextInt(50);
            x = (int) (base.getX() + Math.cos(ang) * dist);
            z = (int) (base.getZ() + Math.sin(ang) * dist);
            y = (int) base.getY() + random.nextInt(30) - 10;
            y = Math.max(w.getMinHeight() + 30, Math.min(w.getMaxHeight() - 50, y));
            found = manager.islandAt(new Location(w, x, y, z)) == null;
        }
        if (!found) {
            return false;
        }

        final int cx = x;
        final int cy = y;
        final int cz = z;
        IslandShaper.build(w, random, cx, cy, cz, 3, 3, (layer, depth, f, rnd) -> {
            if (layer == 0) {
                return rnd.nextInt(3) == 0 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE;
            }
            return Material.STONE;
        });
        IslandShaper.put(w, cx, cy, cz, Material.COBBLESTONE);
        Block chestBlock = w.getBlockAt(cx, cy + 1, cz);
        chestBlock.setType(Material.CHEST, false);
        if (chestBlock.getBlockData() instanceof Directional d) {
            d.setFacing(BlockFace.NORTH);
            chestBlock.setBlockData(d, false);
        }
        if (chestBlock.getState() instanceof Chest chest) {
            Loot.fill(chest.getBlockInventory(), random, Loot.AIRDROP, 6 + random.nextInt(4));
        }

        Location l = new Location(w, cx + 0.5, cy + 2, cz + 0.5);
        Firework fw = w.spawn(l, Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR)
                .withColor(Color.AQUA, Color.WHITE).withFade(Color.BLUE).trail(true).build());
        fw.setFireworkMeta(meta);
        fw.detonate();

        Bukkit.broadcast(Component.text("An airdrop has landed near " + near.getName() + "! Coordinates: "
                + cx + ", " + cy + ", " + cz, NamedTextColor.AQUA));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.0f, 1.2f);
        }

        // A light beam over the chest for 5 minutes, or until someone loots and breaks it.
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t > 6000 || w.getBlockAt(cx, cy + 1, cz).getType() != Material.CHEST) {
                    cancel();
                    return;
                }
                for (int i = 2; i < 40; i += 2) {
                    w.spawnParticle(Particle.END_ROD, cx + 0.5, cy + i, cz + 0.5, 1, 0.05, 0.3, 0.05, 0.0);
                }
                t += 10;
            }
        }.runTaskTimer(plugin, 10L, 10L);
        return true;
    }
}
