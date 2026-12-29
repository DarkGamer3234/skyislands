package dev.skyislands;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Time Capsule: a special block. Place it on your island and leave it there for a number of REAL days
 * (default 3, offline time counts). Then right-click it with an empty hand to claim a reward.
 * Breaking it resets the timer. Each player gets one automatically when the game starts.
 */
public final class TimeCapsuleManager implements Listener {

    private record Capsule(String world, int x, int y, int z, UUID owner, long placedAt) {
        String key() {
            return world + ":" + x + "," + y + "," + z;
        }
    }

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final File file;
    private final NamespacedKey itemKey;
    private final Map<String, Capsule> capsules = new HashMap<>();
    private final Set<UUID> given = new HashSet<>();
    /** Floating timer text above each capsule (not saved with the world; rebuilt every couple of seconds). */
    private final Map<String, UUID> labels = new HashMap<>();
    /** Owners who were offline when their capsule was stolen -> names of the thieves. */
    private final Map<UUID, List<String>> stolenNotices = new HashMap<>();

    public TimeCapsuleManager(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.file = new File(plugin.getDataFolder(), "capsules.yml");
        this.itemKey = new NamespacedKey(plugin, "time_capsule");
    }

    // ------------------------------------------------------------------ config helpers

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    private boolean enabled() {
        return cfg().getBoolean("time-capsule.enabled", true);
    }

    /** Optional base64 skin texture: turns the capsule into a custom-looking head block. */
    private String headTexture() {
        String t = cfg().getString("time-capsule.head-texture", "");
        return t == null ? "" : t.trim();
    }

    private Material blockType() {
        if (!headTexture().isEmpty()) {
            return Material.PLAYER_HEAD;
        }
        Material m = Material.matchMaterial(cfg().getString("time-capsule.block", "REINFORCED_DEEPSLATE"));
        return m != null && m.isBlock() ? m : Material.REINFORCED_DEEPSLATE;
    }

    private boolean isCapsuleBlock(Material m) {
        Material t = blockType();
        return m == t || (t == Material.PLAYER_HEAD && m == Material.PLAYER_WALL_HEAD);
    }

    private long durationMillis() {
        return (long) (Math.max(0.001, cfg().getDouble("time-capsule.days", 3.0)) * 86_400_000L);
    }

    private static String duration(long millis) {
        long totalMinutes = Math.max(0L, millis) / 60_000L;
        long d = totalMinutes / 1440;
        long h = (totalMinutes % 1440) / 60;
        long m = totalMinutes % 60;
        List<String> parts = new ArrayList<>();
        if (d > 0) {
            parts.add(d + "d");
        }
        if (h > 0) {
            parts.add(h + "h");
        }
        if (m > 0 || parts.isEmpty()) {
            parts.add(m + "m");
        }
        return String.join(" ", parts);
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    // ------------------------------------------------------------------ persistence

    public void load() {
        capsules.clear();
        given.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String u : y.getStringList("given")) {
            try {
                given.add(UUID.fromString(u));
            } catch (IllegalArgumentException ignored) {
                // skip
            }
        }
        stolenNotices.clear();
        ConfigurationSection stolen = y.getConfigurationSection("stolen");
        if (stolen != null) {
            for (String key : stolen.getKeys(false)) {
                try {
                    stolenNotices.put(UUID.fromString(key), new ArrayList<>(stolen.getStringList(key)));
                } catch (IllegalArgumentException ignored) {
                    // skip
                }
            }
        }
        ConfigurationSection sec = y.getConfigurationSection("capsules");
        if (sec == null) {
            return;
        }
        for (String key : sec.getKeys(false)) {
            ConfigurationSection c = sec.getConfigurationSection(key);
            if (c == null) {
                continue;
            }
            try {
                Capsule cap = new Capsule(c.getString("world", "world"), c.getInt("x"), c.getInt("y"), c.getInt("z"),
                        UUID.fromString(c.getString("owner", "")), c.getLong("placed"));
                capsules.put(cap.key(), cap);
            } catch (IllegalArgumentException ignored) {
                // skip
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        List<String> g = new ArrayList<>();
        for (UUID u : given) {
            g.add(u.toString());
        }
        y.set("given", g);
        for (Map.Entry<UUID, List<String>> en : stolenNotices.entrySet()) {
            y.set("stolen." + en.getKey(), en.getValue());
        }
        int i = 0;
        for (Capsule c : capsules.values()) {
            String p = "capsules." + i++;
            y.set(p + ".world", c.world());
            y.set(p + ".x", c.x());
            y.set(p + ".y", c.y());
            y.set(p + ".z", c.z());
            y.set(p + ".owner", c.owner().toString());
            y.set(p + ".placed", c.placedAt());
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save capsules.yml: " + e.getMessage());
        }
    }

    public void start() {
        // Sparkles over every capsule: enchant glyphs while it's waiting, totem sparkles once it's ready.
        new BukkitRunnable() {
            @Override
            public void run() {
                tickEffects();
            }
        }.runTaskTimer(plugin, 40L, 40L);
    }

    public void shutdown() {
        for (String key : new ArrayList<>(labels.keySet())) {
            removeLabel(key);
        }
        save();
    }

    // ------------------------------------------------------------------ floating label

    private void removeLabel(String key) {
        UUID id = labels.remove(key);
        if (id != null) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.remove();
            }
        }
    }

    private void updateLabel(World w, Capsule c, long left) {
        if (!cfg().getBoolean("time-capsule.label", true)) {
            removeLabel(c.key());
            return;
        }
        String owner = Bukkit.getOfflinePlayer(c.owner()).getName();
        Component text = Component.text((owner == null ? "" : owner + "'s ") + "Time Capsule",
                        NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.newline())
                .append(left <= 0
                        ? Component.text("READY - right-click!", NamedTextColor.GREEN)
                        : Component.text(duration(left) + " left", NamedTextColor.YELLOW));
        UUID id = labels.get(c.key());
        Entity existing = id == null ? null : Bukkit.getEntity(id);
        if (existing instanceof TextDisplay td && td.isValid()) {
            td.text(text);
            return;
        }
        Location loc = new Location(w, c.x() + 0.5, c.y() + 1.5, c.z() + 0.5);
        TextDisplay td = w.spawn(loc, TextDisplay.class, d -> {
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
            d.text(text);
        });
        labels.put(c.key(), td.getUniqueId());
    }

    // ------------------------------------------------------------------ item

    public ItemStack createItem() {
        ItemStack item = new ItemStack(blockType());
        if (item.getType() == Material.PLAYER_HEAD && item.getItemMeta() instanceof SkullMeta skull) {
            String texture = headTexture();
            PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(texture.getBytes()), "TimeCapsule");
            profile.setProperty(new ProfileProperty("textures", texture));
            skull.setPlayerProfile(profile);
            item.setItemMeta(skull);
        }
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Time Capsule", NamedTextColor.GOLD, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                line("Place it on your island and leave it be for " + duration(durationMillis()) + ".",
                        NamedTextColor.GRAY),
                line("Then right-click it with an empty hand to claim your reward.", NamedTextColor.GRAY),
                line("Break it and the timer starts over.", NamedTextColor.DARK_GRAY)));
        meta.setEnchantmentGlintOverride(true);
        String model = cfg().getString("time-capsule.item-model", "");
        if (model != null && !model.isBlank()) {
            NamespacedKey modelKey = NamespacedKey.fromString(model.trim());
            if (modelKey != null) {
                meta.setItemModel(modelKey); // custom item model from your resource pack
            }
        }
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isCapsuleItem(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    public void giveTo(Player p) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(createItem());
        for (ItemStack extra : left.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), extra);
        }
    }

    /** Gives each player one capsule, once, when they start playing. */
    public void giveStarter(Player p) {
        if (!enabled() || !cfg().getBoolean("time-capsule.give-at-start", true)) {
            return;
        }
        if (!given.add(p.getUniqueId())) {
            return;
        }
        giveTo(p);
        save();
        plugin.msg(p, "<gold>You received a Time Capsule!</gold> Place it on your island and leave it for "
                + duration(durationMillis()) + " (real time) to earn a reward. /island capsule shows the timer.");
    }

    // ------------------------------------------------------------------ lookups

    private static String keyOf(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    public void status(Player p) {
        boolean any = false;
        for (Capsule c : capsules.values()) {
            if (!c.owner().equals(p.getUniqueId())) {
                continue;
            }
            any = true;
            long left = c.placedAt() + durationMillis() - System.currentTimeMillis();
            if (left <= 0) {
                plugin.msg(p, "<green>Your Time Capsule at " + c.x() + ", " + c.y() + ", " + c.z()
                        + " is READY! Right-click it with an empty hand.");
            } else {
                plugin.msg(p, "<yellow>Your Time Capsule at " + c.x() + ", " + c.y() + ", " + c.z() + " is ready in "
                        + duration(left) + ".");
            }
        }
        if (!any) {
            plugin.msg(p, "<gray>You haven't placed a Time Capsule. Place one on your island and wait "
                    + duration(durationMillis()) + " for a reward.");
        }
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!enabled() || !isCapsuleItem(e.getItemInHand())) {
            return;
        }
        Player p = e.getPlayer();
        Block b = e.getBlockPlaced();
        Island is = manager.islandAt(b.getLocation());
        if (is == null || !is.isMember(p.getUniqueId())) {
            e.setCancelled(true);
            plugin.msg(p, "<red>Place your Time Capsule on your own island.");
            return;
        }
        int max = Math.max(1, cfg().getInt("time-capsule.max-per-player", 1));
        long mine = capsules.values().stream().filter(c -> c.owner().equals(p.getUniqueId())).count();
        if (mine >= max) {
            e.setCancelled(true);
            plugin.msg(p, "<red>You can only have " + max + " Time Capsule" + (max == 1 ? "" : "s")
                    + " placed at a time.");
            return;
        }
        Capsule c = new Capsule(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), p.getUniqueId(),
                System.currentTimeMillis());
        capsules.put(c.key(), c);
        save();
        plugin.msg(p, "<gold>Time Capsule placed!</gold> Leave it alone for " + duration(durationMillis())
                + " (real time, even while you're offline), then right-click it with an empty hand.");
    }

    /** True if this block is a capsule that other players are allowed to break (steal) despite island protection. */
    public boolean canSteal(Block b) {
        return enabled() && cfg().getBoolean("time-capsule.steal.enabled", true) && capsules.containsKey(keyOf(b));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Capsule c = capsules.get(keyOf(e.getBlock()));
        if (c == null) {
            return;
        }
        Player p = e.getPlayer();
        boolean thief = !c.owner().equals(p.getUniqueId());
        if (thief && !cfg().getBoolean("time-capsule.steal.enabled", true)) {
            e.setCancelled(true);
            plugin.msg(p, "<red>You can't take someone else's Time Capsule here.");
            return;
        }
        capsules.remove(c.key());
        removeLabel(c.key());
        e.setDropItems(false);

        ItemStack item = createItem();
        Location l = e.getBlock().getLocation().add(0.5, 0.5, 0.5);
        if (thief && cfg().getBoolean("time-capsule.steal.direct-to-inventory", true)) {
            for (ItemStack extra : p.getInventory().addItem(item).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), extra);
            }
        } else {
            l.getWorld().dropItemNaturally(l, item);
        }

        if (!thief) {
            save();
            plugin.msg(p, "<yellow>You broke the Time Capsule, so its timer was reset. "
                    + "Pick it up and place it again to restart.");
            return;
        }
        String ownerName = Bukkit.getOfflinePlayer(c.owner()).getName();
        plugin.msg(p, "<green>You stole " + (ownerName == null ? "a" : ownerName + "'s")
                + " Time Capsule! Place it on your own island to start your own timer.");
        Player owner = Bukkit.getPlayer(c.owner());
        if (owner != null) {
            plugin.msg(owner, "<red>Your Time Capsule was stolen by " + p.getName() + "!");
        } else {
            stolenNotices.computeIfAbsent(c.owner(), k -> new ArrayList<>()).add(p.getName());
        }
        save();
        if (cfg().getBoolean("time-capsule.steal.announce", true)) {
            Bukkit.broadcast(Component.text(p.getName() + " stole " + (ownerName == null ? "a" : ownerName + "'s")
                    + " Time Capsule!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        List<String> thieves = stolenNotices.remove(e.getPlayer().getUniqueId());
        if (thieves == null || thieves.isEmpty()) {
            return;
        }
        save();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.msg(e.getPlayer(),
                "<red>While you were away, " + String.join(", ", thieves) + " stole your Time Capsule!"), 60L);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND
                || e.getClickedBlock() == null) {
            return;
        }
        ItemStack held = e.getItem();
        if (held != null && !held.getType().isAir()) {
            return; // only an empty hand opens it, so you can still build against it
        }
        Capsule c = capsules.get(keyOf(e.getClickedBlock()));
        if (c == null) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!c.owner().equals(p.getUniqueId())) {
            String name = Bukkit.getOfflinePlayer(c.owner()).getName();
            plugin.msg(p, "<red>This Time Capsule belongs to " + (name == null ? "someone else" : name) + ".");
            return;
        }
        long left = c.placedAt() + durationMillis() - System.currentTimeMillis();
        if (left > 0) {
            plugin.msg(p, "<yellow>Not ready yet - " + duration(left) + " to go.");
            return;
        }
        claim(p, c, e.getClickedBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> capsules.containsKey(keyOf(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> capsules.containsKey(keyOf(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) {
            if (capsules.containsKey(keyOf(b))) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) {
            if (capsules.containsKey(keyOf(b))) {
                e.setCancelled(true);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ claiming

    private void claim(Player p, Capsule c, Block block) {
        capsules.remove(c.key());
        removeLabel(c.key());
        save();
        block.setType(Material.AIR, false);

        ConfigurationSection rewards = cfg().getConfigurationSection("time-capsule.rewards");
        List<String> given = new ArrayList<>();
        if (rewards != null) {
            for (String key : rewards.getKeys(false)) {
                Material m = Material.matchMaterial(key);
                int amount = rewards.getInt(key, 1);
                if (m == null || amount <= 0) {
                    continue;
                }
                Map<Integer, ItemStack> left = p.getInventory().addItem(new ItemStack(m, amount));
                for (ItemStack extra : left.values()) {
                    p.getWorld().dropItemNaturally(p.getLocation(), extra);
                }
                given.add(amount + "x " + m.name().toLowerCase(Locale.ROOT).replace('_', ' '));
            }
        }
        int xp = cfg().getInt("time-capsule.xp", 0);
        if (xp > 0) {
            p.giveExp(xp);
            given.add(xp + " xp");
        }
        for (String command : cfg().getStringList("time-capsule.commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", p.getName()));
        }
        if (cfg().getBoolean("time-capsule.give-new-capsule", true)) {
            giveTo(p);
        }

        Location l = block.getLocation().add(0.5, 1.0, 0.5);
        World w = l.getWorld();
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, l, 80, 0.6, 0.8, 0.6, 0.3);
        Firework fw = w.spawn(l, Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                .withColor(Color.ORANGE, Color.YELLOW).withFade(Color.WHITE).trail(true).flicker(true).build());
        fw.setFireworkMeta(meta);
        fw.detonate();
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);

        Bukkit.broadcast(Component.text(p.getName() + " kept their Time Capsule safe for "
                + duration(durationMillis()) + " and claimed the reward!", NamedTextColor.GOLD));
        plugin.msg(p, "<green>Reward: " + (given.isEmpty() ? "nothing configured" : String.join(", ", given))
                + (cfg().getBoolean("time-capsule.give-new-capsule", true)
                ? ". You got a new capsule to start again!" : "."));
    }

    // ------------------------------------------------------------------ effects

    private void tickEffects() {
        long now = System.currentTimeMillis();
        long needed = durationMillis();
        boolean changed = false;
        for (Capsule c : new ArrayList<>(capsules.values())) {
            World w = Bukkit.getWorld(c.world());
            if (w == null || !w.isChunkLoaded(c.x() >> 4, c.z() >> 4)) {
                continue;
            }
            Block b = w.getBlockAt(c.x(), c.y(), c.z());
            if (!isCapsuleBlock(b.getType())) {
                capsules.remove(c.key());
                removeLabel(c.key());
                changed = true;
                continue;
            }
            Location l = new Location(w, c.x() + 0.5, c.y() + 1.1, c.z() + 0.5);
            updateLabel(w, c, c.placedAt() + needed - now);
            if (now - c.placedAt() >= needed) {
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, l, 6, 0.3, 0.4, 0.3, 0.05);
                w.spawnParticle(Particle.END_ROD, l, 3, 0.2, 0.5, 0.2, 0.02);
            } else {
                w.spawnParticle(Particle.ENCHANT, l, 10, 0.4, 0.5, 0.4, 0.5);
            }
        }
        if (changed) {
            save();
        }
    }
}
