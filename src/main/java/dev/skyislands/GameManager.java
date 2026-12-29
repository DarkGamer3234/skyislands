package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.scheduler.BukkitRunnable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pre-game lobby (everyone in spectator watching a looping overworld/nether show),
 * the big start sequence, and the first-time nether intro.
 */
public final class GameManager {

    private static final int HYPE_TICKS = 160;
    private static final int COUNTDOWN_TICKS = 60;
    private static final int FLY_TICKS = 80;

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final CinematicManager cine;

    private boolean starting;
    private int lobbyTick;

    public GameManager(SkyIslandsPlugin plugin, IslandManager manager, CinematicManager cine) {
        this.plugin = plugin;
        this.manager = manager;
        this.cine = cine;
    }

    public boolean isStarting() {
        return starting;
    }

    /** Starts the always-running lobby ticker (it does nothing once the game has started). */
    public void begin() {
        new BukkitRunnable() {
            @Override
            public void run() {
                lobbyTick();
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // ------------------------------------------------------------------ helpers

    private Location center() {
        FileConfiguration c = plugin.getConfig();
        return new Location(manager.world(), c.getDouble("lobby.x", 0.5), c.getDouble("lobby.y", 230.0),
                c.getDouble("lobby.z", 0.5));
    }

    private static Location camera(Location c, double angle, double radius, double heightOff) {
        Location loc = new Location(c.getWorld(), c.getX() + Math.cos(angle) * radius, c.getY() + heightOff,
                c.getZ() + Math.sin(angle) * radius);
        lookAt(loc, c.clone().add(0, 2, 0));
        return loc;
    }

    private static void lookAt(Location from, Location target) {
        double dx = target.getX() - from.getX();
        double dy = target.getY() - from.getY();
        double dz = target.getZ() - from.getZ();
        from.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        from.setPitch((float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    private static double wrap(double d) {
        d = d % 360.0;
        if (d >= 180.0) {
            d -= 360.0;
        } else if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    private static double ease(double u) {
        return u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2;
    }

    private static void dust(World w, double x, double y, double z, int rgb, float size) {
        w.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(rgb), size));
    }

    private static void title(Player p, Component title, Component sub, int fadeIn, int stay, int fadeOut) {
        p.showTitle(Title.title(title, sub, Title.Times.times(
                Duration.ofMillis(fadeIn * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(fadeOut * 50L))));
    }

    private Island ensureIsland(Player p) {
        Island is = manager.getIsland(p.getUniqueId());
        if (is == null) {
            is = manager.createIsland(p.getUniqueId(), p.getName());
        } else if (manager.isDestroyed(is)) {
            // Saved island, but nothing is there (new or switched world): build it again.
            manager.rebuildStarter(is);
        }
        manager.applyColor(p, is);
        return is;
    }

    // ------------------------------------------------------------------ lobby

    public void enterLobby(Player p) {
        manager.addLobbyPlayer(p.getUniqueId());
        p.setGameMode(GameMode.SPECTATOR);
        p.teleportAsync(camera(center(), 0, 26, 6));
        plugin.msg(p, "<aqua>Welcome! The host will start the game soon. Sit back and enjoy the show.");
    }

    private void lobbyTick() {
        if (manager.isStarted() || starting) {
            return;
        }
        World w = manager.world();
        List<Player> viewers = w.getPlayers();
        if (viewers.isEmpty()) {
            return;
        }
        FileConfiguration cfg = plugin.getConfig();
        Location c = center();
        int sceneLen = Math.max(100, cfg.getInt("lobby.scene-seconds", 20) * 20);
        int scene = (lobbyTick / sceneLen) % 2;
        int tInScene = lobbyTick % sceneLen;

        if (tInScene == 0) {
            for (Player p : viewers) {
                announceScene(p, scene);
            }
        }
        if (scene == 0) {
            overworldScene(w, c, lobbyTick, viewers.size());
            if (tInScene % 60 == 0) {
                for (Player p : viewers) {
                    p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f,
                            0.8f + ThreadLocalRandom.current().nextFloat() * 0.8f);
                }
            }
        } else {
            netherScene(w, c, lobbyTick);
            if (tInScene % 100 == 20) {
                for (Player p : viewers) {
                    p.playSound(p.getLocation(), Sound.ENTITY_GHAST_AMBIENT, 0.8f, 0.6f);
                }
            }
            if (tInScene % 80 == 0) {
                for (Player p : viewers) {
                    p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_AMBIENT, 0.7f, 0.8f);
                }
            }
        }

        boolean lock = cfg.getBoolean("lobby.lock-camera", true);
        Cinematic lobbyCine = cine.get("lobby");
        for (Player p : viewers) {
            if (lock && p.getGameMode() == GameMode.SPECTATOR && !p.hasPermission("skyislands.admin")
                    && !cine.isPlaying(p)) {
                Location cam;
                if (lobbyCine != null && lobbyCine.length() > 0) {
                    cam = lobbyCine.at(w, lobbyTick % (lobbyCine.length() + 1));
                } else {
                    cam = camera(c, lobbyTick * 0.012, 26, 6 + Math.sin(lobbyTick * 0.01) * 3);
                }
                if (cam != null) {
                    p.teleport(cam);
                }
            }
            if (lobbyTick % 20 == 0) {
                p.sendActionBar(Component.text("Waiting for the host to start the game...  ("
                        + viewers.size() + " ready)", NamedTextColor.GRAY));
            }
        }
        lobbyTick++;
    }

    private void announceScene(Player p, int scene) {
        String name = plugin.getConfig().getString("lobby.title", "SKYBLOCK");
        if (scene == 0) {
            p.setPlayerTime(6000, false);
            title(p, Component.text(name, NamedTextColor.GOLD, TextDecoration.BOLD),
                    Component.text("Waiting for the host to begin...", NamedTextColor.GRAY), 10, 80, 20);
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.2f);
        } else {
            p.setPlayerTime(18000, false);
            title(p, Component.text("THE NETHER", NamedTextColor.RED, TextDecoration.BOLD),
                    Component.text("Something stirs below...", NamedTextColor.DARK_RED), 10, 80, 20);
            p.playSound(p.getLocation(), Sound.ENTITY_GHAST_AMBIENT, 1.0f, 0.6f);
        }
    }

    private void overworldScene(World w, Location c, int t, int players) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double cx = c.getX();
        double cy = c.getY();
        double cz = c.getZ();

        // floating island: grass top, dirt/stone cone underneath
        for (int i = 0; i < 14; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            double d = Math.sqrt(r.nextDouble()) * 6;
            dust(w, cx + Math.cos(a) * d, cy, cz + Math.sin(a) * d, 0x4CAF50, 1.6f);
        }
        for (int i = 0; i < 12; i++) {
            double depth = r.nextDouble() * 6;
            double rad = 6 * (1 - depth / 7);
            double a = r.nextDouble() * Math.PI * 2;
            double d = Math.sqrt(r.nextDouble()) * rad;
            dust(w, cx + Math.cos(a) * d, cy - depth, cz + Math.sin(a) * d, r.nextBoolean() ? 0x8B5A2B : 0x707070, 1.5f);
        }
        // tree
        for (int i = 0; i < 3; i++) {
            dust(w, cx, cy + 1 + r.nextDouble() * 4, cz, 0x6D4C41, 1.4f);
        }
        for (int i = 0; i < 12; i++) {
            double dx = (r.nextDouble() - 0.5) * 4.4;
            double dy = (r.nextDouble() - 0.5) * 4.4;
            double dz = (r.nextDouble() - 0.5) * 4.4;
            if (dx * dx + dy * dy + dz * dz <= 4.84) {
                dust(w, cx + dx, cy + 5.5 + dy, cz + dz, 0x2E7D32, 1.5f);
            }
        }
        // sun
        double s = t * 0.03;
        double sx = cx + Math.cos(s) * 20;
        double sy = cy + 12 + Math.sin(s * 0.5) * 4;
        double sz = cz + Math.sin(s) * 20;
        w.spawnParticle(Particle.FLAME, sx, sy, sz, 6, 0.5, 0.5, 0.5, 0.01);
        for (int i = 0; i < 3; i++) {
            dust(w, sx + (r.nextDouble() - 0.5), sy + (r.nextDouble() - 0.5), sz + (r.nextDouble() - 0.5), 0xFFD60A, 3f);
        }
        // stars and clouds
        for (int i = 0; i < 2; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            double b = (r.nextDouble() - 0.3) * Math.PI;
            w.spawnParticle(Particle.END_ROD, cx + Math.cos(a) * Math.cos(b) * 30, cy + Math.sin(b) * 30 + 5,
                    cz + Math.sin(a) * Math.cos(b) * 30, 1, 0, 0, 0, 0.01);
        }
        if (t % 6 == 0) {
            double a = r.nextDouble() * Math.PI * 2;
            w.spawnParticle(Particle.CLOUD, cx + Math.cos(a) * 24, cy + r.nextDouble() * 14, cz + Math.sin(a) * 24,
                    10, 2, 0.6, 2, 0.0);
        }
        // one glowing orb per player, in rainbow colours
        for (int i = 0; i < players; i++) {
            double a = t * 0.05 + i * (Math.PI * 2 / players);
            int rgb = ColorUtil.fromIndex(i);
            for (int k = 0; k < 3; k++) {
                double ak = a - k * 0.12;
                dust(w, cx + Math.cos(ak) * 10, cy + 3 + Math.sin(t * 0.08 + i) * 1.5, cz + Math.sin(ak) * 10, rgb,
                        2.4f - k * 0.6f);
            }
        }
    }

    private void netherScene(World w, Location c, int t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double cx = c.getX();
        double cy = c.getY();
        double cz = c.getZ();

        // obsidian portal frame with a swirling portal inside
        if (t % 2 == 0) {
            for (double y = 0; y <= 5; y += 0.5) {
                dust(w, cx - 2.5, cy + y, cz, 0x4B1A8A, 1.8f);
                dust(w, cx + 2.5, cy + y, cz, 0x4B1A8A, 1.8f);
            }
            for (double x = -2.5; x <= 2.5; x += 0.5) {
                dust(w, cx + x, cy, cz, 0x4B1A8A, 1.8f);
                dust(w, cx + x, cy + 5, cz, 0x4B1A8A, 1.8f);
            }
        }
        w.spawnParticle(Particle.PORTAL, cx, cy + 2.5, cz, 25, 1.8, 2.5, 0.2, 0.6);

        // rotating rings of fire and soul fire
        double a = t * 0.05;
        for (int i = 0; i < 4; i++) {
            double ang = a + i * Math.PI / 2;
            w.spawnParticle(Particle.FLAME, cx + Math.cos(ang) * 14, cy + Math.sin(t * 0.1 + i) * 3,
                    cz + Math.sin(ang) * 14, 3, 0.3, 0.3, 0.3, 0.01);
        }
        for (int i = 0; i < 3; i++) {
            double ang = -a * 1.5 + i * Math.PI * 2 / 3;
            w.spawnParticle(Particle.SOUL_FIRE_FLAME, cx + Math.cos(ang) * 9, cy + 1 + Math.sin(t * 0.07 + i) * 2,
                    cz + Math.sin(ang) * 9, 2, 0.2, 0.2, 0.2, 0.01);
        }
        // lava, embers, ash
        if (t % 3 == 0) {
            w.spawnParticle(Particle.LAVA, cx + (r.nextDouble() - 0.5) * 30, cy - 3 + r.nextDouble() * 3,
                    cz + (r.nextDouble() - 0.5) * 30, 2, 0, 0, 0, 0);
        }
        w.spawnParticle(Particle.DRIPPING_LAVA, cx + (r.nextDouble() - 0.5) * 24, cy + 9, cz + (r.nextDouble() - 0.5) * 24,
                2, 0, 0, 0, 0);
        w.spawnParticle(Particle.ASH, cx, cy + 4, cz, 30, 16, 9, 16, 0);
        w.spawnParticle(Particle.CRIMSON_SPORE, cx, cy + 4, cz, 6, 16, 9, 16, 0);
    }

    // ------------------------------------------------------------------ start / stop

    public void start(CommandSender by) {
        if (manager.isStarted()) {
            plugin.msg(by, "<red>The game has already started. Use /skyadmin stop to go back to the lobby.");
            return;
        }
        if (starting) {
            plugin.msg(by, "<red>Already starting!");
            return;
        }
        starting = true;
        List<Player> players = new ArrayList<>(manager.world().getPlayers());
        for (Player p : players) {
            ensureIsland(p);
        }
        plugin.msg(by, "<green>Starting the game for " + players.size() + " players!");

        Cinematic intro = cine.get("intro");
        if (intro != null && plugin.getConfig().getBoolean("start.use-intro-cinematic", true)) {
            cine.play(intro, players, false, this::finishStart);
        } else {
            new StartAnimation(players).runTaskTimer(plugin, 1L, 1L);
        }
    }

    public void stop(CommandSender by) {
        cine.stopAll();
        starting = false;
        lobbyTick = 0;
        manager.setStarted(false);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            enterLobby(p);
        }
        plugin.msg(by, "<yellow>Back in the lobby. Everyone is now spectating; run /skyadmin start when ready.");
    }

    private void finishStart() {
        manager.setStarted(true);
        starting = false;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            arrive(p);
        }
    }

    private void arrive(Player p) {
        Island is = ensureIsland(p);
        manager.removeLobbyPlayer(p.getUniqueId());
        p.resetPlayerTime();
        p.setGameMode(GameMode.SURVIVAL);
        p.setFallDistance(0f);
        p.teleportAsync(manager.homeOf(is));
        TextColor tc = TextColor.color(is.color);
        title(p, Component.text("YOUR ISLAND", tc, TextDecoration.BOLD),
                Component.text("Good luck, " + p.getName() + "!", NamedTextColor.GRAY), 10, 60, 20);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
        if (plugin.capsules() != null) {
            plugin.capsules().giveStarter(p);
        }
        Location l = manager.homeOf(is).add(0, 1, 0);
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI * 2 / 40;
            dust(l.getWorld(), l.getX() + Math.cos(a) * 2, l.getY(), l.getZ() + Math.sin(a) * 2, is.color, 2f);
        }
    }

    private void firework(Location l, Color c1, Color c2) {
        Firework fw = l.getWorld().spawn(l, Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                .withColor(c1).withFade(c2).trail(true).flicker(true).build());
        fw.setFireworkMeta(meta);
        fw.detonate();
    }

    /** Built-in start sequence: hype -> 3-2-1 -> GO -> everyone flies to their island. */
    private final class StartAnimation extends BukkitRunnable {
        private final List<Player> players;
        private final Map<UUID, Location> starts = new HashMap<>();
        private int t;

        StartAnimation(List<Player> players) {
            this.players = players;
        }

        @Override
        public void run() {
            World w = manager.world();
            Location c = center();
            int go = HYPE_TICKS + COUNTDOWN_TICKS;
            ThreadLocalRandom r = ThreadLocalRandom.current();
            String name = plugin.getConfig().getString("lobby.title", "SKYBLOCK");

            if (t == 0) {
                for (Player p : players) {
                    p.setPlayerTime(12500, false);
                    title(p, Component.text(name, NamedTextColor.GOLD, TextDecoration.BOLD),
                            Component.text("The adventure begins", NamedTextColor.YELLOW), 10, 100, 20);
                    p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1.0f);
                    p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.0f, 0.8f);
                }
            }

            if (t < go) {
                // camera spirals in and rises while a rainbow helix climbs out of the centre
                double k = Math.min(1.0, t / (double) HYPE_TICKS);
                double ang = t * 0.02 + t * t * 0.00008;
                Location cam = camera(c, ang, 26 - 12 * ease(k), 6 + 8 * ease(k));
                for (Player p : players) {
                    p.teleport(cam);
                }
                for (int i = 0; i < 4; i++) {
                    double yo = (t * 0.4 + i * 5) % 20;
                    double rad = 2 + yo * 0.3;
                    double a = t * 0.3 + yo * 0.5;
                    double x = c.getX() + Math.cos(a) * rad;
                    double y = c.getY() + yo - 2;
                    double z = c.getZ() + Math.sin(a) * rad;
                    w.spawnParticle(Particle.END_ROD, x, y, z, 1, 0, 0, 0, 0.01);
                    dust(w, x, y, z, ColorUtil.fromIndex(t / 3 + i * 5), 2.2f);
                }
                if (t % 25 == 10 && t < HYPE_TICKS) {
                    double a = r.nextDouble() * Math.PI * 2;
                    firework(new Location(w, c.getX() + Math.cos(a) * 14, c.getY() + r.nextDouble() * 6,
                            c.getZ() + Math.sin(a) * 14), Color.fromRGB(ColorUtil.fromIndex(t)),
                            Color.fromRGB(ColorUtil.fromIndex(t + 7)));
                }
            }

            if (t >= HYPE_TICKS && t < go) {
                int n = t - HYPE_TICKS;
                if (n % 20 == 0) {
                    int number = 3 - n / 20;
                    for (Player p : players) {
                        title(p, Component.text(String.valueOf(number), NamedTextColor.WHITE, TextDecoration.BOLD),
                                Component.empty(), 0, 18, 2);
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 0.8f + (3 - number) * 0.2f);
                    }
                }
                double radius = (n % 20) * 1.2;
                for (int i = 0; i < 36; i++) {
                    double a = i * Math.PI * 2 / 36;
                    dust(w, c.getX() + Math.cos(a) * radius, c.getY(), c.getZ() + Math.sin(a) * radius, 0xFFD60A, 2f);
                }
            }

            if (t == go) {
                w.strikeLightningEffect(c);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    firework(new Location(w, c.getX() + Math.cos(a) * 12, c.getY() + 2, c.getZ() + Math.sin(a) * 12),
                            Color.fromRGB(ColorUtil.fromIndex(i * 3)), Color.WHITE);
                }
                double k = 1.0;
                double ang = t * 0.02 + t * t * 0.00008;
                Location cam = camera(c, ang, 26 - 12 * ease(k), 6 + 8 * ease(k));
                for (Player p : players) {
                    p.setPlayerTime(1000, false);
                    title(p, Component.text("GO!", NamedTextColor.GREEN, TextDecoration.BOLD),
                            Component.text("Fly to your island", NamedTextColor.GRAY), 0, 30, 10);
                    p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.0f, 1.0f);
                    p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
                    starts.put(p.getUniqueId(), cam.clone());
                }
            }

            if (t > go && t <= go + FLY_TICKS) {
                double u = (t - go) / (double) FLY_TICKS;
                double e = ease(u);
                for (Player p : players) {
                    Island is = manager.getIsland(p.getUniqueId());
                    Location s = starts.get(p.getUniqueId());
                    if (is == null || s == null) {
                        continue;
                    }
                    Location home = manager.homeOf(is);
                    double yaw = s.getYaw() + wrap(home.getYaw() - s.getYaw()) * e;
                    double pitch = s.getPitch() + (20 - s.getPitch()) * e;
                    Location l = new Location(w,
                            s.getX() + (home.getX() - s.getX()) * e,
                            s.getY() + (home.getY() - s.getY()) * e + Math.sin(Math.PI * u) * 15,
                            s.getZ() + (home.getZ() - s.getZ()) * e,
                            (float) yaw, (float) pitch);
                    p.teleport(l);
                    w.spawnParticle(Particle.END_ROD, l.getX(), l.getY() - 0.5, l.getZ(), 2, 0.2, 0.2, 0.2, 0.02);
                    dust(w, l.getX(), l.getY() - 0.5, l.getZ(), is.color, 2.5f);
                }
            }

            if (t > go + FLY_TICKS) {
                cancel();
                finishStart();
                return;
            }
            t++;
        }
    }

    // ------------------------------------------------------------------ nether intro

    /** Short flaming intro when a player enters the nether for the first time. */
    public void netherIntro(Player p) {
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || t > 80) {
                    cancel();
                    return;
                }
                Location l = p.getLocation();
                World w = l.getWorld();
                if (t == 0) {
                    title(p, Component.text("THE NETHER", NamedTextColor.RED, TextDecoration.BOLD),
                            Component.text("Tread carefully...", NamedTextColor.GOLD), 10, 60, 20);
                    p.playSound(l, Sound.ENTITY_GHAST_AMBIENT, 1.0f, 0.5f);
                    p.playSound(l, Sound.BLOCK_PORTAL_TRAVEL, 0.4f, 0.8f);
                }
                for (int k = 0; k < 3; k++) {
                    double a = t * 0.4 + k * 2.094;
                    double rad = 1.6 + t * 0.02;
                    w.spawnParticle(k == 0 ? Particle.SOUL_FIRE_FLAME : Particle.FLAME,
                            l.getX() + Math.cos(a) * rad, l.getY() + (t % 30) / 10.0 + k * 0.3,
                            l.getZ() + Math.sin(a) * rad, 1, 0, 0, 0, 0.01);
                }
                if (t == 25 || t == 55) {
                    p.playSound(l, Sound.ENTITY_GHAST_AMBIENT, 0.8f, 0.7f);
                }
                if (t == 60) {
                    w.spawnParticle(Particle.FLAME, l.getX(), l.getY() + 1, l.getZ(), 60, 1, 1, 1, 0.1);
                    p.playSound(l, Sound.BLOCK_FIRE_AMBIENT, 1.0f, 0.6f);
                }
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
