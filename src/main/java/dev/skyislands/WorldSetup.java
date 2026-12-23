package dev.skyislands;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;

/**
 * Finds (or builds) the void worlds the plugin runs in, and checks them against the real blocks
 * instead of trusting config. Also writes the bukkit.yml generator entries for you.
 */
final class WorldSetup {

    record Result(World overworld, World nether, List<String> problems) {
    }

    private WorldSetup() {
    }

    /**
     * Adds "generator: SkyIslands" for the main world and its nether to bukkit.yml, and also patches the
     * server's in-memory copy so it applies to the world that is about to be created this very start.
     * It only ever affects worlds that don't exist yet.
     *
     * @return true if bukkit.yml was changed but could NOT be applied live (so a restart is needed)
     */
    static boolean ensureBukkitYml(SkyIslandsPlugin plugin) {
        if (!plugin.getConfig().getBoolean("auto-edit-bukkit-yml", true)) {
            return false;
        }
        try {
            String level = "world";
            File props = new File("server.properties");
            if (props.exists()) {
                Properties p = new Properties();
                try (FileInputStream in = new FileInputStream(props)) {
                    p.load(in);
                }
                level = p.getProperty("level-name", "world").trim();
                if (level.isEmpty()) {
                    level = "world";
                }
            }

            File file = new File("bukkit.yml");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection worlds = y.getConfigurationSection("worlds");
            if (worlds == null) {
                worlds = y.createSection("worlds");
            }
            boolean changed = false;
            for (String name : new String[]{level, level + "_nether"}) {
                ConfigurationSection w = worlds.getConfigurationSection(name);
                if (w == null) {
                    w = worlds.createSection(name);
                }
                if (!plugin.getName().equals(w.getString("generator"))) {
                    w.set("generator", plugin.getName());
                    changed = true;
                }
            }
            if (changed) {
                if (file.exists()) {
                    Files.copy(file.toPath(), new File("bukkit.yml.bak").toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                y.save(file);
                boolean live = patchLive(plugin, new String[]{level, level + "_nether"});
                plugin.getLogger().warning("Added the SkyIslands generator for '" + level + "' and '" + level
                        + "_nether' to bukkit.yml (backup: bukkit.yml.bak). "
                        + (live ? "Applied for this start too." : "A restart is needed for it to apply."));
                return !live;
            }
            return false;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not update bukkit.yml automatically", e);
            return false;
        }
    }

    /** Pokes the generator entries into the server's already-loaded bukkit.yml (best effort). */
    /** The nether to link with a chosen overworld: the existing one for the main world, else a void "<name>_nether". */
    static World netherFor(SkyIslandsPlugin plugin, World over, List<String> problems) {
        if (!plugin.getConfig().getBoolean("nether.enabled", true)) {
            return null;
        }
        World main = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        if (over.equals(main)) {
            for (World w : Bukkit.getWorlds()) {
                if (w.getEnvironment() == World.Environment.NETHER) {
                    if (isVoid(w)) {
                        return w;
                    }
                    problems.add("The nether '" + w.getName() + "' is not void (delete its folder). "
                            + "Portals use the normal nether for now.");
                    return null;
                }
            }
            return null;
        }
        return createVoid(plugin, over.getName() + "_nether", World.Environment.NETHER, problems);
    }

    private static boolean patchLive(SkyIslandsPlugin plugin, String[] names) {
        try {
            Object server = plugin.getServer();
            Field field = null;
            for (Class<?> c = server.getClass(); c != null && field == null; c = c.getSuperclass()) {
                try {
                    field = c.getDeclaredField("configuration");
                } catch (NoSuchFieldException ignored) {
                    // keep looking in the superclass
                }
            }
            if (field == null) {
                return false;
            }
            field.setAccessible(true);
            Object cfg = field.get(server);
            if (!(cfg instanceof ConfigurationSection section)) {
                return false;
            }
            for (String name : names) {
                section.set("worlds." + name + ".generator", plugin.getName());
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static Result resolve(SkyIslandsPlugin plugin, boolean bukkitYmlChanged) {
        List<String> problems = new ArrayList<>();
        World main = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        World over = null;

        if (main != null && isVoid(main)) {
            over = main;
        } else {
            if (main != null) {
                String folder = main.getName();
                problems.add("The main world '" + folder + "' is NOT a void world. "
                        + (bukkitYmlChanged
                        ? "bukkit.yml has just been set up for SkyIslands: stop the server, DELETE the '" + folder
                        + "' world folder, then start it again."
                        : "It was generated before the void generator was active: stop the server, DELETE the '"
                        + folder + "' world folder, then start it again."));
            }
            if (plugin.getConfig().getBoolean("fallback-world", true)) {
                over = createVoid(plugin, plugin.getConfig().getString("fallback-world-name", "skyblock"),
                        World.Environment.NORMAL, problems);
                if (over != null) {
                    problems.add("Using the separate void world '" + over.getName() + "' until that's fixed.");
                }
            }
            if (over == null) {
                over = main;
                problems.add("Islands will be built on top of normal terrain until this is fixed!");
            }
        }

        World nether = null;
        if (over != null && plugin.getConfig().getBoolean("nether.enabled", true)) {
            if (over.equals(main)) {
                for (World w : Bukkit.getWorlds()) {
                    if (w.getEnvironment() == World.Environment.NETHER) {
                        if (isVoid(w)) {
                            nether = w;
                        } else {
                            problems.add("The nether '" + w.getName() + "' is not void either (delete its folder "
                                    + "too). Portals use the normal nether for now.");
                        }
                        break;
                    }
                }
            } else {
                nether = createVoid(plugin, over.getName() + "_nether", World.Environment.NETHER, problems);
            }
        }
        return new Result(over, nether, problems);
    }

    static World createVoid(SkyIslandsPlugin plugin, String name, World.Environment env, List<String> problems) {
        try {
            World existing = Bukkit.getWorld(name);
            if (existing != null) {
                if (!isVoid(existing)) {
                    problems.add("World '" + name + "' already exists and is not void: delete its folder.");
                }
                return existing;
            }
            World w = WorldCreator.name(name)
                    .environment(env)
                    .generator(new VoidGenerator())
                    .generateStructures(false)
                    .createWorld();
            if (w == null) {
                problems.add("Could not create the world '" + name + "'.");
                return null;
            }
            if (!isVoid(w)) {
                problems.add("The world '" + name + "' was created but is not void (generator ignored by the server).");
            }
            return w;
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Could not create world '" + name + "'", t);
            problems.add("Could not create the world '" + name + "': " + t);
            return null;
        }
    }

    /**
     * Looks at real blocks: samples a chunk well away from the first island and the lobby. Vanilla terrain
     * is solid in every sampled column; a void world has at most a small wild island in there.
     */
    static boolean isVoid(World w) {
        try {
            Chunk chunk = w.getChunkAt(8, 8);
            ChunkSnapshot snap = chunk.getChunkSnapshot();
            int minY = w.getMinHeight();
            int maxY = w.getMaxHeight();
            int solidColumns = 0;
            for (int x = 1; x < 16; x += 4) {
                for (int z = 1; z < 16; z += 4) {
                    for (int y = minY; y < maxY; y++) {
                        if (!snap.getBlockType(x, y, z).isAir()) {
                            solidColumns++;
                            break;
                        }
                    }
                }
            }
            return solidColumns < 10;
        } catch (Throwable t) {
            return false;
        }
    }
}
