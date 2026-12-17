package dev.skyislands;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;

/**
 * Finds (or builds) the void worlds the plugin runs in, and checks them against the real blocks
 * instead of trusting config. Also writes the generator entries for you.
 */
final class WorldSetup {

    record Result(World overworld, World nether, List<String> problems) {
    }

    private WorldSetup() {
    }

    /**
     * Registers this plugin's generator for the server's primary world and its nether.
     * Paper 26.4+ stores mappings in config/paper-global.yml under world-generators.
     * Older servers use bukkit.yml under worlds.
     *
     * The server has already loaded its global configuration by onLoad(), so a file
     * change takes effect after a full restart. Existing chunks are never converted.
     *
     * @return true if a generator mapping was added or changed and a restart is needed
     */
    static boolean ensureGeneratorConfig(SkyIslandsPlugin plugin) {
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

            boolean paper26_4OrNewer = isPaper26_4OrNewer();
            File file = paper26_4OrNewer
                    ? new File("config/paper-global.yml")
                    : new File("bukkit.yml");
            if (paper26_4OrNewer && !file.getParentFile().exists()
                    && !file.getParentFile().mkdirs()) {
                throw new IOException("Could not create config directory");
            }

            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            String root = paper26_4OrNewer ? "world-generators" : "worlds";
            boolean changed = false;
            for (String name : new String[]{level, level + "_nether"}) {
                String path = root + "." + name + ".generator";
                if (!plugin.getName().equals(y.getString(path))) {
                    y.set(path, plugin.getName());
                    changed = true;
                }
            }
            if (changed) {
                File backup = new File(file.getPath() + ".skyislands.bak");
                if (file.exists()) {
                    Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                y.save(file);
                plugin.getLogger().warning("Added the SkyIslands generator mapping for '" + level
                        + "' and '" + level + "_nether' to " + file.getPath() + " under '" + root
                        + "'. Paper has already loaded this configuration, so a FULL RESTART is required. "
                        + "Backup: " + backup.getPath());
                return true;
            }
            return false;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not update the generator configuration automatically", e);
            return false;
        }
    }

    private static boolean isPaper26_4OrNewer() {
        try {
            String version = Bukkit.getMinecraftVersion();
            String[] parts = version.split("\\.");
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            return major > 26 || (major == 26 && minor >= 4);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static Result resolve(SkyIslandsPlugin plugin, boolean generatorConfigChanged) {
        List<String> problems = new ArrayList<>();
        World main = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        World over = null;

        if (main != null && isVoid(main)) {
            over = main;
        } else {
            if (main != null) {
                String folder = main.getName();
                problems.add("The main world '" + folder + "' is NOT a void world. "
                        + (generatorConfigChanged
                        ? "the generator mapping has just been set up for SkyIslands: stop the server, DELETE the '" + folder
                        + "' world folder, then start it again."
                        : "It was generated before the SkyIslands void generator was active: stop the server, DELETE the '"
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

    private static World createVoid(SkyIslandsPlugin plugin, String name, World.Environment env, List<String> problems) {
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