package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lets the host choose, before the game starts, which world the islands are built in
 * (menu or /skyadmin world [name]).
 */
public final class WorldPicker implements Listener {

    private static final int KEEP_SLOT = 26;
    private static final int CREATE_SLOT = 25;

    private static final class Holder implements InventoryHolder {
        final Map<Integer, String> worlds = new HashMap<>();
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final GameManager game;

    public WorldPicker(SkyIslandsPlugin plugin, IslandManager manager, GameManager game) {
        this.plugin = plugin;
        this.manager = manager;
        this.game = game;
    }

    // ------------------------------------------------------------------ menu

    /** Tells a host who just joined to pick the world, then opens the menu. */
    public void prompt(Player p) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || manager.isStarted() || manager.isWorldConfirmed()) {
                return;
            }
            plugin.msg(p, "<yellow>Choose the world the islands will be built in. Pick one in the menu "
                    + "(<click:run_command:'/skyadmin world'><white>[reopen with /skyadmin world]</white></click>), "
                    + "or use <white>/skyadmin world [name]</white> or <white>/skyadmin world create [name]</white>.");
            open(p);
        }, 40L);
    }

    public void open(Player p) {
        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, 27, Component.text("Where should the islands go?"));
        holder.inventory = inv;

        int slot = 0;
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() != World.Environment.NORMAL || slot >= CREATE_SLOT) {
                continue;
            }
            boolean selected = w.equals(manager.world());
            boolean isVoid = WorldSetup.isVoid(w);
            ItemStack item = new ItemStack(isVoid ? Material.GRASS_BLOCK : Material.DIRT);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(Component.text(w.getName(), selected ? NamedTextColor.GREEN : NamedTextColor.WHITE)
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            lore.add(line(isVoid ? "Void world - perfect" : "Has normal terrain - islands would be built on top",
                    isVoid ? NamedTextColor.GREEN : NamedTextColor.RED));
            lore.add(line(selected ? "Currently selected" : "Click to build the islands here",
                    selected ? NamedTextColor.GREEN : NamedTextColor.GRAY));
            meta.lore(lore);
            if (selected) {
                meta.setEnchantmentGlintOverride(true);
            }
            item.setItemMeta(meta);
            holder.worlds.put(slot, w.getName());
            inv.setItem(slot++, item);
        }

        inv.setItem(CREATE_SLOT, button(Material.NAME_TAG, "Create a new void world",
                "Run /skyadmin world create [name]"));
        inv.setItem(KEEP_SLOT, button(Material.EMERALD, "Keep the current world",
                "Currently: " + manager.world().getName()));
        p.openInventory(inv);
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack button(Material m, String name, String lore) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(line(lore, NamedTextColor.GRAY)));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()
                || !p.hasPermission("skyislands.admin")) {
            return;
        }
        int slot = e.getSlot();
        if (slot == KEEP_SLOT) {
            p.closeInventory();
            keep(p);
            return;
        }
        if (slot == CREATE_SLOT) {
            p.closeInventory();
            plugin.msg(p, "<gray>Type <white>/skyadmin world create [name]</white> to make a new void world.");
            return;
        }
        String name = holder.worlds.get(slot);
        World w = name == null ? null : Bukkit.getWorld(name);
        if (w != null) {
            p.closeInventory();
            select(p, w);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ actions

    public void keep(CommandSender by) {
        manager.setWorldConfirmed(true);
        manager.save();
        plugin.msg(by, "<green>Keeping <white><world></white> for the islands.",
                Placeholder.unparsed("world", manager.world().getName()));
    }

    public void select(CommandSender by, World w) {
        if (manager.isStarted() || game.isStarting()) {
            plugin.msg(by, "<red>The game has already started. Run /skyadmin stop first to go back to the lobby, "
                    + "then pick the world.");
            return;
        }
        if (w.getEnvironment() != World.Environment.NORMAL) {
            plugin.msg(by, "<red>Pick an overworld-type world.");
            return;
        }
        List<String> problems = new ArrayList<>();
        boolean isVoid = WorldSetup.isVoid(w);

        manager.setWorld(w);
        manager.setNether(WorldSetup.netherFor(plugin, w, problems));
        manager.setWorldConfirmed(true);
        manager.save();

        plugin.msg(by, "<green>Islands will be built in <white><world></white> when you run /skyadmin start.",
                Placeholder.unparsed("world", w.getName()));
        if (!isVoid) {
            plugin.msg(by, "<red>That world is not void, so islands will sit on top of normal terrain. "
                    + "Use /skyadmin world create [name] for a fresh void world.");
        }
        for (String problem : problems) {
            plugin.msg(by, "<red>" + problem);
        }
        // Everyone waits for the start in the chosen world's lobby.
        for (Player p : Bukkit.getOnlinePlayers()) {
            game.enterLobby(p);
        }
    }

    /** Creates (or loads) a void world with this name and selects it. */
    public void create(CommandSender by, String name) {
        if (!name.matches("[A-Za-z0-9_.-]{1,40}")) {
            plugin.msg(by, "<red>Use letters, numbers, _ . and - (max 40).");
            return;
        }
        World existing = Bukkit.getWorld(name);
        if (existing != null) {
            select(by, existing);
            return;
        }
        List<String> problems = new ArrayList<>();
        plugin.msg(by, "<gray>Creating the world, this can take a moment...");
        World w = WorldSetup.createVoid(plugin, name, World.Environment.NORMAL, problems);
        if (w == null) {
            plugin.msg(by, "<red>Couldn't create that world.");
            for (String problem : problems) {
                plugin.msg(by, "<red>" + problem);
            }
            return;
        }
        select(by, w);
    }
}
