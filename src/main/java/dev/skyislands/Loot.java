package dev.skyislands;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Random;

/** Weighted loot tables for wild islands and airdrops. */
final class Loot {

    record Entry(Material material, int min, int max, int weight) {
    }

    static final List<Entry> OVERWORLD = List.of(
            new Entry(Material.BREAD, 2, 6, 10),
            new Entry(Material.COOKED_BEEF, 2, 5, 8),
            new Entry(Material.COAL, 3, 8, 9),
            new Entry(Material.IRON_INGOT, 1, 4, 8),
            new Entry(Material.GOLD_INGOT, 1, 3, 5),
            new Entry(Material.DIAMOND, 1, 2, 2),
            new Entry(Material.EMERALD, 1, 3, 3),
            new Entry(Material.COBBLESTONE, 16, 32, 8),
            new Entry(Material.OAK_SAPLING, 1, 3, 7),
            new Entry(Material.BIRCH_SAPLING, 1, 2, 4),
            new Entry(Material.BONE_MEAL, 2, 6, 7),
            new Entry(Material.SAND, 4, 12, 5),
            new Entry(Material.SUGAR_CANE, 1, 3, 4),
            new Entry(Material.CACTUS, 1, 2, 3),
            new Entry(Material.MELON_SEEDS, 1, 2, 4),
            new Entry(Material.PUMPKIN_SEEDS, 1, 2, 4),
            new Entry(Material.WHEAT_SEEDS, 2, 6, 5),
            new Entry(Material.STRING, 2, 6, 4),
            new Entry(Material.ARROW, 8, 16, 4),
            new Entry(Material.WATER_BUCKET, 1, 1, 3),
            new Entry(Material.LAVA_BUCKET, 1, 1, 3),
            new Entry(Material.OBSIDIAN, 2, 4, 2),
            new Entry(Material.ENDER_PEARL, 1, 2, 2),
            new Entry(Material.GOLDEN_APPLE, 1, 1, 1),
            new Entry(Material.NAME_TAG, 1, 1, 1),
            new Entry(Material.SADDLE, 1, 1, 1),
            new Entry(Material.IRON_PICKAXE, 1, 1, 2),
            new Entry(Material.ICE, 1, 3, 3)
    );

    static final List<Entry> TREASURE = List.of(
            new Entry(Material.DIAMOND, 1, 3, 6),
            new Entry(Material.EMERALD, 2, 5, 6),
            new Entry(Material.IRON_INGOT, 3, 8, 10),
            new Entry(Material.GOLD_INGOT, 2, 6, 8),
            new Entry(Material.GOLDEN_APPLE, 1, 2, 4),
            new Entry(Material.ENDER_PEARL, 1, 3, 4),
            new Entry(Material.EXPERIENCE_BOTTLE, 3, 8, 6),
            new Entry(Material.OBSIDIAN, 3, 6, 4),
            new Entry(Material.LAVA_BUCKET, 1, 1, 3),
            new Entry(Material.WATER_BUCKET, 1, 1, 3),
            new Entry(Material.COOKED_BEEF, 6, 12, 8),
            new Entry(Material.OAK_SAPLING, 2, 4, 5),
            new Entry(Material.BONE_MEAL, 6, 12, 6),
            new Entry(Material.NAME_TAG, 1, 1, 2),
            new Entry(Material.SADDLE, 1, 1, 2)
    );

    static final List<Entry> DUNGEON = List.of(
            new Entry(Material.SADDLE, 1, 1, 3),
            new Entry(Material.IRON_INGOT, 1, 4, 10),
            new Entry(Material.BREAD, 1, 3, 10),
            new Entry(Material.WHEAT, 1, 4, 10),
            new Entry(Material.BUCKET, 1, 1, 4),
            new Entry(Material.REDSTONE, 1, 4, 6),
            new Entry(Material.COAL, 1, 4, 8),
            new Entry(Material.GOLD_INGOT, 1, 3, 5),
            new Entry(Material.BONE, 1, 4, 8),
            new Entry(Material.STRING, 1, 4, 8),
            new Entry(Material.GUNPOWDER, 1, 4, 8),
            new Entry(Material.NAME_TAG, 1, 1, 3),
            new Entry(Material.GOLDEN_APPLE, 1, 1, 2),
            new Entry(Material.DIAMOND, 1, 2, 2),
            new Entry(Material.BOOK, 1, 2, 3)
    );

    static final List<Entry> VILLAGE = List.of(
            new Entry(Material.BREAD, 2, 6, 10),
            new Entry(Material.WHEAT, 3, 8, 8),
            new Entry(Material.CARROT, 2, 6, 8),
            new Entry(Material.POTATO, 2, 6, 8),
            new Entry(Material.BEETROOT_SEEDS, 2, 6, 6),
            new Entry(Material.APPLE, 1, 3, 6),
            new Entry(Material.EMERALD, 1, 3, 4),
            new Entry(Material.OAK_SAPLING, 1, 2, 5),
            new Entry(Material.HAY_BLOCK, 1, 2, 3),
            new Entry(Material.IRON_INGOT, 1, 2, 3)
    );

    static final List<Entry> AIRDROP = List.of(
            new Entry(Material.DIAMOND, 1, 3, 6),
            new Entry(Material.IRON_INGOT, 4, 10, 10),
            new Entry(Material.GOLD_INGOT, 3, 8, 8),
            new Entry(Material.EMERALD, 2, 6, 6),
            new Entry(Material.GOLDEN_APPLE, 1, 2, 4),
            new Entry(Material.ENDER_PEARL, 2, 4, 4),
            new Entry(Material.EXPERIENCE_BOTTLE, 4, 12, 8),
            new Entry(Material.COOKED_BEEF, 8, 16, 8),
            new Entry(Material.LAVA_BUCKET, 1, 1, 3),
            new Entry(Material.WATER_BUCKET, 1, 1, 3),
            new Entry(Material.OBSIDIAN, 4, 8, 4),
            new Entry(Material.SADDLE, 1, 1, 2),
            new Entry(Material.NAME_TAG, 1, 1, 2),
            new Entry(Material.TNT, 2, 4, 3),
            new Entry(Material.ARROW, 16, 32, 4),
            new Entry(Material.BOW, 1, 1, 2),
            new Entry(Material.IRON_PICKAXE, 1, 1, 2),
            new Entry(Material.SHIELD, 1, 1, 2),
            new Entry(Material.BONE_MEAL, 8, 16, 6),
            new Entry(Material.OAK_SAPLING, 2, 4, 5),
            new Entry(Material.SAND, 8, 16, 4),
            new Entry(Material.COBBLESTONE, 32, 64, 8),
            new Entry(Material.ICE, 2, 4, 3)
    );

    static final List<Entry> NETHER = List.of(
            new Entry(Material.COOKED_PORKCHOP, 3, 8, 9),
            new Entry(Material.GOLD_INGOT, 2, 6, 8),
            new Entry(Material.GOLD_NUGGET, 6, 16, 6),
            new Entry(Material.QUARTZ, 4, 12, 8),
            new Entry(Material.GLOWSTONE_DUST, 3, 8, 7),
            new Entry(Material.NETHER_WART, 2, 6, 7),
            new Entry(Material.SOUL_SAND, 4, 10, 5),
            new Entry(Material.OBSIDIAN, 2, 6, 5),
            new Entry(Material.BLAZE_ROD, 1, 3, 3),
            new Entry(Material.MAGMA_CREAM, 1, 3, 3),
            new Entry(Material.FIRE_CHARGE, 2, 5, 4),
            new Entry(Material.FLINT_AND_STEEL, 1, 1, 3),
            new Entry(Material.GOLDEN_CARROT, 2, 6, 4),
            new Entry(Material.ENDER_PEARL, 1, 3, 3),
            new Entry(Material.DIAMOND, 1, 2, 2),
            new Entry(Material.ANCIENT_DEBRIS, 1, 2, 1),
            new Entry(Material.NETHERITE_SCRAP, 1, 1, 1),
            new Entry(Material.WATER_BUCKET, 1, 1, 2),
            new Entry(Material.IRON_INGOT, 2, 5, 6),
            new Entry(Material.NETHERRACK, 16, 32, 5)
    );

    private Loot() {
    }

    static void fill(Inventory inv, Random rnd, List<Entry> table, int stacks) {
        for (int i = 0; i < stacks; i++) {
            Entry e = pick(rnd, table);
            int amount = e.min() + rnd.nextInt(e.max() - e.min() + 1);
            int slot = rnd.nextInt(inv.getSize());
            for (int tries = 0; tries < 6 && inv.getItem(slot) != null; tries++) {
                slot = rnd.nextInt(inv.getSize());
            }
            inv.setItem(slot, new ItemStack(e.material(), amount));
        }
    }

    private static Entry pick(Random rnd, List<Entry> table) {
        int total = 0;
        for (Entry e : table) {
            total += e.weight();
        }
        int roll = rnd.nextInt(total);
        for (Entry e : table) {
            roll -= e.weight();
            if (roll < 0) {
                return e;
            }
        }
        return table.get(0);
    }
}
