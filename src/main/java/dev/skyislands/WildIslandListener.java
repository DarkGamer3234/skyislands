package dev.skyislands;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Directional;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Random;

/**
 * Sprinkles small random islands (with random loot, trees, ores and mobs) into newly
 * generated chunks of the skyblock overworld and nether. Each island fits inside its own
 * chunk, so nothing spills over.
 */
public final class WildIslandListener implements Listener {

    private enum Type { GRASS, SAND, STONE, SNOW, MUSHROOM, NETHERRACK, SOUL, BLACKSTONE, TREASURE }

    private static final Type[] OVERWORLD_TYPES = {
            Type.GRASS, Type.SAND, Type.STONE, Type.SNOW, Type.MUSHROOM, Type.TREASURE};
    private static final Type[] NETHER_TYPES = {
            Type.NETHERRACK, Type.SOUL, Type.BLACKSTONE, Type.TREASURE};

    private record Loot(Material material, int min, int max, int weight) {
    }

    private static final BlockFace[] FACES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private static final List<Loot> LOOT = List.of(
            new Loot(Material.BREAD, 2, 6, 10),
            new Loot(Material.COOKED_BEEF, 2, 5, 8),
            new Loot(Material.COAL, 3, 8, 9),
            new Loot(Material.IRON_INGOT, 1, 4, 8),
            new Loot(Material.GOLD_INGOT, 1, 3, 5),
            new Loot(Material.DIAMOND, 1, 2, 2),
            new Loot(Material.EMERALD, 1, 3, 3),
            new Loot(Material.COBBLESTONE, 16, 32, 8),
            new Loot(Material.OAK_SAPLING, 1, 3, 7),
            new Loot(Material.BIRCH_SAPLING, 1, 2, 4),
            new Loot(Material.BONE_MEAL, 2, 6, 7),
            new Loot(Material.SAND, 4, 12, 5),
            new Loot(Material.SUGAR_CANE, 1, 3, 4),
            new Loot(Material.CACTUS, 1, 2, 3),
            new Loot(Material.MELON_SEEDS, 1, 2, 4),
            new Loot(Material.PUMPKIN_SEEDS, 1, 2, 4),
            new Loot(Material.WHEAT_SEEDS, 2, 6, 5),
            new Loot(Material.STRING, 2, 6, 4),
            new Loot(Material.ARROW, 8, 16, 4),
            new Loot(Material.WATER_BUCKET, 1, 1, 3),
            new Loot(Material.LAVA_BUCKET, 1, 1, 3),
            new Loot(Material.OBSIDIAN, 2, 4, 2),
            new Loot(Material.ENDER_PEARL, 1, 2, 2),
            new Loot(Material.GOLDEN_APPLE, 1, 1, 1),
            new Loot(Material.NAME_TAG, 1, 1, 1),
            new Loot(Material.SADDLE, 1, 1, 1),
            new Loot(Material.IRON_PICKAXE, 1, 1, 2),
            new Loot(Material.ICE, 1, 3, 3)
    );

    private static final List<Loot> NETHER_LOOT = List.of(
            new Loot(Material.COOKED_PORKCHOP, 3, 8, 9),
            new Loot(Material.GOLD_INGOT, 2, 6, 8),
            new Loot(Material.GOLD_NUGGET, 6, 16, 6),
            new Loot(Material.QUARTZ, 4, 12, 8),
            new Loot(Material.GLOWSTONE_DUST, 3, 8, 7),
            new Loot(Material.NETHER_WART, 2, 6, 7),
            new Loot(Material.SOUL_SAND, 4, 10, 5),
            new Loot(Material.OBSIDIAN, 2, 6, 5),
            new Loot(Material.BLAZE_ROD, 1, 3, 3),
            new Loot(Material.MAGMA_CREAM, 1, 3, 3),
            new Loot(Material.FIRE_CHARGE, 2, 5, 4),
            new Loot(Material.FLINT_AND_STEEL, 1, 1, 3),
            new Loot(Material.GOLDEN_CARROT, 2, 6, 4),
            new Loot(Material.ENDER_PEARL, 1, 3, 3),
            new Loot(Material.DIAMOND, 1, 2, 2),
            new Loot(Material.ANCIENT_DEBRIS, 1, 2, 1),
            new Loot(Material.NETHERITE_SCRAP, 1, 1, 1),
            new Loot(Material.WATER_BUCKET, 1, 1, 2),
            new Loot(Material.IRON_INGOT, 2, 5, 6),
            new Loot(Material.NETHERRACK, 16, 32, 5)
    );

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;

    public WildIslandListener(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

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
        Random rnd = new Random(w.getSeed() ^ (chunkX * 341873128712L) ^ (chunkZ * 132897987541L));
        if (rnd.nextDouble() >= c.getDouble("wild-islands.chance", 0.04)) {
            return;
        }
        if (!nether && manager.nearIslandSlot(chunkX << 4, chunkZ << 4)) {
            return;
        }
        // Build on the next tick so we're not editing blocks inside the load event.
        Bukkit.getScheduler().runTask(plugin, () -> generate(w, nether, chunkX, chunkZ, rnd));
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
        int rMin = Math.max(1, Math.min(4, c.getInt("wild-islands.min-radius", 2)));
        int rMax = Math.max(rMin, Math.min(4, c.getInt("wild-islands.max-radius", 4)));
        Type[] pool = nether ? NETHER_TYPES : OVERWORLD_TYPES;
        Type type = pool[rnd.nextInt(pool.length)];
        int r = type == Type.TREASURE ? 1 : rMin + rnd.nextInt(rMax - rMin + 1);
        int cx = (chunkX << 4) + 8;
        int cz = (chunkZ << 4) + 8;

        shape(w, rnd, type, nether, cx, y, cz, r);
        decorate(w, rnd, type, cx, y, cz, r);

        boolean chest = type == Type.TREASURE || rnd.nextDouble() < c.getDouble("wild-islands.loot-chance", 0.6);
        if (chest) {
            int stacks = type == Type.TREASURE ? 5 + rnd.nextInt(4) : 3 + rnd.nextInt(4);
            placeChest(w, rnd, nether ? NETHER_LOOT : LOOT, cx + 1, y + 1, cz + 1, stacks);
        }
    }

    // ------------------------------------------------------------------ shape

    private void shape(World w, Random rnd, Type type, boolean nether, int cx, int y, int cz, int r) {
        int depth = r + 1 + rnd.nextInt(2);
        for (int i = 0; i <= depth; i++) {
            double rr = (r + 0.5) - i * (r + 0.5) / (depth + 1.0);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > rr * rr + rnd.nextInt(3)) {
                        continue;
                    }
                    set(w, cx + dx, y - i, cz + dz, material(type, nether, i, depth, rnd));
                }
            }
        }
    }

    private static Material material(Type type, boolean nether, int layer, int depth, Random rnd) {
        double roll = rnd.nextDouble();
        switch (type) {
            case SAND:
                return layer <= 1 ? Material.SAND : Material.SANDSTONE;
            case STONE:
                if (layer == 0) {
                    return Material.STONE;
                }
                if (roll < 0.10) return Material.COAL_ORE;
                if (roll < 0.16) return Material.IRON_ORE;
                if (roll < 0.19) return Material.GOLD_ORE;
                if (roll < 0.22) return Material.REDSTONE_ORE;
                if (roll < 0.235) return Material.DIAMOND_ORE;
                return rnd.nextInt(4) == 0 ? Material.COBBLESTONE : Material.STONE;
            case SNOW:
                if (layer == 0) {
                    return rnd.nextInt(6) == 0 ? Material.ICE : Material.SNOW_BLOCK;
                }
                return layer == depth ? Material.STONE : Material.DIRT;
            case MUSHROOM:
                if (layer == 0) {
                    return Material.MYCELIUM;
                }
                return layer == depth ? Material.STONE : Material.DIRT;
            case NETHERRACK:
                if (layer == 0) {
                    return Material.NETHERRACK;
                }
                if (roll < 0.08) return Material.NETHER_QUARTZ_ORE;
                if (roll < 0.11) return Material.GLOWSTONE;
                if (roll < 0.15) return Material.MAGMA_BLOCK;
                return Material.NETHERRACK;
            case SOUL:
                if (layer == 0) {
                    return roll < 0.5 ? Material.SOUL_SAND : Material.SOUL_SOIL;
                }
                return roll < 0.2 ? Material.NETHERRACK : Material.SOUL_SOIL;
            case BLACKSTONE:
                if (layer > 0 && roll < 0.01) return Material.ANCIENT_DEBRIS;
                if (roll < 0.06) return Material.NETHER_GOLD_ORE;
                if (roll < 0.09) return Material.GILDED_BLACKSTONE;
                return Material.BLACKSTONE;
            case TREASURE:
                if (nether) {
                    return layer == 0 ? Material.POLISHED_BLACKSTONE_BRICKS : Material.BLACKSTONE;
                }
                return layer == 0 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE;
            case GRASS:
            default:
                if (layer == 0) {
                    return Material.GRASS_BLOCK;
                }
                return layer == depth ? Material.STONE : Material.DIRT;
        }
    }

    // ------------------------------------------------------------------ decoration

    private void decorate(World w, Random rnd, Type type, int cx, int y, int cz, int r) {
        boolean mobs = plugin.getConfig().getBoolean("wild-islands.mobs", true);
        switch (type) {
            case GRASS -> {
                if (rnd.nextDouble() < 0.7 && r >= 2) {
                    w.generateTree(new Location(w, cx - 1, y + 1, cz - 1),
                            rnd.nextBoolean() ? TreeType.TREE : TreeType.BIRCH);
                }
                for (int i = 0; i < 3; i++) {
                    Block b = w.getBlockAt(cx + rnd.nextInt(3) - 1, y + 1, cz + rnd.nextInt(3) - 1);
                    if (b.getType().isAir()) {
                        b.setType(rnd.nextBoolean() ? Material.DANDELION : Material.POPPY, false);
                    }
                }
                if (mobs) {
                    EntityType[] animals = {EntityType.SHEEP, EntityType.COW, EntityType.PIG, EntityType.CHICKEN};
                    spawn(w, animals[rnd.nextInt(animals.length)], cx, y + 1, cz + 1);
                    if (rnd.nextBoolean()) {
                        spawn(w, animals[rnd.nextInt(animals.length)], cx + 1, y + 1, cz);
                    }
                }
            }
            case SAND -> {
                int height = 1 + rnd.nextInt(3);
                for (int i = 1; i <= height; i++) {
                    set(w, cx - 1, y + i, cz - 1, Material.CACTUS);
                }
                set(w, cx, y + 1, cz, Material.DEAD_BUSH);
            }
            case SNOW -> {
                if (r >= 2) {
                    w.generateTree(new Location(w, cx - 1, y + 1, cz - 1), TreeType.REDWOOD);
                }
            }
            case MUSHROOM -> {
                set(w, cx - 1, y + 1, cz - 1, Material.RED_MUSHROOM);
                set(w, cx, y + 1, cz - 1, Material.BROWN_MUSHROOM);
                if (mobs && rnd.nextBoolean()) {
                    spawn(w, EntityType.MOOSHROOM, cx, y + 1, cz);
                }
            }
            case NETHERRACK -> {
                if (mobs && rnd.nextDouble() < 0.5) {
                    spawn(w, EntityType.ZOMBIFIED_PIGLIN, cx, y + 1, cz - 1);
                }
            }
            case SOUL -> {
                // Nether wart only survives on soul sand, so make sure the spots are sand.
                set(w, cx - 1, y, cz - 1, Material.SOUL_SAND);
                set(w, cx - 1, y + 1, cz - 1, Material.NETHER_WART);
                set(w, cx, y, cz - 1, Material.SOUL_SAND);
                set(w, cx, y + 1, cz - 1, Material.NETHER_WART);
            }
            case BLACKSTONE -> {
                if (mobs && rnd.nextDouble() < 0.4) {
                    spawn(w, EntityType.PIGLIN, cx, y + 1, cz - 1);
                }
            }
            default -> {
            }
        }
    }

    private static void spawn(World w, EntityType type, int x, int y, int z) {
        w.spawnEntity(new Location(w, x + 0.5, y, z + 0.5), type);
    }

    // ------------------------------------------------------------------ loot

    private void placeChest(World w, Random rnd, List<Loot> table, int x, int y, int z, int stacks) {
        Block block = w.getBlockAt(x, y, z);
        block.setType(Material.CHEST, false);
        if (block.getBlockData() instanceof Directional d) {
            d.setFacing(FACES[rnd.nextInt(FACES.length)]);
            block.setBlockData(d, false);
        }
        if (block.getState() instanceof Chest chest) {
            Inventory inv = chest.getBlockInventory();
            for (int i = 0; i < stacks; i++) {
                Loot loot = pick(rnd, table);
                int amount = loot.min() + rnd.nextInt(loot.max() - loot.min() + 1);
                inv.setItem(rnd.nextInt(inv.getSize()), new ItemStack(loot.material(), amount));
            }
        }
    }

    private static Loot pick(Random rnd, List<Loot> table) {
        int total = 0;
        for (Loot l : table) {
            total += l.weight();
        }
        int roll = rnd.nextInt(total);
        for (Loot l : table) {
            roll -= l.weight();
            if (roll < 0) {
                return l;
            }
        }
        return table.get(0);
    }

    private static void set(World w, int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }
}
