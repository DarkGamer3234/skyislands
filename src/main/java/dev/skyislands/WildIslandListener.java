package dev.skyislands;

import dev.skyislands.IslandShaper.Palette;
import dev.skyislands.IslandShaper.Shape;
import dev.skyislands.IslandShaper.Spot;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.data.Directional;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Scatters natural-looking floating islands through newly generated chunks of the skyblock
 * overworld and nether: meadows, oases, ore rocks, snowy firs, mushroom isles, ponds, tiny
 * villages with a villager, monster-spawner dungeons, treasure rocks, and in the nether
 * netherrack, soul sand, blackstone and blaze-spawner fortress islands.
 */
public final class WildIslandListener implements Listener {

    private enum Type {
        MEADOW, DESERT, ORE, SNOW, MUSHROOM, POND, VILLAGE, DUNGEON, TREASURE,
        JUNGLE, CHERRY, SWAMP, BADLANDS, LUSH, RUINS,
        NETHERRACK, SOUL, BLACKSTONE, FORTRESS
    }

    // Duplicates make a type more common.
    private static final Type[] OVERWORLD = {Type.MEADOW, Type.MEADOW, Type.DESERT, Type.ORE, Type.SNOW,
            Type.MUSHROOM, Type.POND, Type.VILLAGE, Type.DUNGEON, Type.TREASURE,
            Type.JUNGLE, Type.CHERRY, Type.SWAMP, Type.BADLANDS, Type.LUSH, Type.RUINS};
    private static final Material[] BADLANDS_BANDS = {Material.ORANGE_TERRACOTTA, Material.TERRACOTTA,
            Material.YELLOW_TERRACOTTA, Material.WHITE_TERRACOTTA, Material.BROWN_TERRACOTTA,
            Material.RED_TERRACOTTA};
    private static final Type[] NETHER = {Type.NETHERRACK, Type.NETHERRACK, Type.SOUL, Type.BLACKSTONE,
            Type.FORTRESS, Type.TREASURE};

    private static final BlockFace[] FACES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final Material[] FLOWERS = {Material.DANDELION, Material.POPPY, Material.AZURE_BLUET,
            Material.OXEYE_DAISY, Material.CORNFLOWER};
    private static final Material[] JOB_SITES = {Material.COMPOSTER, Material.LECTERN, Material.SMOKER,
            Material.BLAST_FURNACE, Material.GRINDSTONE, Material.CARTOGRAPHY_TABLE, Material.FLETCHING_TABLE,
            Material.BREWING_STAND, Material.BARREL, Material.LOOM, Material.STONECUTTER, Material.SMITHING_TABLE};

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final Map<UUID, Set<Long>> reserved = new HashMap<>();

    public WildIslandListener(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    // ------------------------------------------------------------------ chunk hook

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        World w = e.getWorld();
        boolean nether = manager.nether() != null && w.equals(manager.nether());
        if (!e.isNewChunk() || !(nether || w.equals(manager.world()))) {
            return;
        }
        FileConfiguration c = plugin.getConfig();
        if (!c.getBoolean("wild-islands.enabled", true)) {
            return;
        }
        int chunkX = e.getChunk().getX();
        int chunkZ = e.getChunk().getZ();
        if (isReserved(w, chunkX, chunkZ)) {
            return;
        }
        Random rnd = new Random(w.getSeed() ^ (chunkX * 341873128712L) ^ (chunkZ * 132897987541L));
        if (rnd.nextDouble() >= c.getDouble("wild-islands.chance", 0.04)) {
            return;
        }
        if (!nether && manager.nearIslandSlot(chunkX << 4, chunkZ << 4)) {
            return;
        }
        // Keep islands apart, and stop chunks loaded by this island's own blocks from spawning more.
        reserve(w, chunkX, chunkZ, 2);
        Bukkit.getScheduler().runTask(plugin, () -> generate(w, nether, chunkX, chunkZ, rnd));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private boolean isReserved(World w, int x, int z) {
        Set<Long> s = reserved.get(w.getUID());
        return s != null && s.contains(key(x, z));
    }

    private void reserve(World w, int x, int z, int radius) {
        Set<Long> s = reserved.computeIfAbsent(w.getUID(), k -> new HashSet<>());
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                s.add(key(x + dx, z + dz));
            }
        }
    }

    private void generate(World w, boolean nether, int chunkX, int chunkZ, Random rnd) {
        FileConfiguration c = plugin.getConfig();
        int minY;
        int maxY;
        if (nether) {
            minY = Math.max(w.getMinHeight() + 10, c.getInt("wild-islands.nether-min-y", 30));
            maxY = Math.min(w.getMaxHeight() - 30, c.getInt("wild-islands.nether-max-y", 100));
        } else {
            int base = c.getInt("island-height", 100);
            minY = Math.max(w.getMinHeight() + 10, base + c.getInt("wild-islands.min-y-offset", -40));
            maxY = Math.min(w.getMaxHeight() - 30, base + c.getInt("wild-islands.max-y-offset", 60));
        }
        if (maxY <= minY) {
            return;
        }
        int y = minY + rnd.nextInt(maxY - minY + 1);
        int rMin = Math.max(2, Math.min(8, c.getInt("wild-islands.min-radius", 3)));
        int rMax = Math.max(rMin, Math.min(9, c.getInt("wild-islands.max-radius", 6)));
        int r = rMin + rnd.nextInt(rMax - rMin + 1);
        Type type = (nether ? NETHER : OVERWORLD)[rnd.nextInt((nether ? NETHER : OVERWORLD).length)];
        int cx = (chunkX << 4) + 8;
        int cz = (chunkZ << 4) + 8;
        boolean mobs = c.getBoolean("wild-islands.mobs", true);
        double lootChance = c.getDouble("wild-islands.loot-chance", 0.6);
        if (rnd.nextInt(100) < c.getInt("wild-islands.grand-chance", 6)) {
            // A rare, much bigger island that always has a chest.
            r = Math.min(10, rMax + 3);
            lootChance = 1.0;
        }

        try {
            switch (type) {
                case MEADOW -> meadow(w, rnd, cx, y, cz, r, mobs, lootChance);
                case DESERT -> desert(w, rnd, cx, y, cz, r, lootChance);
                case ORE -> ore(w, rnd, cx, y, cz, r, lootChance);
                case SNOW -> snow(w, rnd, cx, y, cz, r, mobs, lootChance);
                case MUSHROOM -> mushroom(w, rnd, cx, y, cz, r, mobs, lootChance);
                case POND -> pond(w, rnd, cx, y, cz, Math.max(r, 4), mobs, lootChance);
                case VILLAGE -> village(w, rnd, cx, y, cz, Math.max(r, 5), mobs);
                case DUNGEON -> dungeon(w, rnd, cx, y, cz, Math.max(r, 5));
                case TREASURE -> treasure(w, rnd, cx, y, cz, nether);
                case NETHERRACK -> netherrack(w, rnd, cx, y, cz, r, mobs, lootChance);
                case SOUL -> soul(w, rnd, cx, y, cz, r, lootChance);
                case BLACKSTONE -> blackstone(w, rnd, cx, y, cz, r, mobs, lootChance);
                case FORTRESS -> fortress(w, rnd, cx, y, cz, Math.max(r, 5));
                case JUNGLE -> jungle(w, rnd, cx, y, cz, r, mobs, lootChance);
                case CHERRY -> cherry(w, rnd, cx, y, cz, r, mobs, lootChance);
                case SWAMP -> swamp(w, rnd, cx, y, cz, Math.max(r, 4), mobs, lootChance);
                case BADLANDS -> badlands(w, rnd, cx, y, cz, r, lootChance);
                case LUSH -> lush(w, rnd, cx, y, cz, Math.max(r, 4), mobs, lootChance);
                case RUINS -> ruins(w, rnd, cx, y, cz, Math.max(r, 5));
                default -> {
                }
            }
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not build a wild " + type + " island", ex);
        }
    }

    // ------------------------------------------------------------------ palettes

    private static Palette grass(boolean ores) {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) {
                return Material.GRASS_BLOCK;
            }
            if (layer <= 2) {
                return Material.DIRT;
            }
            double roll = rnd.nextDouble();
            if (ores && roll < 0.04) return Material.COAL_ORE;
            if (ores && roll < 0.06) return Material.IRON_ORE;
            if (roll < 0.12) return Material.GRAVEL;
            if (roll < 0.20) return Material.ANDESITE;
            return Material.STONE;
        };
    }

    private static Palette sand() {
        return (layer, depth, f, rnd) -> {
            if (layer <= 1) return Material.SAND;
            if (layer <= 3) return Material.SANDSTONE;
            return rnd.nextInt(6) == 0 ? Material.GRAVEL : Material.STONE;
        };
    }

    private static Palette stone() {
        return (layer, depth, f, rnd) -> {
            double roll = rnd.nextDouble();
            if (layer == 0) {
                return roll < 0.2 ? Material.COBBLESTONE : Material.STONE;
            }
            if (roll < 0.09) return Material.COAL_ORE;
            if (roll < 0.14) return Material.IRON_ORE;
            if (roll < 0.17) return Material.COPPER_ORE;
            if (roll < 0.19) return Material.GOLD_ORE;
            if (roll < 0.21) return Material.REDSTONE_ORE;
            if (roll < 0.22) return Material.LAPIS_ORE;
            if (roll < 0.228) return Material.DIAMOND_ORE;
            if (roll < 0.30) return Material.ANDESITE;
            if (roll < 0.36) return Material.GRANITE;
            if (roll < 0.42) return Material.DIORITE;
            return Material.STONE;
        };
    }

    private static Palette snowy() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return rnd.nextInt(8) == 0 ? Material.PACKED_ICE : Material.SNOW_BLOCK;
            if (layer <= 2) return Material.DIRT;
            return Material.STONE;
        };
    }

    private static Palette mycelium() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return Material.MYCELIUM;
            if (layer <= 2) return Material.DIRT;
            return Material.STONE;
        };
    }

    private static Palette netherrack() {
        return (layer, depth, f, rnd) -> {
            double roll = rnd.nextDouble();
            if (layer > 0 && roll < 0.07) return Material.NETHER_QUARTZ_ORE;
            if (layer > 0 && roll < 0.10) return Material.GLOWSTONE;
            if (roll < 0.15) return Material.MAGMA_BLOCK;
            return Material.NETHERRACK;
        };
    }

    private static Palette soulPalette() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return rnd.nextBoolean() ? Material.SOUL_SAND : Material.SOUL_SOIL;
            return rnd.nextInt(5) == 0 ? Material.NETHERRACK : Material.SOUL_SOIL;
        };
    }

    private static Palette blackstonePalette() {
        return (layer, depth, f, rnd) -> {
            double roll = rnd.nextDouble();
            if (layer > 0 && roll < 0.01) return Material.ANCIENT_DEBRIS;
            if (roll < 0.06) return Material.NETHER_GOLD_ORE;
            if (roll < 0.09) return Material.GILDED_BLACKSTONE;
            return Material.BLACKSTONE;
        };
    }

    private static Palette fortressPalette() {
        return (layer, depth, f, rnd) -> {
            if (layer <= 1) return rnd.nextInt(5) == 0 ? Material.NETHERRACK : Material.NETHER_BRICKS;
            return rnd.nextInt(8) == 0 ? Material.MAGMA_BLOCK : Material.NETHERRACK;
        };
    }

    // ------------------------------------------------------------------ overworld islands

    private void meadow(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), grass(true));
        trees(w, rnd, s, 1 + rnd.nextInt(r >= 5 ? 3 : 2), 0.6, TreeType.TREE, TreeType.BIRCH);
        flora(w, rnd, s, r * 3);
        underside(w, rnd, s, Material.HANGING_ROOTS, r);
        if (mobs) {
            EntityType[] animals = {EntityType.SHEEP, EntityType.COW, EntityType.PIG, EntityType.CHICKEN};
            int count = 1 + rnd.nextInt(3);
            for (int i = 0; i < count; i++) {
                spawn(w, animals[rnd.nextInt(animals.length)], s.take(rnd, 0.0, 0.7));
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    private void desert(World w, Random rnd, int cx, int y, int cz, int r, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), sand());
        List<Spot> water = new ArrayList<>();
        if (r >= 4) {
            Spot p;
            while ((p = s.take(rnd, 0.0, 0.3)) != null) {
                IslandShaper.put(w, p.x(), p.y(), p.z(), Material.WATER);
                water.add(p);
            }
            // Sugar cane growing beside the oasis water.
            for (int i = 0; i < 5; i++) {
                Spot c = s.take(rnd, 0.3, 0.65);
                if (c != null && nextToWater(c, water)) {
                    int h = 1 + rnd.nextInt(3);
                    for (int k = 1; k <= h; k++) {
                        IslandShaper.put(w, c.x(), c.y() + k, c.z(), Material.SUGAR_CANE);
                    }
                }
            }
        }
        List<Spot> cacti = new ArrayList<>();
        int wanted = 1 + rnd.nextInt(3);
        for (int i = 0; i < wanted; i++) {
            Spot c = s.take(rnd, 0.35, 0.9);
            if (c == null || tooClose(c, cacti, 3)) {
                continue;
            }
            cacti.add(c);
            int h = 1 + rnd.nextInt(3);
            for (int k = 1; k <= h; k++) {
                IslandShaper.put(w, c.x(), c.y() + k, c.z(), Material.CACTUS);
            }
        }
        for (int i = 0; i < 3; i++) {
            Spot b = s.take(rnd, 0.0, 0.95);
            if (b != null) {
                IslandShaper.put(w, b.x(), b.y() + 1, b.z(), Material.DEAD_BUSH);
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    private void ore(World w, Random rnd, int cx, int y, int cz, int r, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, r + 1, stone());
        for (int i = 0; i < 4; i++) {
            Spot p = s.take(rnd, 0.1, 0.9);
            if (p != null) {
                IslandShaper.put(w, p.x(), p.y(), p.z(), rnd.nextBoolean() ? Material.COAL_ORE : Material.IRON_ORE);
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(3));
    }

    private void snow(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), snowy());
        trees(w, rnd, s, 1 + rnd.nextInt(2), 0.6, TreeType.REDWOOD, TreeType.REDWOOD);
        Spot p;
        while ((p = s.take(rnd, 0.0, 0.95)) != null) {
            if (rnd.nextInt(100) < 60 && w.getBlockAt(p.x(), p.y() + 1, p.z()).getType().isAir()) {
                IslandShaper.put(w, p.x(), p.y() + 1, p.z(), Material.SNOW);
            }
        }
        if (mobs) {
            // Re-take spots after clearing: just drop animals near the centre.
            Location l = new Location(w, cx + 0.5, y + 2, cz + 0.5);
            w.spawnEntity(l, rnd.nextBoolean() ? EntityType.FOX : EntityType.RABBIT);
        }
        // chest sits on the island centre
        if (rnd.nextDouble() < lootChance) {
            chestAt(w, rnd, cx + 1, y + 1, cz + 1, Loot.OVERWORLD, 3 + rnd.nextInt(3));
        }
    }

    private void mushroom(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), mycelium());
        if (r >= 4) {
            Spot g = s.take(rnd, 0.0, 0.35);
            if (g != null) {
                w.generateTree(new Location(w, g.x(), g.y() + 1, g.z()),
                        rnd.nextBoolean() ? TreeType.RED_MUSHROOM : TreeType.BROWN_MUSHROOM);
            }
        }
        int small = 3 + rnd.nextInt(4);
        for (int i = 0; i < small; i++) {
            Spot p = s.take(rnd, 0.0, 0.9);
            if (p != null && w.getBlockAt(p.x(), p.y() + 1, p.z()).getType().isAir()) {
                IslandShaper.put(w, p.x(), p.y() + 1, p.z(),
                        rnd.nextBoolean() ? Material.RED_MUSHROOM : Material.BROWN_MUSHROOM);
            }
        }
        if (mobs) {
            int count = 1 + rnd.nextInt(2);
            for (int i = 0; i < count; i++) {
                spawn(w, EntityType.MOOSHROOM, s.take(rnd, 0.0, 0.7));
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(3));
    }

    private void pond(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), grass(false));
        List<Spot> water = new ArrayList<>();
        Spot p;
        while ((p = s.take(rnd, 0.0, 0.32)) != null) {
            IslandShaper.put(w, p.x(), p.y(), p.z(), Material.WATER);
            water.add(p);
            if (rnd.nextInt(100) < 40) {
                IslandShaper.put(w, p.x(), p.y() + 1, p.z(), Material.LILY_PAD);
            }
        }
        for (int i = 0; i < 6; i++) {
            Spot c = s.take(rnd, 0.32, 0.7);
            if (c != null && nextToWater(c, water)) {
                int h = 1 + rnd.nextInt(3);
                for (int k = 1; k <= h; k++) {
                    IslandShaper.put(w, c.x(), c.y() + k, c.z(), Material.SUGAR_CANE);
                }
            }
        }
        trees(w, rnd, s, 1, 0.8, TreeType.TREE, TreeType.TREE);
        flora(w, rnd, s, r * 2);
        if (mobs && !water.isEmpty()) {
            Spot wp = water.get(rnd.nextInt(water.size()));
            w.spawnEntity(new Location(w, wp.x() + 0.5, wp.y() + 0.2, wp.z() + 0.5),
                    rnd.nextBoolean() ? EntityType.COD : EntityType.SALMON);
            if (rnd.nextBoolean()) {
                spawn(w, EntityType.FROG, s.take(rnd, 0.3, 0.8));
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(3));
    }

    private void village(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), grass(false));
        // flatten a square for the hut and clear the air above it
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                IslandShaper.put(w, cx + dx, y - 1, cz + dz, Material.DIRT);
                IslandShaper.put(w, cx + dx, y, cz + dz, Material.GRASS_BLOCK);
                for (int k = 1; k <= 6; k++) {
                    IslandShaper.put(w, cx + dx, y + k, cz + dz, Material.AIR);
                }
            }
        }
        s.surface.removeIf(sp -> Math.max(Math.abs(sp.x() - cx), Math.abs(sp.z() - cz)) <= 3);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int cheb = Math.max(Math.abs(dx), Math.abs(dz));
                if (cheb <= 2) {
                    IslandShaper.put(w, cx + dx, y, cz + dz, Material.OAK_PLANKS);
                    IslandShaper.put(w, cx + dx, y + 4, cz + dz, Material.OAK_PLANKS);
                    if (cheb == 2) {
                        boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                        for (int k = 1; k <= 3; k++) {
                            IslandShaper.put(w, cx + dx, y + k, cz + dz, corner ? Material.OAK_LOG : Material.OAK_PLANKS);
                        }
                    }
                } else {
                    IslandShaper.put(w, cx + dx, y + 4, cz + dz, Material.OAK_SLAB);
                }
            }
        }
        // windows and a doorway
        IslandShaper.put(w, cx + 2, y + 2, cz, Material.GLASS);
        IslandShaper.put(w, cx - 2, y + 2, cz, Material.GLASS);
        IslandShaper.put(w, cx, y + 2, cz - 2, Material.GLASS);
        IslandShaper.put(w, cx, y + 1, cz + 2, Material.AIR);
        IslandShaper.put(w, cx, y + 2, cz + 2, Material.AIR);
        // furnishings: a job site block (the villager picks a profession from it), a torch and a chest
        IslandShaper.put(w, cx + 1, y + 1, cz - 1, JOB_SITES[rnd.nextInt(JOB_SITES.length)]);
        IslandShaper.put(w, cx - 1, y + 1, cz + 1, Material.TORCH);
        chestAt(w, rnd, cx - 1, y + 1, cz - 1, Loot.VILLAGE, 3 + rnd.nextInt(3));
        if (mobs) {
            w.spawnEntity(new Location(w, cx + 0.5, y + 1, cz + 0.5), EntityType.VILLAGER);
        }
        // a few farm-ish props outside, plus a tree and flowers
        for (int i = 0; i < 2; i++) {
            Spot h = s.takeOutside(rnd, 4);
            if (h != null) {
                IslandShaper.put(w, h.x(), h.y() + 1, h.z(), Material.HAY_BLOCK);
            }
        }
        Spot pumpkin = s.takeOutside(rnd, 4);
        if (pumpkin != null) {
            IslandShaper.put(w, pumpkin.x(), pumpkin.y() + 1, pumpkin.z(), Material.PUMPKIN);
        }
        Spot tree = s.takeOutside(rnd, 4);
        if (tree != null) {
            w.generateTree(new Location(w, tree.x(), tree.y() + 1, tree.z()), TreeType.TREE);
        }
        flora(w, rnd, s, r * 2);
    }

    private void dungeon(World w, Random rnd, int cx, int y, int cz, int r) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), stone());
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int cheb = Math.max(Math.abs(dx), Math.abs(dz));
                IslandShaper.put(w, cx + dx, y - 1, cz + dz, Material.COBBLESTONE);
                IslandShaper.put(w, cx + dx, y, cz + dz, mossy(rnd));
                for (int k = 1; k <= 4; k++) {
                    Material m;
                    if (k == 4) {
                        m = mossy(rnd);
                    } else if (cheb == 3) {
                        m = mossy(rnd);
                    } else {
                        m = Material.AIR;
                    }
                    IslandShaper.put(w, cx + dx, y + k, cz + dz, m);
                }
            }
        }
        EntityType[] mobs = {EntityType.ZOMBIE, EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER};
        spawner(w, cx, y + 1, cz, mobs[rnd.nextInt(mobs.length)]);
        chestAt(w, rnd, cx + 2, y + 1, cz + 2, Loot.DUNGEON, 4 + rnd.nextInt(3));
        if (rnd.nextBoolean()) {
            chestAt(w, rnd, cx - 2, y + 1, cz - 2, Loot.DUNGEON, 3 + rnd.nextInt(3));
        }
    }

    private void treasure(World w, Random rnd, int cx, int y, int cz, boolean nether) {
        Palette palette = nether ? blackstonePalette() : stone();
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, 3, 3, palette);
        // a flat spot for the chest in the middle
        IslandShaper.put(w, cx, y, cz, nether ? Material.POLISHED_BLACKSTONE_BRICKS : Material.MOSSY_COBBLESTONE);
        IslandShaper.put(w, cx, y + 1, cz, Material.AIR);
        chestAt(w, rnd, cx, y + 1, cz, nether ? Loot.NETHER : Loot.TREASURE, 5 + rnd.nextInt(3));
        Spot torch = s.take(rnd, 0.4, 0.8);
        if (torch != null && !nether) {
            IslandShaper.put(w, torch.x(), torch.y() + 1, torch.z(), Material.TORCH);
        }
    }

    // ------------------------------------------------------------------ more overworld islands

    private void jungle(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), jungleGround());
        trees(w, rnd, s, 2 + rnd.nextInt(2), 0.65, TreeType.SMALL_JUNGLE, TreeType.JUNGLE_BUSH);
        for (int i = 0; i < 2; i++) {
            Spot m = s.take(rnd, 0.0, 0.9);
            if (m != null && w.getBlockAt(m.x(), m.y() + 1, m.z()).getType().isAir()) {
                IslandShaper.put(w, m.x(), m.y() + 1, m.z(), Material.MELON);
            }
        }
        for (int i = 0; i < 2; i++) {
            Spot b = s.take(rnd, 0.2, 0.9);
            if (b != null) {
                int h = 2 + rnd.nextInt(3);
                for (int k = 1; k <= h; k++) {
                    IslandShaper.put(w, b.x(), b.y() + k, b.z(), Material.BAMBOO);
                }
            }
        }
        groundCover(w, rnd, s, r * 3, Material.FERN, Material.SHORT_GRASS, Material.SHORT_GRASS);
        underside(w, rnd, s, Material.HANGING_ROOTS, r + 2);
        if (mobs) {
            spawn(w, EntityType.PARROT, s.take(rnd, 0.0, 0.7));
            if (rnd.nextBoolean()) {
                spawn(w, EntityType.PARROT, s.take(rnd, 0.0, 0.7));
            }
            if (rnd.nextInt(100) < 40) {
                spawn(w, EntityType.OCELOT, s.take(rnd, 0.0, 0.7));
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    private void cherry(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), grass(false));
        trees(w, rnd, s, 1 + rnd.nextInt(r >= 5 ? 3 : 2), 0.6, TreeType.CHERRY, TreeType.CHERRY);
        for (int i = 0; i < r * 2; i++) {
            Spot p = s.take(rnd, 0.0, 0.92);
            if (p != null && w.getBlockAt(p.x(), p.y() + 1, p.z()).getType().isAir()
                    && growsFlora(w.getBlockAt(p.x(), p.y(), p.z()).getType())) {
                IslandShaper.put(w, p.x(), p.y() + 1, p.z(), Material.PINK_PETALS);
            }
        }
        groundCover(w, rnd, s, r * 2, Material.PINK_TULIP, Material.SHORT_GRASS, Material.SHORT_GRASS);
        underside(w, rnd, s, Material.HANGING_ROOTS, r);
        if (mobs) {
            EntityType[] animals = {EntityType.SHEEP, EntityType.RABBIT, EntityType.BEE, EntityType.BEE};
            int count = 1 + rnd.nextInt(3);
            for (int i = 0; i < count; i++) {
                spawn(w, animals[rnd.nextInt(animals.length)], s.take(rnd, 0.0, 0.7));
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    private void swamp(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), swampGround());
        List<Spot> water = pool(w, rnd, s, 0.4, 50);
        caneBeside(w, rnd, s, water, 5);
        trees(w, rnd, s, 1 + rnd.nextInt(2), 0.7, TreeType.SWAMP, TreeType.SWAMP);
        groundCover(w, rnd, s, r * 2, Material.SHORT_GRASS, Material.BLUE_ORCHID, Material.BROWN_MUSHROOM);
        underside(w, rnd, s, Material.HANGING_ROOTS, r);
        if (mobs) {
            int frogs = 1 + rnd.nextInt(2);
            for (int i = 0; i < frogs; i++) {
                spawn(w, EntityType.FROG, s.take(rnd, 0.4, 0.8));
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    private void badlands(World w, Random rnd, int cx, int y, int cz, int r, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, r + 1, badlandsGround());
        List<Spot> cacti = new ArrayList<>();
        int wanted = 1 + rnd.nextInt(2);
        for (int i = 0; i < wanted; i++) {
            Spot c = s.take(rnd, 0.3, 0.9);
            if (c == null || tooClose(c, cacti, 4)) {
                continue;
            }
            cacti.add(c);
            int h = 1 + rnd.nextInt(3);
            for (int k = 1; k <= h; k++) {
                IslandShaper.put(w, c.x(), c.y() + k, c.z(), Material.CACTUS);
            }
        }
        for (int i = 0; i < 3; i++) {
            Spot b = s.take(rnd, 0.0, 0.95);
            if (b != null) {
                IslandShaper.put(w, b.x(), b.y() + 1, b.z(), Material.DEAD_BUSH);
            }
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    private void lush(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), lushGround());
        trees(w, rnd, s, 1, 0.5, TreeType.AZALEA, TreeType.AZALEA);
        List<Spot> water = pool(w, rnd, s, 0.28, 0);
        int bushes = 2 + rnd.nextInt(2);
        for (int i = 0; i < bushes; i++) {
            Spot b = s.take(rnd, 0.2, 0.9);
            if (b != null && w.getBlockAt(b.x(), b.y() + 1, b.z()).getType().isAir()) {
                IslandShaper.put(w, b.x(), b.y() + 1, b.z(),
                        rnd.nextBoolean() ? Material.AZALEA : Material.FLOWERING_AZALEA);
            }
        }
        groundCover(w, rnd, s, r * 3, Material.MOSS_CARPET, Material.MOSS_CARPET, Material.SHORT_GRASS);
        underside(w, rnd, s, Material.SPORE_BLOSSOM, 3);
        underside(w, rnd, s, Material.HANGING_ROOTS, r);
        if (mobs && !water.isEmpty()) {
            Spot wp = water.get(rnd.nextInt(water.size()));
            w.spawnEntity(new Location(w, wp.x() + 0.5, wp.y() + 0.2, wp.z() + 0.5), EntityType.AXOLOTL);
        }
        maybeChest(w, rnd, s, Loot.OVERWORLD, lootChance, 3 + rnd.nextInt(4));
    }

    /** A crumbling stone-brick tower: broken walls, cobwebs, a chest and sometimes a skeleton spawner. */
    private void ruins(World w, Random rnd, int cx, int y, int cz, int r) {
        IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), ruinGround());
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int cheb = Math.max(Math.abs(dx), Math.abs(dz));
                IslandShaper.put(w, cx + dx, y - 1, cz + dz, Material.STONE);
                IslandShaper.put(w, cx + dx, y, cz + dz, brick(rnd));
                for (int k = 1; k <= 5; k++) {
                    Material m = Material.AIR;
                    if (cheb == 2 && k <= 4 && rnd.nextDouble() < 0.95 - 0.22 * (k - 1)) {
                        m = brick(rnd);
                    }
                    IslandShaper.put(w, cx + dx, y + k, cz + dz, m);
                }
            }
        }
        IslandShaper.put(w, cx, y + 1, cz + 2, Material.AIR);
        IslandShaper.put(w, cx, y + 2, cz + 2, Material.AIR);
        for (int i = 0; i < 2; i++) {
            IslandShaper.put(w, cx + rnd.nextInt(3) - 1, y + 3, cz + rnd.nextInt(3) - 1, Material.COBWEB);
        }
        chestAt(w, rnd, cx - 1, y + 1, cz - 1, Loot.DUNGEON, 4 + rnd.nextInt(3));
        if (rnd.nextInt(100) < 35) {
            spawner(w, cx + 1, y + 1, cz + 1, EntityType.SKELETON);
        } else {
            chestAt(w, rnd, cx + 1, y + 1, cz + 1, Loot.TREASURE, 3 + rnd.nextInt(3));
        }
    }

    // ------------------------------------------------------------------ nether islands

    private void netherrack(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r), netherrack());
        if (mobs && rnd.nextDouble() < 0.5) {
            spawn(w, EntityType.ZOMBIFIED_PIGLIN, s.take(rnd, 0.0, 0.7));
        }
        maybeChest(w, rnd, s, Loot.NETHER, lootChance, 3 + rnd.nextInt(4));
    }

    private void soul(World w, Random rnd, int cx, int y, int cz, int r, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), soulPalette());
        int warts = 2 + rnd.nextInt(3);
        for (int i = 0; i < warts; i++) {
            Spot p = s.take(rnd, 0.0, 0.85);
            if (p != null) {
                IslandShaper.put(w, p.x(), p.y(), p.z(), Material.SOUL_SAND); // nether wart only grows on soul sand
                IslandShaper.put(w, p.x(), p.y() + 1, p.z(), Material.NETHER_WART);
            }
        }
        maybeChest(w, rnd, s, Loot.NETHER, lootChance, 3 + rnd.nextInt(3));
    }

    private void blackstone(World w, Random rnd, int cx, int y, int cz, int r, boolean mobs, double lootChance) {
        Shape s = IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r), blackstonePalette());
        if (mobs && rnd.nextDouble() < 0.4) {
            spawn(w, EntityType.PIGLIN, s.take(rnd, 0.0, 0.7));
        }
        maybeChest(w, rnd, s, Loot.NETHER, lootChance, 3 + rnd.nextInt(4));
    }

    private void fortress(World w, Random rnd, int cx, int y, int cz, int r) {
        IslandShaper.build(w, rnd, cx, y, cz, r, Math.max(3, r - 1), fortressPalette());
        // flat brick pad with a blaze spawner on a pedestal ringed by fences
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                IslandShaper.put(w, cx + dx, y, cz + dz, Material.NETHER_BRICKS);
                for (int k = 1; k <= 3; k++) {
                    IslandShaper.put(w, cx + dx, y + k, cz + dz, Material.AIR);
                }
                if (Math.max(Math.abs(dx), Math.abs(dz)) == 2 && (Math.abs(dx) + Math.abs(dz)) % 2 == 0) {
                    IslandShaper.put(w, cx + dx, y + 1, cz + dz, Material.NETHER_BRICK_FENCE);
                }
            }
        }
        IslandShaper.put(w, cx, y + 1, cz, Material.NETHER_BRICKS);
        spawner(w, cx, y + 2, cz, EntityType.BLAZE);
        chestAt(w, rnd, cx - 1, y + 1, cz + 1, Loot.NETHER, 4 + rnd.nextInt(3));
        IslandShaper.put(w, cx + 1, y, cz - 1, Material.SOUL_SAND);
        IslandShaper.put(w, cx + 1, y + 1, cz - 1, Material.NETHER_WART);
    }

    // ------------------------------------------------------------------ helpers

    private static Palette jungleGround() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return rnd.nextInt(10) < 3 ? Material.PODZOL : Material.GRASS_BLOCK;
            if (layer <= 2) return Material.DIRT;
            return rnd.nextInt(10) == 0 ? Material.MOSSY_COBBLESTONE : Material.STONE;
        };
    }

    private static Palette swampGround() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return Material.GRASS_BLOCK;
            if (layer <= 2) return rnd.nextInt(5) == 0 ? Material.CLAY : Material.DIRT;
            return Material.STONE;
        };
    }

    private static Palette badlandsGround() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return Material.RED_SAND;
            if (rnd.nextInt(45) == 0) return Material.GOLD_ORE;
            return BADLANDS_BANDS[layer % BADLANDS_BANDS.length];
        };
    }

    private static Palette lushGround() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return Material.MOSS_BLOCK;
            if (layer <= 2) return rnd.nextInt(4) == 0 ? Material.CLAY : Material.DIRT;
            return Material.STONE;
        };
    }

    private static Palette ruinGround() {
        return (layer, depth, f, rnd) -> {
            if (layer == 0) return brick(rnd);
            return rnd.nextInt(4) == 0 ? Material.COBBLESTONE : Material.STONE;
        };
    }

    private static Material brick(Random rnd) {
        int roll = rnd.nextInt(100);
        if (roll < 45) return Material.STONE_BRICKS;
        if (roll < 80) return Material.MOSSY_STONE_BRICKS;
        return Material.CRACKED_STONE_BRICKS;
    }

    private static boolean growsFlora(Material m) {
        return m == Material.GRASS_BLOCK || m == Material.PODZOL || m == Material.MOSS_BLOCK;
    }

    /** Scatters the given plants (one chosen at random per spot) on grassy ground. */
    private void groundCover(World w, Random rnd, Shape s, int attempts, Material... plants) {
        for (int i = 0; i < attempts; i++) {
            Spot p = s.take(rnd, 0.0, 0.92);
            if (p == null) {
                return;
            }
            Block above = w.getBlockAt(p.x(), p.y() + 1, p.z());
            if (!above.getType().isAir() || !growsFlora(w.getBlockAt(p.x(), p.y(), p.z()).getType())) {
                continue;
            }
            above.setType(plants[rnd.nextInt(plants.length)], false);
        }
    }

    /** Turns the middle of the island into a small pool; returns the water spots. */
    private List<Spot> pool(World w, Random rnd, Shape s, double maxDist, int lilyPercent) {
        List<Spot> water = new ArrayList<>();
        Spot p;
        while ((p = s.take(rnd, 0.0, maxDist)) != null) {
            IslandShaper.put(w, p.x(), p.y(), p.z(), Material.WATER);
            water.add(p);
            if (lilyPercent > 0 && rnd.nextInt(100) < lilyPercent) {
                IslandShaper.put(w, p.x(), p.y() + 1, p.z(), Material.LILY_PAD);
            }
        }
        return water;
    }

    private void caneBeside(World w, Random rnd, Shape s, List<Spot> water, int tries) {
        for (int i = 0; i < tries; i++) {
            Spot c = s.take(rnd, 0.3, 0.75);
            if (c != null && nextToWater(c, water)) {
                int h = 1 + rnd.nextInt(3);
                for (int k = 1; k <= h; k++) {
                    IslandShaper.put(w, c.x(), c.y() + k, c.z(), Material.SUGAR_CANE);
                }
            }
        }
    }

    /** Hangs something (roots, spore blossoms...) from the underside of the island. */
    private void underside(World w, Random rnd, Shape s, Material m, int count) {
        for (int i = 0; i < count; i++) {
            Spot b = s.takeBottom(rnd, 0.1, 0.8);
            if (b != null && w.getBlockAt(b.x(), b.y() - 1, b.z()).getType().isAir()) {
                IslandShaper.put(w, b.x(), b.y() - 1, b.z(), m);
            }
        }
    }

    private static Material mossy(Random rnd) {
        return rnd.nextInt(3) == 0 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE;
    }

    private void trees(World w, Random rnd, Shape s, int count, double maxDist, TreeType a, TreeType b) {
        List<Spot> trunks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Spot t = s.take(rnd, 0.0, maxDist);
            if (t == null) {
                return;
            }
            if (tooClose(t, trunks, 5)) {
                continue;
            }
            trunks.add(t);
            w.generateTree(new Location(w, t.x(), t.y() + 1, t.z()), rnd.nextInt(3) == 0 ? b : a);
        }
    }

    private static boolean tooClose(Spot p, List<Spot> others, int manhattan) {
        for (Spot o : others) {
            if (Math.abs(o.x() - p.x()) + Math.abs(o.z() - p.z()) < manhattan) {
                return true;
            }
        }
        return false;
    }

    private static boolean nextToWater(Spot p, List<Spot> water) {
        for (Spot o : water) {
            if (o.y() == p.y() && Math.abs(o.x() - p.x()) + Math.abs(o.z() - p.z()) == 1) {
                return true;
            }
        }
        return false;
    }

    /** Short grass and wildflowers on grassy spots. */
    private void flora(World w, Random rnd, Shape s, int attempts) {
        for (int i = 0; i < attempts; i++) {
            Spot p = s.take(rnd, 0.0, 0.92);
            if (p == null) {
                return;
            }
            Block above = w.getBlockAt(p.x(), p.y() + 1, p.z());
            if (!above.getType().isAir() || !growsFlora(w.getBlockAt(p.x(), p.y(), p.z()).getType())) {
                continue;
            }
            above.setType(rnd.nextInt(3) == 0 ? FLOWERS[rnd.nextInt(FLOWERS.length)] : Material.SHORT_GRASS, false);
        }
    }

    private void spawn(World w, EntityType type, Spot s) {
        if (s != null) {
            w.spawnEntity(new Location(w, s.x() + 0.5, s.y() + 1, s.z() + 0.5), type);
        }
    }

    private void maybeChest(World w, Random rnd, Shape s, List<Loot.Entry> table, double chance, int stacks) {
        if (rnd.nextDouble() >= chance) {
            return;
        }
        Spot c = s.take(rnd, 0.1, 0.7);
        if (c != null) {
            chestAt(w, rnd, c.x(), c.y() + 1, c.z(), table, stacks);
        }
    }

    private void chestAt(World w, Random rnd, int x, int y, int z, List<Loot.Entry> table, int stacks) {
        Block block = w.getBlockAt(x, y, z);
        block.setType(Material.CHEST, false);
        if (block.getBlockData() instanceof Directional d) {
            d.setFacing(FACES[rnd.nextInt(FACES.length)]);
            block.setBlockData(d, false);
        }
        if (block.getState() instanceof Chest chest) {
            Loot.fill(chest.getBlockInventory(), rnd, table, stacks);
        }
    }

    private void spawner(World w, int x, int y, int z, EntityType type) {
        Block block = w.getBlockAt(x, y, z);
        block.setType(Material.SPAWNER, false);
        if (block.getState() instanceof CreatureSpawner cs) {
            cs.setSpawnedType(type);
            cs.update();
        }
    }
}
