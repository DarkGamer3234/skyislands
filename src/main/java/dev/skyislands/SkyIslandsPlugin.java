package dev.skyislands;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

public final class SkyIslandsPlugin extends JavaPlugin {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private World world;
    private IslandManager manager;
    private IslandListener listener;
    private BorderTask borderTask;
    private CinematicManager cinematics;
    private GameManager game;
    private TrackingManager tracking;
    private AirdropManager airdrops;
    private TraderManager traders;
    private ChallengeManager challenges;
    private TimeCapsuleManager capsules;
    private WorldPicker picker;

    private boolean bukkitYmlChanged;
    private final List<String> problems = new ArrayList<>();

    @Override
    public void onLoad() {
        saveDefaultConfig();
        bukkitYmlChanged = WorldSetup.ensureBukkitYml(this);
    }

    @Override
    public void onEnable() {
        // The plugin loads at STARTUP so bukkit.yml can use its generator, which is before worlds
        // exist. Wait for the first tick, then set everything up.
        Bukkit.getScheduler().runTask(this, this::start);
    }

    @Override
    public void onDisable() {
        if (airdrops != null) {
            airdrops.shutdown();
        }
        if (capsules != null) {
            capsules.shutdown();
        }
        if (traders != null) {
            traders.shutdown();
        }
        if (cinematics != null) {
            cinematics.shutdown();
        }
        if (tracking != null) {
            tracking.shutdown();
        }
        if (manager != null) {
            manager.save();
        }
    }

    @Override
    public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return new VoidGenerator();
    }

    /** Setup problems that admins are told about (e.g. a world that isn't void). */
    public List<String> problems() {
        return problems;
    }

    public World skyWorld() {
        return manager != null ? manager.world() : world;
    }

    public TimeCapsuleManager capsules() {
        return capsules;
    }

    public WorldPicker picker() {
        return picker;
    }

    private void start() {
        try {
            WorldSetup.Result result = WorldSetup.resolve(this, bukkitYmlChanged);
            world = result.overworld();
            problems.addAll(result.problems());
            if (world == null) {
                getLogger().severe("No usable world found. Disabling.");
                getServer().getPluginManager().disablePlugin(this);
                return;
            }

            if (!problems.isEmpty()) {
                getLogger().severe("==================== SkyIslands: world problem ====================");
                for (String p : problems) {
                    getLogger().severe(p);
                }
                getLogger().severe("===================================================================");
            }
            getLogger().info("Overworld: '" + world.getName() + "' void=" + WorldSetup.isVoid(world)
                    + ", nether: " + (result.nether() == null ? "none" : "'" + result.nether().getName() + "'"));

            manager = new IslandManager(this, world);
            manager.load();
            World nether = result.nether();

            // The host may have chosen a different world last time: keep using it.
            String savedName = manager.savedWorldName();
            java.util.UUID savedUid = manager.savedWorldUid();
            World saved = savedName == null ? null : Bukkit.getWorld(savedName);
            if (saved != null && !saved.equals(world) && saved.getEnvironment() == World.Environment.NORMAL) {
                world = saved;
                manager.setWorld(saved);
                List<String> netherProblems = new ArrayList<>();
                nether = WorldSetup.netherFor(this, saved, netherProblems);
                problems.addAll(netherProblems);
            }
            // The world folder was deleted/replaced: the saved islands no longer exist there.
            if (manager.isStarted() && savedUid != null && !savedUid.equals(world.getUID())) {
                manager.setStarted(false);
                manager.setWorldConfirmed(false);
                problems.add("The world '" + world.getName() + "' is a new world (the old one was replaced), so the "
                        + "saved islands don't exist in it. Back to the lobby: pick the world (/skyadmin world) and "
                        + "run /skyadmin start to rebuild everyone's island.");
            }
            manager.setNether(nether);
            manager.save();

            cinematics = new CinematicManager(this);
            cinematics.load();
            game = new GameManager(this, manager, cinematics);
            tracking = new TrackingManager(this, manager);
            tracking.start();
            getServer().getPluginManager().registerEvents(tracking, this);

            airdrops = new AirdropManager(this, manager);
            airdrops.start();
            traders = new TraderManager(this, manager);
            traders.start();
            challenges = new ChallengeManager(this);
            challenges.load();
            capsules = new TimeCapsuleManager(this, manager);
            capsules.load();
            capsules.start();
            getServer().getPluginManager().registerEvents(capsules, this);

            picker = new WorldPicker(this, manager, game);
            getServer().getPluginManager().registerEvents(picker, this);

            listener = new IslandListener(this, manager, game);
            getServer().getPluginManager().registerEvents(listener, this);
            getServer().getPluginManager().registerEvents(new WildIslandListener(this, manager), this);

            long interval = Math.max(2L, getConfig().getLong("border.interval-ticks", 10L));
            borderTask = new BorderTask(this, manager);
            borderTask.runTaskTimer(this, 20L, interval);

            PluginCommand cmd = getCommand("island");
            if (cmd != null) {
                IslandCommand ic = new IslandCommand(this, manager, borderTask, challenges, airdrops);
                cmd.setExecutor(ic);
                cmd.setTabCompleter(ic);
            }
            PluginCommand admin = getCommand("skyadmin");
            if (admin != null) {
                AdminCommand ac = new AdminCommand(this, game, cinematics, tracking, airdrops, picker, traders);
                admin.setExecutor(ac);
                admin.setTabCompleter(ac);
            }
            game.begin();

            // Players already online (e.g. after /reload).
            for (Player p : Bukkit.getOnlinePlayers()) {
                listener.handleJoin(p);
            }
            getLogger().info("SkyIslands ready.");
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "SkyIslands failed to start - nothing will work until this is fixed", t);
            problems.add("SkyIslands failed to start: " + t + " (see the console for the full error).");
        }
    }

    public void reloadSettings() {
        reloadConfig();
        if (manager != null) {
            manager.readConfig();
        }
    }

    /** Sends a prefixed MiniMessage line. */
    public void msg(CommandSender to, String mini, TagResolver... resolvers) {
        to.sendMessage(MM.deserialize("<dark_gray>[<aqua>SkyIslands</aqua>]</dark_gray> <gray>" + mini, resolvers));
    }
}
