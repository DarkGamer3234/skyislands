package dev.skyislands;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Directional;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Loot drops: every so often a crate island is announced ("inbound"), a light beam marks the spot,
 * and after a short warning it lands near a random player. Several tiers and themed crates.
 */
public final class AirdropManager {

    public enum Tier {
        SUPPLY("Supply drop", NamedTextColor.AQUA, 0x30D5C8, 6, 9),
        RARE("Rare drop", NamedTextColor.GOLD, 0xFFB400, 8, 11),
        LEGENDARY("LEGENDARY drop", NamedTextColor.LIGHT_PURPLE, 0xC84BFF, 10, 13),
        FARMER("Farmer's crate", NamedTextColor.GREEN, 0x34C759, 7, 10),
        MINER("Miner's crate", NamedTextColor.GRAY, 0xB0B0B0, 7, 10);

        final String title;
        final NamedTextColor color;
        final int rgb;
        final int minStacks;
        final int maxStacks;

        Tier(String title, NamedTextColor color, int rgb, int minStacks, int maxStacks) {
            this.title = title;
            this.color = color;
            this.rgb = rgb;
            this.minStacks = minStacks;
            this.maxStacks = maxStacks;
        }

        List<Loot.Entry> table() {
            return switch (this) {
                case SUPPLY -> Loot.AIRDROP;
                case RARE -> Loot.RARE;
                case LEGENDARY -> Loot.LEGENDARY;
                case FARMER -> Loot.FARMER;
                case MINER -> Loot.MINER;
            };
        }
    }

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final Random random = new Random();

    private BossBar bar;
    private NamespacedKey offKey;
    private int totalSeconds = 1200;
    private int secondsToNext = 1200;
    private int landingIn = -1;
    private int landingTotal = 1;
    private Tier landingTier;
    private final Set<UUID> viewing = new HashSet<>();

    public AirdropManager(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    /** Starts the drop schedule and the (optional) boss bar countdown. */
    public void start() {
        if (!plugin.getConfig().getBoolean("airdrops.enabled", true)) {
            return;
        }
        offKey = new NamespacedKey(plugin, "bossbar_off");
        totalSeconds = (int) Math.max(1L, plugin.getConfig().getLong("airdrops.interval-minutes", 20L)) * 60;
        secondsToNext = totalSeconds;
        bar = BossBar.bossBar(Component.text(""), 1.0f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void shutdown() {
        if (bar == null) {
            return;
        }
        for (UUID id : viewing) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.hideBossBar(bar);
            }
        }
        viewing.clear();
    }

    private void tick() {
        if (manager.isStarted()) {
            if (landingIn >= 0) {
                landingIn--;
            } else {
                secondsToNext--;
                if (secondsToNext <= 0) {
                    secondsToNext = totalSeconds;
                    Player p = randomSurvivalPlayer();
                    if (p != null) {
                        drop(p, null);
                    }
                }
            }
        }
        updateBar();
    }

    private static String clock(int seconds) {
        return (seconds / 60) + ":" + String.format("%02d", seconds % 60);
    }

    private static BossBar.Color barColor(Tier t) {
        return switch (t) {
            case SUPPLY -> BossBar.Color.BLUE;
            case RARE -> BossBar.Color.YELLOW;
            case LEGENDARY -> BossBar.Color.PURPLE;
            case FARMER -> BossBar.Color.GREEN;
            case MINER -> BossBar.Color.WHITE;
        };
    }

    private boolean prefersOff(Player p) {
        return p.getPersistentDataContainer().has(offKey, PersistentDataType.BYTE);
    }

    /** Refreshes the bar text and shows/hides it for each player according to their preference. */
    private void updateBar() {
        boolean show = plugin.getConfig().getBoolean("airdrops.bossbar", true) && manager.isStarted();
        if (show) {
            if (landingIn >= 0 && landingTier != null) {
                bar.name(Component.text(landingTier.title + " landing in " + landingIn + "s - look for the beam!",
                        landingTier.color));
                bar.progress(Math.max(0f, Math.min(1f, landingIn / (float) Math.max(1, landingTotal))));
                bar.color(barColor(landingTier));
            } else {
                bar.name(Component.text("Next loot drop in " + clock(secondsToNext), NamedTextColor.GOLD));
                bar.progress(Math.max(0f, Math.min(1f, secondsToNext / (float) Math.max(1, totalSeconds))));
                bar.color(secondsToNext > 120 ? BossBar.Color.GREEN
                        : (secondsToNext > 30 ? BossBar.Color.YELLOW : BossBar.Color.RED));
            }
        }
        viewing.removeIf(id -> Bukkit.getPlayer(id) == null);
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean want = show && !prefersOff(p);
            if (want && viewing.add(p.getUniqueId())) {
                p.showBossBar(bar);
            } else if (!want && viewing.remove(p.getUniqueId())) {
                p.hideBossBar(bar);
            }
        }
    }

    /** Per-player on/off switch for the countdown bar (remembered across logins). */
    public void toggleBossBar(Player p) {
        if (bar == null || !plugin.getConfig().getBoolean("airdrops.bossbar", true)) {
            plugin.msg(p, "<red>The loot drop timer is turned off on this server.");
            return;
        }
        if (prefersOff(p)) {
            p.getPersistentDataContainer().remove(offKey);
            plugin.msg(p, "<green>Loot drop timer shown.");
        } else {
            p.getPersistentDataContainer().set(offKey, PersistentDataType.BYTE, (byte) 1);
            plugin.msg(p, "<yellow>Loot drop timer hidden. Use /island bossbar to show it again.");
        }
        updateBar();
    }

    private Player randomSurvivalPlayer() {
        List<Player> candidates = new ArrayList<>();
        for (Player p : manager.world().getPlayers()) {
            if (p.getGameMode() == GameMode.SURVIVAL) {
                candidates.add(p);
            }
        }
        return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
    }

    /** Finds a free spot 40-90 blocks from the player that isn't inside a player island, or null. */
    static Location findSite(IslandManager manager, Random random, Player near, int minDist, int maxDist) {
        World w = manager.world();
        Location base = near.getLocation();
        for (int attempt = 0; attempt < 8; attempt++) {
            double ang = random.nextDouble() * Math.PI * 2;
            int dist = minDist + random.nextInt(Math.max(1, maxDist - minDist));
            int x = (int) (base.getX() + Math.cos(ang) * dist);
            int z = (int) (base.getZ() + Math.sin(ang) * dist);
            int y = (int) base.getY() + random.nextInt(30) - 10;
            y = Math.max(w.getMinHeight() + 30, Math.min(w.getMaxHeight() - 50, y));
            Location l = new Location(w, x, y, z);
            if (manager.islandAt(l) == null) {
                return l;
            }
        }
        return null;
    }

    /** Draws a coloured beam over a spot that players can see from far away. */
    static void beam(World w, int x, int y, int z, int rgb, boolean force) {
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(rgb), 2.0f);
        for (int i = 2; i < 60; i += 3) {
            Location l = new Location(w, x + 0.5, y + i, z + 0.5);
            w.spawnParticle(Particle.DUST, l, 1, 0.05, 0.3, 0.05, 0.0, dust, force);
            if (i % 9 == 2) {
                w.spawnParticle(Particle.END_ROD, l, 1, 0.05, 0.3, 0.05, 0.0, null, force);
            }
        }
    }

    private Tier randomTier() {
        FileConfiguration c = plugin.getConfig();
        int[] weights = {
                c.getInt("airdrops.weights.supply", 55), c.getInt("airdrops.weights.rare", 25),
                c.getInt("airdrops.weights.legendary", 5), c.getInt("airdrops.weights.farmer", 8),
                c.getInt("airdrops.weights.miner", 7)};
        int total = 0;
        for (int wgt : weights) {
            total += Math.max(0, wgt);
        }
        if (total <= 0) {
            return Tier.SUPPLY;
        }
        int roll = random.nextInt(total);
        Tier[] tiers = Tier.values();
        for (int i = 0; i < tiers.length; i++) {
            roll -= Math.max(0, weights[i]);
            if (roll < 0) {
                return tiers[i];
            }
        }
        return Tier.SUPPLY;
    }

    public boolean drop(Player near) {
        return drop(near, null);
    }

    /** Announces and lands a drop near the player. A null tier picks one at random. */
    public boolean drop(Player near, Tier tierOrNull) {
        Location site = findSite(manager, random, near, 40, 90);
        if (site == null) {
            return false;
        }
        Tier tier = tierOrNull != null ? tierOrNull : randomTier();
        World w = site.getWorld();
        int x = site.getBlockX();
        int y = site.getBlockY();
        int z = site.getBlockZ();
        int warn = Math.max(0, plugin.getConfig().getInt("airdrops.warning-seconds", 30));

        if (warn > 0) {
            landingIn = warn;
            landingTotal = warn;
            landingTier = tier;
            Bukkit.broadcast(Component.text(tier.title + " inbound near " + near.getName() + "! Landing in " + warn
                    + "s around " + (Math.round(x / 10.0) * 10) + ", " + (Math.round(z / 10.0) * 10)
                    + " - look for the beam.", tier.color));
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.0f, 0.7f);
            }
            new BukkitRunnable() {
                int t = 0;

                @Override
                public void run() {
                    if (t >= warn * 20) {
                        cancel();
                        return;
                    }
                    beam(w, x, y, z, tier.rgb, true);
                    t += 10;
                }
            }.runTaskTimer(plugin, 0L, 10L);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> land(w, x, y, z, tier, near.getName()), warn * 20L);
        return true;
    }

    private void land(World w, int cx, int cy, int cz, Tier tier, String nearName) {
        IslandShaper.Shape shape = IslandShaper.build(w, random, cx, cy, cz, 3, 3, palette(tier));
        IslandShaper.put(w, cx, cy, cz, tier == Tier.FARMER ? Material.GRASS_BLOCK : Material.COBBLESTONE);

        Block chestBlock = w.getBlockAt(cx, cy + 1, cz);
        chestBlock.setType(Material.CHEST, false);
        if (chestBlock.getBlockData() instanceof Directional d) {
            d.setFacing(BlockFace.NORTH);
            chestBlock.setBlockData(d, false);
        }
        if (chestBlock.getState() instanceof Chest chest) {
            int stacks = tier.minStacks + random.nextInt(tier.maxStacks - tier.minStacks + 1);
            Loot.fill(chest.getBlockInventory(), random, tier.table(), stacks);
        }

        if (tier == Tier.LEGENDARY && plugin.getConfig().getBoolean("airdrops.guards", true)) {
            EntityType[] guards = {EntityType.PILLAGER, EntityType.PILLAGER, EntityType.VINDICATOR};
            for (EntityType guard : guards) {
                IslandShaper.Spot s = shape.take(random, 0.3, 0.9);
                if (s != null) {
                    w.spawnEntity(new Location(w, s.x() + 0.5, s.y() + 1, s.z() + 0.5), guard);
                }
            }
        }

        Location l = new Location(w, cx + 0.5, cy + 2, cz + 0.5);
        Firework fw = w.spawn(l, Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR)
                .withColor(Color.fromRGB(tier.rgb), Color.WHITE).withFade(Color.fromRGB(tier.rgb)).trail(true).build());
        fw.setFireworkMeta(meta);
        fw.detonate();

        Bukkit.broadcast(Component.text(tier.title + " has landed near " + nearName + "! Coordinates: "
                + cx + ", " + cy + ", " + cz, tier.color));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.0f, 1.2f);
        }

        // Beam for 5 minutes, or until the chest is gone.
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t > 6000 || w.getBlockAt(cx, cy + 1, cz).getType() != Material.CHEST) {
                    cancel();
                    return;
                }
                beam(w, cx, cy, cz, tier.rgb, true);
                t += 10;
            }
        }.runTaskTimer(plugin, 10L, 10L);
    }

    private static IslandShaper.Palette palette(Tier tier) {
        return switch (tier) {
            case SUPPLY -> (layer, depth, f, rnd) -> layer == 0
                    ? (rnd.nextInt(3) == 0 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE) : Material.STONE;
            case RARE -> (layer, depth, f, rnd) -> layer == 0
                    ? (rnd.nextInt(3) == 0 ? Material.MOSSY_STONE_BRICKS : Material.STONE_BRICKS) : Material.STONE;
            case LEGENDARY -> (layer, depth, f, rnd) -> {
                if (layer == 0) {
                    return Material.AMETHYST_BLOCK;
                }
                return rnd.nextInt(3) == 0 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN;
            };
            case FARMER -> (layer, depth, f, rnd) -> layer == 0 ? Material.GRASS_BLOCK
                    : (layer <= 2 ? Material.DIRT : Material.STONE);
            case MINER -> (layer, depth, f, rnd) -> {
                double roll = rnd.nextDouble();
                if (layer > 0 && roll < 0.12) return Material.COAL_ORE;
                if (layer > 0 && roll < 0.20) return Material.IRON_ORE;
                if (layer > 0 && roll < 0.24) return Material.GOLD_ORE;
                if (layer > 0 && roll < 0.26) return Material.DIAMOND_ORE;
                return Material.STONE;
            };
        };
    }
}
