package dev.skyislands;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Logs player movement (sampled) and every block broken/placed to CSV files, and keeps
 * running stats (distance walked, blocks broken by type) for /skyadmin stats.
 *
 * Files: plugins/SkyIslands/tracking/movement.csv, blocks.csv and stats.yml
 */
public final class TrackingManager implements Listener {

    private static final class PlayerStats {
        String name = "?";
        double distance;
        long placed;
        final Map<String, Integer> broken = new HashMap<>();

        long brokenTotal() {
            long total = 0;
            for (int v : broken.values()) {
                total += v;
            }
            return total;
        }
    }

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final File dir;
    private final Path movementFile;
    private final Path blocksFile;
    private final File statsFile;

    private final Queue<String> movementQueue = new ConcurrentLinkedQueue<>();
    private final Queue<String> blockQueue = new ConcurrentLinkedQueue<>();
    private final Map<UUID, Location> lastLogged = new HashMap<>();
    private final Map<UUID, PlayerStats> stats = new HashMap<>();

    public TrackingManager(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.dir = new File(plugin.getDataFolder(), "tracking");
        this.movementFile = new File(dir, "movement.csv").toPath();
        this.blocksFile = new File(dir, "blocks.csv").toPath();
        this.statsFile = new File(dir, "stats.yml");
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("tracking.enabled", true) && manager.isStarted();
    }

    public void start() {
        dir.mkdirs();
        loadStats();
        FileConfiguration c = plugin.getConfig();
        long interval = Math.max(20L, c.getLong("tracking.movement-interval-ticks", 100L));

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::sampleMovement, interval, interval);
        plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::flush, 200L, 200L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::saveStats, 6000L, 6000L);
    }

    public void shutdown() {
        flush();
        saveStats();
    }

    private PlayerStats statsOf(Player p) {
        PlayerStats s = stats.computeIfAbsent(p.getUniqueId(), k -> new PlayerStats());
        s.name = p.getName();
        return s;
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null || !enabled()) {
            return;
        }
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.SPECTATOR || !from.getWorld().equals(to.getWorld())) {
            return;
        }
        double d = from.distance(to);
        if (d > 0 && d < 10) {
            statsOf(p).distance += d;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (!enabled()) {
            return;
        }
        Player p = e.getPlayer();
        String block = e.getBlock().getType().name();
        statsOf(p).broken.merge(block, 1, Integer::sum);
        queueBlock("BREAK", p, block, e.getBlock().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!enabled()) {
            return;
        }
        Player p = e.getPlayer();
        statsOf(p).placed++;
        if (plugin.getConfig().getBoolean("tracking.log-placed", true)) {
            queueBlock("PLACE", p, e.getBlock().getType().name(), e.getBlock().getLocation());
        }
    }

    private void queueBlock(String action, Player p, String block, Location l) {
        blockQueue.add(Instant.now() + "," + p.getName() + "," + p.getUniqueId() + "," + action + "," + block + ","
                + l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ());
    }

    // ------------------------------------------------------------------ movement sampling

    private void sampleMovement() {
        if (!enabled()) {
            return;
        }
        double minMove = plugin.getConfig().getDouble("tracking.min-move", 2.0);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            Location now = p.getLocation();
            Location last = lastLogged.get(p.getUniqueId());
            boolean sameWorld = last != null && last.getWorld().equals(now.getWorld());
            if (sameWorld && last.distance(now) < minMove) {
                continue;
            }
            lastLogged.put(p.getUniqueId(), now);
            movementQueue.add(Instant.now() + "," + p.getName() + "," + p.getUniqueId() + ","
                    + now.getWorld().getName() + "," + String.format(Locale.ROOT, "%.1f,%.1f,%.1f",
                    now.getX(), now.getY(), now.getZ()));
        }
    }

    // ------------------------------------------------------------------ files

    private synchronized void flush() {
        flushQueue(movementQueue, movementFile, "time,player,uuid,world,x,y,z");
        flushQueue(blockQueue, blocksFile, "time,player,uuid,action,block,world,x,y,z");
    }

    private void flushQueue(Queue<String> queue, Path file, String header) {
        if (queue.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (!Files.exists(file)) {
            sb.append(header).append('\n');
        }
        String line;
        while ((line = queue.poll()) != null) {
            sb.append(line).append('\n');
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write tracking file " + file.getFileName() + ": " + e.getMessage());
        }
    }

    private void loadStats() {
        stats.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(statsFile);
        ConfigurationSection players = y.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String key : players.getKeys(false)) {
            ConfigurationSection s = players.getConfigurationSection(key);
            if (s == null) {
                continue;
            }
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            PlayerStats ps = new PlayerStats();
            ps.name = s.getString("name", "?");
            ps.distance = s.getDouble("distance");
            ps.placed = s.getLong("placed");
            ConfigurationSection br = s.getConfigurationSection("broken");
            if (br != null) {
                for (String m : br.getKeys(false)) {
                    ps.broken.put(m, br.getInt(m));
                }
            }
            stats.put(id, ps);
        }
    }

    public void saveStats() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, PlayerStats> en : stats.entrySet()) {
            String base = "players." + en.getKey();
            PlayerStats s = en.getValue();
            y.set(base + ".name", s.name);
            y.set(base + ".distance", s.distance);
            y.set(base + ".placed", s.placed);
            for (Map.Entry<String, Integer> b : s.broken.entrySet()) {
                y.set(base + ".broken." + b.getKey(), b.getValue());
            }
        }
        try {
            dir.mkdirs();
            y.save(statsFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save stats: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ report

    public void report(CommandSender to, String playerName) {
        if (playerName == null) {
            plugin.msg(to, "<red>Usage: /skyadmin stats [player]");
            return;
        }
        PlayerStats found = null;
        for (PlayerStats s : stats.values()) {
            if (s.name.equalsIgnoreCase(playerName)) {
                found = s;
                break;
            }
        }
        if (found == null) {
            plugin.msg(to, "<red>No stats for that player yet.");
            return;
        }
        List<Map.Entry<String, Integer>> top = new ArrayList<>(found.broken.entrySet());
        top.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(top.get(i).getKey().toLowerCase(Locale.ROOT)).append(" x").append(top.get(i).getValue());
        }
        plugin.msg(to, "<gold>Stats for " + found.name + "</gold>");
        plugin.msg(to, "Distance travelled: <white>" + Math.round(found.distance) + "</white> blocks");
        plugin.msg(to, "Blocks broken: <white>" + found.brokenTotal() + "</white>   placed: <white>"
                + found.placed + "</white>");
        plugin.msg(to, "Most broken: <white>" + (sb.length() == 0 ? "nothing yet" : sb.toString()) + "</white>");
    }
}
