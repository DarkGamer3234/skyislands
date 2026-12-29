package dev.skyislands;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

public final class IslandCommand implements TabExecutor {

    private static final List<String> SUBS = List.of(
            "home", "sethome", "color", "invite", "accept", "leave", "kick",
            "info", "level", "top", "border", "challenges", "complete", "bossbar", "capsule", "help");

    private record Invite(UUID owner, long expires) {
    }

    private final SkyIslandsPlugin plugin;
    private final IslandManager mgr;
    private final BorderTask border;

    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<UUID, Long> levelCooldown = new HashMap<>();

    private final ChallengeManager challenges;
    private final AirdropManager airdrops;

    public IslandCommand(SkyIslandsPlugin plugin, IslandManager mgr, BorderTask border,
                         ChallengeManager challenges, AirdropManager airdrops) {
        this.airdrops = airdrops;
        this.plugin = plugin;
        this.mgr = mgr;
        this.border = border;
        this.challenges = challenges;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("skyislands.admin")) {
                plugin.msg(sender, "<red>You don't have permission.");
                return true;
            }
            plugin.reloadSettings();
            plugin.msg(sender, "<green>Config reloaded.");
            return true;
        }
        if (!(sender instanceof Player p)) {
            plugin.msg(sender, "<red>Only players can use this command.");
            return true;
        }
        String sub = args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "home", "go", "h" -> home(p);
            case "sethome" -> setHome(p);
            case "color", "colour" -> color(p, args);
            case "invite" -> invite(p, args);
            case "accept" -> accept(p);
            case "leave" -> leave(p);
            case "kick" -> kick(p, args);
            case "info" -> info(p, args);
            case "level" -> level(p);
            case "top" -> top(p);
            case "border" -> toggleBorder(p);
            case "bossbar", "timer" -> airdrops.toggleBossBar(p);
            case "capsule", "timecapsule" -> {
                if (plugin.capsules() != null) {
                    plugin.capsules().status(p);
                }
            }
            case "challenges", "challenge", "ch" -> challenges.list(p);
            case "complete" -> {
                if (args.length < 2) {
                    plugin.msg(p, "<gray>Usage: /island complete [id]  (see /island challenges)");
                } else {
                    challenges.complete(p, args[1]);
                }
            }
            default -> help(p);
        }
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private Island mine(Player p) {
        Island is = mgr.getIsland(p.getUniqueId());
        if (is == null) {
            is = mgr.createIsland(p.getUniqueId(), p.getName());
            mgr.applyColor(p, is);
        }
        return is;
    }

    private boolean ownerOnly(Player p, Island is) {
        if (!is.owner.equals(p.getUniqueId())) {
            plugin.msg(p, "<red>Only the island owner can do that.");
            return false;
        }
        return true;
    }

    private static String nameOf(UUID uuid) {
        String n = Bukkit.getOfflinePlayer(uuid).getName();
        return n == null ? "unknown" : n;
    }

    // ------------------------------------------------------------------ subcommands

    private void help(Player p) {
        plugin.msg(p, "<aqua>Island commands:");
        plugin.msg(p, "<white>/is</white> - go home   <white>/is sethome</white> - set home");
        plugin.msg(p, "<white>/is color [name|#hex|random]</white> - your island's border colour");
        plugin.msg(p, "<white>/is invite|accept|leave|kick</white> - team up");
        plugin.msg(p, "<white>/is info|level|top</white> - stats   <white>/is border</white> - toggle border particles");
        plugin.msg(p, "<white>/is capsule</white> - check your Time Capsule timer");
        plugin.msg(p, "<white>/is bossbar</white> - show or hide the loot drop countdown bar");
        plugin.msg(p, "<white>/is challenges</white> - classic skyblock challenges, hand in with <white>/is complete [id]</white>");
    }

    private void home(Player p) {
        Island is = mine(p);
        if (is.resetting) {
            plugin.msg(p, "<red>Your island is being rebuilt, hang on.");
            return;
        }
        IslandManager.Spawn spawn = mgr.spawnFor(p);
        if (spawn == null) {
            return;
        }
        p.teleportAsync(spawn.location());
        if (spawn.host() != null) {
            plugin.msg(p, "<yellow>Your island was destroyed, so you were sent to <player>'s island. "
                    + "You can build there as their guest.", Placeholder.unparsed("player", spawn.host().ownerName));
        } else if (spawn.rebuilt()) {
            plugin.msg(p, "<yellow>Your island was destroyed and nobody else is around, so a fresh one was built.");
        } else {
            plugin.msg(p, "<green>Welcome home!");
        }
    }

    private void setHome(Player p) {
        Island is = mine(p);
        if (!ownerOnly(p, is)) {
            return;
        }
        if (mgr.islandAt(p.getLocation()) != is) {
            plugin.msg(p, "<red>You can only set your home on your own island.");
            return;
        }
        var l = p.getLocation();
        is.homeX = l.getX();
        is.homeY = l.getY();
        is.homeZ = l.getZ();
        is.homeYaw = l.getYaw();
        mgr.save();
        plugin.msg(p, "<green>Island home set.");
    }

    private void color(Player p, String[] args) {
        Island is = mine(p);
        if (!ownerOnly(p, is)) {
            return;
        }
        if (args.length < 2) {
            plugin.msg(p, "<gray>Usage: /island color [name|#RRGGBB|random]");
            plugin.msg(p, "<gray>Names: " + String.join(", ", ColorUtil.names()));
            return;
        }
        Integer rgb = args[1].equalsIgnoreCase("random")
                ? Integer.valueOf(ColorUtil.fromIndex(ThreadLocalRandom.current().nextInt(100_000)))
                : ColorUtil.parse(args[1]);
        if (rgb == null) {
            plugin.msg(p, "<red>Unknown colour. Use a name or a hex code like #FF8800.");
            return;
        }
        is.color = rgb;
        mgr.save();
        mgr.applyColorToAll(is);
        String hex = ColorUtil.hex(rgb);
        plugin.msg(p, "<green>Your island colour is now <color:" + hex + ">" + hex + "</color>.");
    }

    private void invite(Player p, String[] args) {
        Island is = mine(p);
        if (!ownerOnly(p, is)) {
            return;
        }
        if (args.length < 2) {
            plugin.msg(p, "<gray>Usage: /island invite [player]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg(p, "<red>That player isn't online.");
            return;
        }
        if (target.equals(p) || is.isMember(target.getUniqueId())) {
            plugin.msg(p, "<red>They're already on your island.");
            return;
        }
        if (is.size() >= plugin.getConfig().getInt("max-team-size", 4)) {
            plugin.msg(p, "<red>Your island is full.");
            return;
        }
        invites.put(target.getUniqueId(), new Invite(is.owner, System.currentTimeMillis() + 60_000L));
        plugin.msg(p, "<green>Invited <player>.", Placeholder.unparsed("player", target.getName()));
        plugin.msg(target, "<yellow><player> invited you to their island. <red>Accepting deletes your current solo island!",
                Placeholder.unparsed("player", p.getName()));
        plugin.msg(target, "<green><click:run_command:'/island accept'>[Click here or type /island accept]</click>");
    }

    private void accept(Player p) {
        Invite inv = invites.remove(p.getUniqueId());
        if (inv == null || inv.expires() < System.currentTimeMillis()) {
            plugin.msg(p, "<red>You have no pending invite.");
            return;
        }
        Island target = mgr.getIsland(inv.owner());
        if (target == null || !target.owner.equals(inv.owner())) {
            plugin.msg(p, "<red>That island no longer exists.");
            return;
        }
        if (target.size() >= plugin.getConfig().getInt("max-team-size", 4)) {
            plugin.msg(p, "<red>That island is full.");
            return;
        }
        Island current = mgr.getIsland(p.getUniqueId());
        if (current != null) {
            if (!current.owner.equals(p.getUniqueId())) {
                plugin.msg(p, "<red>Leave your current team first (/island leave).");
                return;
            }
            if (!current.members.isEmpty()) {
                plugin.msg(p, "<red>Kick your team members first.");
                return;
            }
            mgr.deleteIsland(current);
        }
        mgr.addMember(target, p.getUniqueId());
        mgr.applyColor(p, target);
        p.teleportAsync(mgr.homeOf(target));
        plugin.msg(p, "<green>You joined <player>'s island!", Placeholder.unparsed("player", target.ownerName));
        Player owner = Bukkit.getPlayer(target.owner);
        if (owner != null) {
            plugin.msg(owner, "<green><player> joined your island.", Placeholder.unparsed("player", p.getName()));
        }
    }

    private void leave(Player p) {
        Island is = mgr.getIsland(p.getUniqueId());
        if (is == null) {
            plugin.msg(p, "<red>You don't have an island.");
            return;
        }
        if (is.owner.equals(p.getUniqueId())) {
            plugin.msg(p, "<red>You own this island. Kick your members, or use /island reset.");
            return;
        }
        mgr.removeMember(is, p.getUniqueId());
        Island fresh = mgr.createIsland(p.getUniqueId(), p.getName());
        mgr.applyColor(p, fresh);
        p.teleportAsync(mgr.homeOf(fresh));
        plugin.msg(p, "<green>You left the island and got a fresh one of your own.");
        Player owner = Bukkit.getPlayer(is.owner);
        if (owner != null) {
            plugin.msg(owner, "<yellow><player> left your island.", Placeholder.unparsed("player", p.getName()));
        }
    }

    private void kick(Player p, String[] args) {
        Island is = mine(p);
        if (!ownerOnly(p, is)) {
            return;
        }
        if (args.length < 2) {
            plugin.msg(p, "<gray>Usage: /island kick [player]");
            return;
        }
        UUID victim = null;
        for (UUID m : is.members) {
            if (nameOf(m).equalsIgnoreCase(args[1])) {
                victim = m;
                break;
            }
        }
        if (victim == null) {
            plugin.msg(p, "<red>That player isn't on your island.");
            return;
        }
        mgr.removeMember(is, victim);
        plugin.msg(p, "<green>Removed <player>.", Placeholder.unparsed("player", args[1]));
        Player vp = Bukkit.getPlayer(victim);
        if (vp != null) {
            Island fresh = mgr.createIsland(victim, vp.getName());
            mgr.applyColor(vp, fresh);
            vp.teleportAsync(mgr.homeOf(fresh));
            plugin.msg(vp, "<yellow>You were removed from the island and got a fresh one.");
        }
        // Offline players get a new island automatically next time they join.
    }

    private void info(Player p, String[] args) {
        Island is = args.length >= 2 ? mgr.findByName(args[1]) : mine(p);
        if (is == null) {
            plugin.msg(p, "<red>No island found for that player.");
            return;
        }
        String hex = ColorUtil.hex(is.color);
        String members = is.members.isEmpty() ? "none"
                : is.members.stream().map(IslandCommand::nameOf).collect(Collectors.joining(", "));
        plugin.msg(p, "<gold>Island of <player>", Placeholder.unparsed("player", is.ownerName));
        plugin.msg(p, "Colour: <color:" + hex + ">" + hex + "</color>   Level: <white>" + is.level + "</white>");
        plugin.msg(p, "Members: <white><members>", Placeholder.unparsed("members", members));
    }

    private void level(Player p) {
        Island is = mine(p);
        long now = System.currentTimeMillis();
        if (levelCooldown.getOrDefault(p.getUniqueId(), 0L) > now) {
            plugin.msg(p, "<red>Slow down, try again in a few seconds.");
            return;
        }
        levelCooldown.put(p.getUniqueId(), now + 10_000L);
        int lvl = mgr.calculateLevel(is);
        plugin.msg(p, "<green>Your island level is <white>" + lvl + "</white>.");
    }

    private void top(Player p) {
        List<Island> sorted = new ArrayList<>(mgr.all());
        sorted.sort(Comparator.comparingInt((Island i) -> i.level).reversed());
        plugin.msg(p, "<gold>Top islands:");
        int rank = 1;
        for (Island is : sorted) {
            if (rank > 10) {
                break;
            }
            String hex = ColorUtil.hex(is.color);
            plugin.msg(p, "<white>" + rank + ".</white> <color:" + hex + "><player></color> <gray>- level " + is.level,
                    Placeholder.unparsed("player", is.ownerName));
            rank++;
        }
        if (sorted.isEmpty()) {
            plugin.msg(p, "<gray>No islands yet.");
        }
    }

    private void toggleBorder(Player p) {
        boolean nowHidden = border.toggleHidden(p.getUniqueId());
        plugin.msg(p, nowHidden ? "<yellow>Island border particles hidden."
                : "<green>Island border particles shown.");
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            String start = args[0].toLowerCase(Locale.ROOT);
            for (String s : SUBS) {
                if (s.startsWith(start)) {
                    out.add(s);
                }
            }
        } else if (args.length == 2) {
            String start = args[1].toLowerCase(Locale.ROOT);
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "color", "colour" -> {
                    for (String c : ColorUtil.names()) {
                        if (c.startsWith(start)) {
                            out.add(c);
                        }
                    }
                    if ("random".startsWith(start)) {
                        out.add("random");
                    }
                }
                case "complete" -> {
                    for (String id : challenges.ids()) {
                        if (id.toLowerCase(Locale.ROOT).startsWith(start)) {
                            out.add(id);
                        }
                    }
                }
                case "invite", "kick", "info" -> {
                    for (Player pl : Bukkit.getOnlinePlayers()) {
                        if (pl.getName().toLowerCase(Locale.ROOT).startsWith(start)) {
                            out.add(pl.getName());
                        }
                    }
                }
                default -> {
                }
            }
        }
        return out;
    }
}
