package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Classic skyblock challenges: bring the listed items, hand them in with /island complete [id],
 * get rewards once. Challenges and rewards are defined in config.yml.
 */
public final class ChallengeManager {

    private record Challenge(String id, String name, Map<Material, Integer> requires,
                             Map<Material, Integer> rewards, int xp) {
    }

    private final SkyIslandsPlugin plugin;
    private final File file;
    private final Map<UUID, Set<String>> done = new HashMap<>();

    public ChallengeManager(SkyIslandsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "challenges.yml");
    }

    public void load() {
        done.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = y.getConfigurationSection("done");
        if (sec == null) {
            return;
        }
        for (String key : sec.getKeys(false)) {
            try {
                done.put(UUID.fromString(key), new HashSet<>(sec.getStringList(key)));
            } catch (IllegalArgumentException ignored) {
                // skip
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Set<String>> en : done.entrySet()) {
            y.set("done." + en.getKey(), new ArrayList<>(en.getValue()));
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save challenges.yml: " + e.getMessage());
        }
    }

    public List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Challenge c : readAll()) {
            out.add(c.id());
        }
        return out;
    }

    private List<Challenge> readAll() {
        List<Challenge> out = new ArrayList<>();
        ConfigurationSection root = plugin.getConfig().getConfigurationSection("challenges");
        if (root == null) {
            return out;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(id);
            if (c == null) {
                continue;
            }
            out.add(new Challenge(id, c.getString("name", id), items(c.getConfigurationSection("requires")),
                    items(c.getConfigurationSection("rewards")), c.getInt("xp", 0)));
        }
        return out;
    }

    private static Map<Material, Integer> items(ConfigurationSection s) {
        Map<Material, Integer> map = new LinkedHashMap<>();
        if (s == null) {
            return map;
        }
        for (String key : s.getKeys(false)) {
            Material m = Material.matchMaterial(key);
            if (m != null && s.getInt(key, 1) > 0) {
                map.put(m, s.getInt(key, 1));
            }
        }
        return map;
    }

    private static String describe(Map<Material, Integer> items) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<Material, Integer> e : items.entrySet()) {
            parts.add(e.getValue() + "x " + e.getKey().name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
        return parts.isEmpty() ? "nothing" : String.join(", ", parts);
    }

    public void list(Player p) {
        Set<String> mine = done.getOrDefault(p.getUniqueId(), Set.of());
        List<Challenge> all = readAll();
        int completed = 0;
        for (Challenge c : all) {
            if (mine.contains(c.id())) {
                completed++;
            }
        }
        plugin.msg(p, "<gold>Challenges (" + completed + "/" + all.size() + ")</gold> <gray>- hand in with "
                + "<white>/island complete [id]</white>");
        for (Challenge c : all) {
            boolean ok = mine.contains(c.id());
            plugin.msg(p, (ok ? "<green>\u2714" : "<gray>\u25CB") + " <white><id></white> <dark_gray>-</dark_gray> "
                    + "<name> <dark_gray>(<req>)",
                    Placeholder.unparsed("id", c.id()), Placeholder.unparsed("name", c.name()),
                    Placeholder.unparsed("req", describe(c.requires())));
        }
        if (all.isEmpty()) {
            plugin.msg(p, "<gray>No challenges are set up on this server.");
        }
    }

    public void complete(Player p, String id) {
        Challenge challenge = null;
        for (Challenge c : readAll()) {
            if (c.id().equalsIgnoreCase(id)) {
                challenge = c;
                break;
            }
        }
        if (challenge == null) {
            plugin.msg(p, "<red>No challenge with that id. See /island challenges.");
            return;
        }
        Set<String> mine = done.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>());
        if (mine.contains(challenge.id())) {
            plugin.msg(p, "<yellow>You've already completed that one.");
            return;
        }
        List<String> missing = new ArrayList<>();
        for (Map.Entry<Material, Integer> e : challenge.requires().entrySet()) {
            if (!p.getInventory().containsAtLeast(new ItemStack(e.getKey()), e.getValue())) {
                missing.add(e.getValue() + "x " + e.getKey().name().toLowerCase(Locale.ROOT).replace('_', ' '));
            }
        }
        if (!missing.isEmpty()) {
            plugin.msg(p, "<red>You still need: <need>", Placeholder.unparsed("need", String.join(", ", missing)));
            return;
        }
        for (Map.Entry<Material, Integer> e : challenge.requires().entrySet()) {
            p.getInventory().removeItem(new ItemStack(e.getKey(), e.getValue()));
        }
        for (Map.Entry<Material, Integer> e : challenge.rewards().entrySet()) {
            Map<Integer, ItemStack> left = p.getInventory().addItem(new ItemStack(e.getKey(), e.getValue()));
            for (ItemStack extra : left.values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), extra);
            }
        }
        if (challenge.xp() > 0) {
            p.giveExp(challenge.xp());
        }
        mine.add(challenge.id());
        save();
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
        Bukkit.broadcast(Component.text(p.getName() + " completed the challenge \"" + challenge.name() + "\"!",
                NamedTextColor.GOLD));
        plugin.msg(p, "<green>Rewards: <rewards>", Placeholder.unparsed("rewards", describe(challenge.rewards())
                + (challenge.xp() > 0 ? ", " + challenge.xp() + " xp" : "")));
    }
}
