package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Easy cinematics: record your own flight (or place keyframes), save it, play it back to anyone.
 * Special names: "lobby" loops in the lobby, "intro" replaces the built-in start animation.
 */
public final class CinematicManager {

    private static final class Session {
        final Cinematic data;
        final boolean recording;
        int tick;
        BukkitRunnable task;

        Session(Cinematic data, boolean recording) {
            this.data = data;
            this.recording = recording;
        }
    }

    private final SkyIslandsPlugin plugin;
    private final File dir;
    private final Map<String, Cinematic> cinematics = new TreeMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Playback> playbacks = new HashMap<>();

    public CinematicManager(SkyIslandsPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "cinematics");
    }

    public void load() {
        cinematics.clear();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (File f : files) {
            Cinematic c = Cinematic.load(f);
            if (c != null) {
                cinematics.put(c.name, c);
            }
        }
    }

    public void shutdown() {
        for (Playback pb : new ArrayList<>(playbacks.values())) {
            pb.finish();
        }
        for (Session s : sessions.values()) {
            if (s.task != null) {
                s.task.cancel();
            }
        }
        sessions.clear();
    }

    public Cinematic get(String name) {
        return cinematics.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<String> names() {
        return cinematics.keySet();
    }

    public boolean delete(String name) {
        Cinematic c = cinematics.remove(name.toLowerCase(Locale.ROOT));
        if (c == null) {
            return false;
        }
        new File(dir, c.name + ".yml").delete();
        return true;
    }

    public boolean isPlaying(Player p) {
        return playbacks.containsKey(p.getUniqueId());
    }

    private static String clean(String raw) {
        String n = raw.toLowerCase(Locale.ROOT);
        return n.matches("[a-z0-9_-]{1,32}") ? n : null;
    }

    // ------------------------------------------------------------------ building

    private void endSession(UUID id) {
        Session old = sessions.remove(id);
        if (old != null && old.task != null) {
            old.task.cancel();
        }
    }

    public void beginKeyframes(Player p, String raw) {
        String name = clean(raw);
        if (name == null) {
            plugin.msg(p, "<red>Names can use a-z, 0-9, _ and - (max 32).");
            return;
        }
        endSession(p.getUniqueId());
        sessions.put(p.getUniqueId(), new Session(new Cinematic(name, p.getWorld().getName()), false));
        plugin.msg(p, "<green>Keyframe session <white><name></white> started. Fly to a spot and run "
                + "<white>/skyadmin cine add [seconds]</white>, then <white>/skyadmin cine save</white>.",
                Placeholder.unparsed("name", name));
    }

    public void beginRecording(Player p, String raw) {
        String name = clean(raw);
        if (name == null) {
            plugin.msg(p, "<red>Names can use a-z, 0-9, _ and - (max 32).");
            return;
        }
        endSession(p.getUniqueId());
        final UUID id = p.getUniqueId();
        final Session s = new Session(new Cinematic(name, p.getWorld().getName()), true);
        sessions.put(id, s);
        s.task = new BukkitRunnable() {
            @Override
            public void run() {
                Player pl = Bukkit.getPlayer(id);
                if (pl == null || sessions.get(id) != s) {
                    cancel();
                    return;
                }
                s.data.addFrame(s.tick, pl.getLocation());
                s.tick += 2;
                pl.sendActionBar(Component.text("● REC " + (s.tick / 20) + "s  (/skyadmin cine save)",
                        NamedTextColor.RED));
            }
        };
        s.task.runTaskTimer(plugin, 0L, 2L);
        plugin.msg(p, "<red>Recording <white><name></white>.</red> Fly your path (creative flight or spectator "
                + "works great), then run <white>/skyadmin cine save</white>.", Placeholder.unparsed("name", name));
    }

    public void addKeyframe(Player p, double seconds) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || s.recording) {
            plugin.msg(p, "<red>Start a keyframe session first: /skyadmin cine new [name]");
            return;
        }
        int tick = s.data.frames.isEmpty() ? 0 : s.data.length() + (int) Math.round(Math.max(0.1, seconds) * 20);
        s.data.addFrame(tick, p.getLocation());
        plugin.msg(p, "<green>Keyframe " + s.data.frames.size() + " added at "
                + String.format(Locale.ROOT, "%.1f", tick / 20.0) + "s.");
    }

    public void undo(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || s.recording || s.data.frames.isEmpty()) {
            plugin.msg(p, "<red>Nothing to undo.");
            return;
        }
        s.data.frames.remove(s.data.frames.size() - 1);
        plugin.msg(p, "<yellow>Removed the last keyframe.");
    }

    public void cancel(Player p) {
        if (sessions.containsKey(p.getUniqueId())) {
            endSession(p.getUniqueId());
            plugin.msg(p, "<yellow>Cancelled.");
        } else {
            plugin.msg(p, "<red>You have no cinematic in progress.");
        }
    }

    public void save(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null) {
            plugin.msg(p, "<red>You have no cinematic in progress.");
            return;
        }
        if (s.data.frames.size() < 2) {
            plugin.msg(p, "<red>You need at least 2 frames.");
            return;
        }
        endSession(p.getUniqueId());
        try {
            s.data.save(dir);
        } catch (IOException e) {
            plugin.msg(p, "<red>Couldn't save: " + e.getMessage());
            return;
        }
        cinematics.put(s.data.name, s.data);
        plugin.msg(p, "<green>Saved <white><name></white> (" + String.format(Locale.ROOT, "%.1f", s.data.length() / 20.0)
                + "s, " + s.data.frames.size() + " frames). Play it with <white>/skyadmin cine play <name></white>.",
                Placeholder.unparsed("name", s.data.name));
    }

    // ------------------------------------------------------------------ playback

    /** Plays a cinematic to the given players (they're put in spectator while it runs). */
    public void play(Cinematic c, Collection<Player> targets, boolean restore, Runnable onEnd) {
        World w = Bukkit.getWorld(c.worldName);
        if (w == null || c.frames.isEmpty() || targets.isEmpty()) {
            if (onEnd != null) {
                onEnd.run();
            }
            return;
        }
        List<Player> list = new ArrayList<>(targets);
        for (Player p : list) {
            stopPlayback(p);
        }
        new Playback(c, w, list, restore, onEnd).runTaskTimer(plugin, 1L, 1L);
    }

    public void stopPlayback(Player p) {
        Playback pb = playbacks.get(p.getUniqueId());
        if (pb != null) {
            pb.finish();
        }
    }

    public void stopAll() {
        for (Playback pb : new ArrayList<>(playbacks.values())) {
            pb.finish();
        }
    }

    public void info(CommandSender to, Cinematic c) {
        plugin.msg(to, "<gold><name></gold>: " + String.format(Locale.ROOT, "%.1f", c.length() / 20.0)
                + "s, " + c.frames.size() + " frames, world <white><world></white>",
                Placeholder.unparsed("name", c.name), Placeholder.unparsed("world", c.worldName));
    }

    private final class Playback extends BukkitRunnable {
        private final Cinematic c;
        private final World world;
        private final Runnable onEnd;
        private final boolean restore;
        private final List<UUID> ids = new ArrayList<>();
        private final Map<UUID, GameMode> modes = new HashMap<>();
        private final Map<UUID, Location> origins = new HashMap<>();
        private int tick;
        private boolean finished;

        Playback(Cinematic c, World world, List<Player> players, boolean restore, Runnable onEnd) {
            this.c = c;
            this.world = world;
            this.restore = restore;
            this.onEnd = onEnd;
            for (Player p : players) {
                UUID id = p.getUniqueId();
                ids.add(id);
                modes.put(id, p.getGameMode());
                origins.put(id, p.getLocation());
                playbacks.put(id, this);
                p.setGameMode(GameMode.SPECTATOR);
            }
        }

        @Override
        public void run() {
            if (tick > c.length()) {
                finish();
                return;
            }
            Location l = c.at(world, tick);
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline()) {
                    p.teleport(l);
                }
            }
            tick++;
        }

        void finish() {
            if (finished) {
                return;
            }
            finished = true;
            cancel();
            for (UUID id : ids) {
                playbacks.remove(id, this);
                Player p = Bukkit.getPlayer(id);
                if (p == null) {
                    continue;
                }
                if (restore) {
                    p.setGameMode(modes.get(id));
                    p.teleport(origins.get(id));
                }
            }
            if (onEnd != null) {
                onEnd.run();
            }
        }
    }
}
