package dev.skyislands;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;

public final class SkyIslandsPlugin extends JavaPlugin {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private World world;
    private IslandManager manager;
    private IslandListener listener;
    private BorderTask borderTask;
    private CinematicManager cinematics;
    private GameManager game;
    private TrackingManager tracking;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // The plugin loads at STARTUP (so bukkit.yml generators work), which is before
        // worlds exist. Wait for the first tick, then set everything up.
        Bukkit.getScheduler().runTask(this, this::start);
    }

    @Override
    public void onDisable() {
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

    private void start() {
        String name = getConfig().getString("world-name", "skyblock");
        world = Bukkit.getWorld(name);
        if (world == null) {
            getLogger().info("Creating void world '" + name + "'...");
            world = WorldCreator.name(name)
                    .environment(World.Environment.NORMAL)
                    .generator(new VoidGenerator())
                    .generateStructures(false)
                    .createWorld();
        } else if (!(world.getGenerator() instanceof VoidGenerator)) {
            getLogger().warning("World '" + name + "' isn't using the SkyIslands void generator. "
                    + "Add it to bukkit.yml (see config.yml) or use a fresh world, otherwise islands will "
                    + "be pasted into normal terrain.");
        }
        if (world == null) {
            getLogger().severe("Could not create or find the skyblock world. Disabling.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        manager = new IslandManager(this, world);
        manager.load();
        manager.setNether(setupNether(name));

        cinematics = new CinematicManager(this);
        cinematics.load();
        game = new GameManager(this, manager, cinematics);
        tracking = new TrackingManager(this, manager);
        tracking.start();
        getServer().getPluginManager().registerEvents(tracking, this);

        listener = new IslandListener(this, manager, game);
        getServer().getPluginManager().registerEvents(listener, this);
        getServer().getPluginManager().registerEvents(new WildIslandListener(this, manager), this);

        long interval = Math.max(2L, getConfig().getLong("border.interval-ticks", 10L));
        borderTask = new BorderTask(this, manager);
        borderTask.runTaskTimer(this, 20L, interval);

        PluginCommand cmd = getCommand("island");
        if (cmd != null) {
            IslandCommand ic = new IslandCommand(this, manager, borderTask);
            cmd.setExecutor(ic);
            cmd.setTabCompleter(ic);
        }

        PluginCommand admin = getCommand("skyadmin");
        if (admin != null) {
            AdminCommand ac = new AdminCommand(this, game, cinematics, tracking);
            admin.setExecutor(ac);
            admin.setTabCompleter(ac);
        }
        game.begin();

        // Players already online (e.g. after /reload).
        for (Player p : Bukkit.getOnlinePlayers()) {
            listener.handleJoin(p);
        }
        getLogger().info("SkyIslands ready in world '" + world.getName() + "'.");
    }

    private World setupNether(String overworldName) {
        if (!getConfig().getBoolean("nether.enabled", true)) {
            return null;
        }
        String netherName = getConfig().getString("nether.world-name", overworldName + "_nether");
        World nether = Bukkit.getWorld(netherName);
        if (nether == null) {
            getLogger().info("Creating void nether '" + netherName + "'...");
            nether = WorldCreator.name(netherName)
                    .environment(World.Environment.NETHER)
                    .generator(new VoidGenerator())
                    .generateStructures(false)
                    .createWorld();
        } else if (!(nether.getGenerator() instanceof VoidGenerator)) {
            getLogger().warning("Nether '" + netherName + "' isn't using the SkyIslands void generator. "
                    + "Add it to bukkit.yml too (see README), or the nether will be normal terrain.");
        }
        if (nether == null) {
            getLogger().warning("Could not create the nether world; portals will use vanilla behaviour.");
        }
        return nether;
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
