package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Directional;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class IslandManager {

    private final SkyIslandsPlugin plugin;
    private final World world;
    private World nether;
    private final File dataFile;

    private final Map<UUID, Island> byOwner = new LinkedHashMap<>();
    private final Map<UUID, UUID> memberToOwner = new HashMap<>();
    private final Map<Long, Island> byCell = new HashMap<>();
    private final Deque<int[]> freeCenters = new ArrayDeque<>();
    private int nextIndex;
    private int colorIndex;
    private boolean started;
    private final Set<UUID> lobbyPlayers = new HashSet<>();
    private final Set<UUID> netherSeen = new HashSet<>();

    private int spacing = 200;
    private int radius = 25;
    private int height = 100;

    public IslandManager(SkyIslandsPlugin plugin, World world) {
        this.plugin = plugin;
        this.world = world;
        this.dataFile = new File(plugin.getDataFolder(), "data.yml");
    }

    // ------------------------------------------------------------------ config / persistence

    public void readConfig() {
        FileConfiguration c = plugin.getConfig();
        radius = Math.max(8, c.getInt("island-radius", 25));
        spacing = Math.max(64, c.getInt("island-spacing", 200));
        height = c.getInt("island-height", 100);
        if (spacing < radius * 2 + 8) {
            spacing = radius * 2 + 8;
            plugin.getLogger().warning("island-spacing was too small for island-radius; using " + spacing);
        }
    }

    public void load() {
        readConfig();
        byOwner.clear();
        memberToOwner.clear();
        byCell.clear();
        freeCenters.clear();
        lobbyPlayers.clear();
        netherSeen.clear();

        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        nextIndex = y.getInt("next-index", 0);
        colorIndex = y.getInt("color-index", 0);
        for (String s : y.getStringList("free-cells")) {
            String[] p = s.split(",");
            if (p.length == 2) {
                try {
                    freeCenters.add(new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())});
                } catch (NumberFormatException ignored) {
                    // skip bad entry
                }
            }
        }
        ConfigurationSection sec = y.getConfigurationSection("islands");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(key);
                if (s == null) {
                    continue;
                }
                UUID owner;
                try {
                    owner = UUID.fromString(key);
                } catch (IllegalArgumentException e) {
                    continue;
                }
                Island is = new Island(owner, s.getString("owner-name", "?"),
                        s.getInt("center-x"), s.getInt("center-z"), s.getInt("color", 0xFFFFFF));
                is.homeX = s.getDouble("home.x");
                is.homeY = s.getDouble("home.y");
                is.homeZ = s.getDouble("home.z");
                is.homeYaw = (float) s.getDouble("home.yaw");
                is.level = s.getInt("level");
                for (String m : s.getStringList("members")) {
                    try {
                        is.members.add(UUID.fromString(m));
                    } catch (IllegalArgumentException ignored) {
                        // skip
                    }
                }
                register(is);
            }
        }
        started = y.getBoolean("game-started", !byOwner.isEmpty());
        for (String u : y.getStringList("lobby-players")) {
            try {
                lobbyPlayers.add(UUID.fromString(u));
            } catch (IllegalArgumentException ignored) {
                // skip
            }
        }
        for (String u : y.getStringList("nether-seen")) {
            try {
                netherSeen.add(UUID.fromString(u));
            } catch (IllegalArgumentException ignored) {
                // skip
            }
        }
        world.setSpawnLocation(0, height + 1, 0);
        plugin.getLogger().info("Loaded " + byOwner.size() + " islands.");
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("next-index", nextIndex);
        y.set("color-index", colorIndex);
        y.set("game-started", started);
        y.set("lobby-players", lobbyPlayers.stream().map(UUID::toString).toList());
        y.set("nether-seen", netherSeen.stream().map(UUID::toString).toList());
        List<String> free = new ArrayList<>();
        for (int[] c : freeCenters) {
            free.add(c[0] + "," + c[1]);
        }
        y.set("free-cells", free);
        for (Island is : byOwner.values()) {
            String p = "islands." + is.owner;
            y.set(p + ".owner-name", is.ownerName);
            y.set(p + ".center-x", is.centerX);
            y.set(p + ".center-z", is.centerZ);
            y.set(p + ".color", is.color);
            y.set(p + ".home.x", is.homeX);
            y.set(p + ".home.y", is.homeY);
            y.set(p + ".home.z", is.homeZ);
            y.set(p + ".home.yaw", (double) is.homeYaw);
            y.set(p + ".level", is.level);
            List<String> members = new ArrayList<>();
            for (UUID u : is.members) {
                members.add(u.toString());
            }
            y.set(p + ".members", members);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save data.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ lookups

    public World world() {
        return world;
    }

    /** The void nether linked to the overworld by portals, or null if disabled. */
    public World nether() {
        return nether;
    }

    public void setNether(World nether) {
        this.nether = nether;
    }

    public boolean isSkyWorld(World w) {
        return w.equals(world) || (nether != null && w.equals(nether));
    }

    public int radius() {
        return radius;
    }

    public boolean isStarted() {
        return started;
    }

    public void setStarted(boolean value) {
        this.started = value;
        save();
    }

    public void addLobbyPlayer(UUID id) {
        if (lobbyPlayers.add(id)) {
            save();
        }
    }

    /** @return true if the player was waiting in the lobby. */
    public boolean removeLobbyPlayer(UUID id) {
        boolean removed = lobbyPlayers.remove(id);
        if (removed) {
            save();
        }
        return removed;
    }

    /** @return true the first time a player is marked as having seen the nether. */
    public boolean markNetherSeen(UUID id) {
        boolean added = netherSeen.add(id);
        if (added) {
            save();
        }
        return added;
    }

    public Collection<Island> all() {
        return byOwner.values();
    }

    public Island getIsland(UUID player) {
        UUID owner = memberToOwner.get(player);
        return owner == null ? null : byOwner.get(owner);
    }

    public Island findByName(String name) {
        Player online = plugin.getServer().getPlayerExact(name);
        if (online != null) {
            Island is = getIsland(online.getUniqueId());
            if (is != null) {
                return is;
            }
        }
        for (Island is : byOwner.values()) {
            if (is.ownerName.equalsIgnoreCase(name)) {
                return is;
            }
        }
        return null;
    }

    public Location homeOf(Island is) {
        return new Location(world, is.homeX, is.homeY, is.homeZ, is.homeYaw, 0f);
    }

    private int cellOf(int coord) {
        return Math.floorDiv(coord + spacing / 2, spacing);
    }

    private static long cellKey(int cellX, int cellZ) {
        return ((long) cellX << 32) ^ (cellZ & 0xffffffffL);
    }

    private long keyForCenter(int cx, int cz) {
        return cellKey(cellOf(cx), cellOf(cz));
    }

    private boolean contains(Island is, int x, int z) {
        return Math.abs(x - is.centerX) <= radius && Math.abs(z - is.centerZ) <= radius;
    }

    /** The island whose area contains this location, or null. */
    public Island islandAt(Location loc) {
        World w = loc.getWorld();
        if (w == null || !w.equals(world)) {
            return null;
        }
        int x = loc.getBlockX();
        int z = loc.getBlockZ();
        Island is = byCell.get(cellKey(cellOf(x), cellOf(z)));
        return is != null && contains(is, x, z) ? is : null;
    }

    /** Islands in the 3x3 cells around the location (for drawing borders). */
    public List<Island> islandsAround(Location loc) {
        List<Island> out = new ArrayList<>();
        int cx = cellOf(loc.getBlockX());
        int cz = cellOf(loc.getBlockZ());
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Island is = byCell.get(cellKey(cx + dx, cz + dz));
                if (is != null) {
                    out.add(is);
                }
            }
        }
        return out;
    }

    public boolean canBuild(Player p, Location loc) {
        World w = loc.getWorld();
        if (w == null || !w.equals(world)) {
            return true;
        }
        if (p.hasPermission("skyislands.bypass")) {
            return true;
        }
        Island is = islandAt(loc);
        // Between islands (wild islands, bridges) is free to build on; player islands are members-only.
        return is == null || is.isMember(p.getUniqueId());
    }

    /** True if the chunk starting at (minX, minZ) is near a player-island slot (used or not). */
    public boolean nearIslandSlot(int minX, int minZ) {
        int cx = cellOf(minX + 8) * spacing;
        int cz = cellOf(minZ + 8) * spacing;
        int pad = radius + 6;
        return minX + 15 >= cx - pad && minX <= cx + pad && minZ + 15 >= cz - pad && minZ <= cz + pad;
    }

    // ------------------------------------------------------------------ creation

    private void register(Island is) {
        byOwner.put(is.owner, is);
        memberToOwner.put(is.owner, is.owner);
        byCell.put(keyForCenter(is.centerX, is.centerZ), is);
        for (UUID m : is.members) {
            memberToOwner.put(m, is.owner);
        }
    }

    private int[] nextCenter() {
        int[] free = freeCenters.poll();
        if (free != null) {
            return free;
        }
        while (true) {
            int[] cell = spiral(nextIndex++);
            int cx = cell[0] * spacing;
            int cz = cell[1] * spacing;
            if (!byCell.containsKey(keyForCenter(cx, cz))) {
                return new int[]{cx, cz};
            }
        }
    }

    /** n-th cell of a square spiral starting at (0,0). */
    private static int[] spiral(int n) {
        int x = 0;
        int z = 0;
        int dx = 1;
        int dz = 0;
        int segLen = 1;
        int segPassed = 0;
        int turns = 0;
        for (int i = 0; i < n; i++) {
            x += dx;
            z += dz;
            segPassed++;
            if (segPassed == segLen) {
                segPassed = 0;
                int t = dx;
                dx = -dz;
                dz = t;
                turns++;
                if (turns % 2 == 0) {
                    segLen++;
                }
            }
        }
        return new int[]{x, z};
    }

    public Island createIsland(UUID uuid, String name) {
        int[] c = nextCenter();
        Island is = new Island(uuid, name, c[0], c[1], ColorUtil.fromIndex(colorIndex++));
        resetHome(is);
        register(is);
        build(is);
        save();
        return is;
    }

    private void resetHome(Island is) {
        is.homeX = is.centerX + 0.5;
        is.homeY = height + 1;
        is.homeZ = is.centerZ + 0.5;
        is.homeYaw = -90f; // face the chest (east)
    }

    private void set(int x, int y, int z, Material m) {
        world.getBlockAt(x, y, z).setType(m, false);
    }

    /** Classic starter island: grass/dirt blob, bedrock, tree and a chest of goodies. */
    private void build(Island is) {
        int cx = is.centerX;
        int cz = is.centerZ;
        int y = height;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                boolean corner = Math.abs(dx) == 3 && Math.abs(dz) == 3;
                if (!corner) {
                    set(cx + dx, y, cz + dz, Material.GRASS_BLOCK);
                    set(cx + dx, y - 1, cz + dz, Material.DIRT);
                }
                if (Math.abs(dx) <= 2 && Math.abs(dz) <= 2) {
                    set(cx + dx, y - 2, cz + dz, Material.DIRT);
                }
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    set(cx + dx, y - 3, cz + dz, Material.DIRT);
                }
            }
        }
        set(cx, y - 3, cz, Material.BEDROCK);

        Block chestBlock = world.getBlockAt(cx + 2, y + 1, cz);
        chestBlock.setType(Material.CHEST, false);
        if (chestBlock.getBlockData() instanceof Directional d) {
            d.setFacing(BlockFace.WEST);
            chestBlock.setBlockData(d, false);
        }
        if (chestBlock.getState() instanceof Chest chest) {
            chest.getBlockInventory().addItem(starterItems());
        }

        world.generateTree(new Location(world, cx - 2, y + 1, cz - 2), TreeType.TREE);
    }

    private static ItemStack[] starterItems() {
        return new ItemStack[]{
                new ItemStack(Material.LAVA_BUCKET),
                new ItemStack(Material.ICE, 2),
                new ItemStack(Material.OAK_SAPLING, 2),
                new ItemStack(Material.BONE_MEAL, 3),
                new ItemStack(Material.SAND, 4),
                new ItemStack(Material.SUGAR_CANE),
                new ItemStack(Material.CACTUS),
                new ItemStack(Material.MELON_SEEDS),
                new ItemStack(Material.PUMPKIN_SEEDS),
                new ItemStack(Material.BREAD, 8),
        };
    }

    // ------------------------------------------------------------------ members

    public void addMember(Island is, UUID uuid) {
        is.members.add(uuid);
        memberToOwner.put(uuid, is.owner);
        save();
    }

    public void removeMember(Island is, UUID uuid) {
        is.members.remove(uuid);
        memberToOwner.remove(uuid);
        save();
    }

    // ------------------------------------------------------------------ colour

    public void applyColor(Player p, Island is) {
        Component name = Component.text(p.getName(), TextColor.color(is.color));
        p.playerListName(name);
        p.displayName(name);
    }

    public void applyColorToAll(Island is) {
        Player owner = plugin.getServer().getPlayer(is.owner);
        if (owner != null) {
            applyColor(owner, is);
        }
        for (UUID m : is.members) {
            Player mp = plugin.getServer().getPlayer(m);
            if (mp != null) {
                applyColor(mp, is);
            }
        }
    }

    // ------------------------------------------------------------------ wiping / reset / delete

    private void clearArea(Island is, Runnable done) {
        // Remove non-player entities (items, mobs, frames...) first.
        double halfH = (world.getMaxHeight() - world.getMinHeight()) / 2.0;
        Location mid = new Location(world, is.centerX + 0.5, world.getMinHeight() + halfH, is.centerZ + 0.5);
        for (Entity e : world.getNearbyEntities(mid, radius + 1, halfH, radius + 1)) {
            if (!(e instanceof Player)) {
                e.remove();
            }
        }
        final int minY = world.getMinHeight();
        final int maxY = world.getMaxHeight() - 1;
        final int perTick = Math.max(1, plugin.getConfig().getInt("clear-layers-per-tick", 6));
        new BukkitRunnable() {
            int y = maxY;

            @Override
            public void run() {
                for (int i = 0; i < perTick && y >= minY; i++, y--) {
                    for (int x = is.centerX - radius; x <= is.centerX + radius; x++) {
                        for (int z = is.centerZ - radius; z <= is.centerZ + radius; z++) {
                            Block b = world.getBlockAt(x, y, z);
                            if (!b.getType().isAir()) {
                                b.setType(Material.AIR, false);
                            }
                        }
                    }
                }
                if (y < minY) {
                    cancel();
                    done.run();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Sends any non-member standing on the island back to their own island. */
    private void evictVisitors(Island is) {
        for (Player p : world.getPlayers()) {
            if (is.isMember(p.getUniqueId()) || islandAt(p.getLocation()) != is) {
                continue;
            }
            Island own = getIsland(p.getUniqueId());
            p.teleportAsync(own != null ? homeOf(own) : world.getSpawnLocation());
        }
    }

    /** Removes an island entirely and frees its slot for reuse once wiped. */
    public void deleteIsland(Island is) {
        is.resetting = true;
        evictVisitors(is);
        byOwner.remove(is.owner);
        memberToOwner.remove(is.owner);
        for (UUID m : is.members) {
            memberToOwner.remove(m);
        }
        byCell.remove(keyForCenter(is.centerX, is.centerZ));
        save();
        clearArea(is, () -> {
            freeCenters.add(new int[]{is.centerX, is.centerZ});
            save();
        });
    }

    // ------------------------------------------------------------------ level

    public int calculateLevel(Island is) {
        FileConfiguration c = plugin.getConfig();
        int def = c.getInt("level.default-block-value", 1);
        int divisor = Math.max(1, c.getInt("level.divisor", 100));
        Map<Material, Integer> values = new HashMap<>();
        ConfigurationSection vs = c.getConfigurationSection("level.block-values");
        if (vs != null) {
            for (String k : vs.getKeys(false)) {
                Material m = Material.matchMaterial(k);
                if (m != null) {
                    values.put(m, vs.getInt(k));
                }
            }
        }

        int minX = is.centerX - radius;
        int maxX = is.centerX + radius;
        int minZ = is.centerZ - radius;
        int maxZ = is.centerZ + radius;
        int minY = world.getMinHeight();
        long points = 0;

        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
                ChunkSnapshot snap = world.getChunkAt(chunkX, chunkZ).getChunkSnapshot(true, false, false);
                for (int lx = 0; lx < 16; lx++) {
                    int x = (chunkX << 4) + lx;
                    if (x < minX || x > maxX) {
                        continue;
                    }
                    for (int lz = 0; lz < 16; lz++) {
                        int z = (chunkZ << 4) + lz;
                        if (z < minZ || z > maxZ) {
                            continue;
                        }
                        int top = snap.getHighestBlockYAt(lx, lz);
                        for (int y = minY; y <= top; y++) {
                            Material m = snap.getBlockType(lx, y, lz);
                            if (m.isAir()) {
                                continue;
                            }
                            points += values.getOrDefault(m, def);
                        }
                    }
                }
            }
        }
        is.level = (int) (points / divisor);
        save();
        return is.level;
    }
}
