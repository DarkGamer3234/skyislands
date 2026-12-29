package dev.skyislands;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Host controls: /skyadmin start|stop|cine|stats|preview|cam */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("start", "stop", "cine", "stats", "preview", "cam", "world", "airdrop", "trader", "capsule", "help");
    private static final List<String> CINE_SUBS = List.of(
            "rec", "new", "add", "undo", "save", "cancel", "play", "stop", "list", "info", "delete");

    private final SkyIslandsPlugin plugin;
    private final GameManager game;
    private final CinematicManager cine;
    private final TrackingManager tracking;
    private final AirdropManager airdrops;
    private final WorldPicker picker;
    private final TraderManager traders;

    public AdminCommand(SkyIslandsPlugin plugin, GameManager game, CinematicManager cine, TrackingManager tracking,
                        AirdropManager airdrops, WorldPicker picker, TraderManager traders) {
        this.picker = picker;
        this.traders = traders;
        this.plugin = plugin;
        this.game = game;
        this.cine = cine;
        this.tracking = tracking;
        this.airdrops = airdrops;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> game.start(sender);
            case "stop" -> game.stop(sender);
            case "stats" -> tracking.report(sender,
                    args.length > 1 ? args[1] : (sender instanceof Player p ? p.getName() : null));
            case "cine", "cinematic" -> cine(sender, args);
            case "preview" -> preview(sender, args);
            case "cam" -> cam(sender, args);
            case "world" -> worldCmd(sender, args);
            case "airdrop" -> {
                Player p = needPlayer(sender);
                if (p != null) {
                    AirdropManager.Tier tier = null;
                    if (args.length > 1) {
                        try {
                            tier = AirdropManager.Tier.valueOf(args[1].toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException e) {
                            plugin.msg(p, "<red>Tiers: supply, rare, legendary, farmer, miner");
                            return true;
                        }
                    }
                    if (!airdrops.drop(p, tier)) {
                        plugin.msg(p, "<red>Couldn't find a free spot, try again.");
                    }
                }
            }
            case "capsule" -> capsuleCmd(sender, args);
            case "trader" -> {
                Player p = needPlayer(sender);
                if (p != null && !traders.spawn(p)) {
                    plugin.msg(p, "<red>Couldn't find a free spot, try again.");
                }
            }
            default -> help(sender);
        }
        return true;
    }

    private void help(CommandSender s) {
        plugin.msg(s, "<aqua>Host commands:");
        plugin.msg(s, "<white>/skyadmin start</white> - run the start animation and begin the game");
        plugin.msg(s, "<white>/skyadmin stop</white> - send everyone back to the spectator lobby");
        plugin.msg(s, "<white>/skyadmin stats [player]</white> - distance walked and blocks broken");
        plugin.msg(s, "<white>/skyadmin cam [player]</white> - spectate a player (no name = stop)");
        plugin.msg(s, "<white>/skyadmin world [name]</white> - choose which world the islands are built in (before start)");
        plugin.msg(s, "<white>/skyadmin airdrop [supply|rare|legendary|farmer|miner]</white> - drop a loot island near you now");
        plugin.msg(s, "<white>/skyadmin capsule give [player]</white> - give someone a Time Capsule");
        plugin.msg(s, "<white>/skyadmin trader</white> - set up a wandering trader island near you");
        plugin.msg(s, "<white>/skyadmin preview nether</white> - preview the nether intro on yourself");
        plugin.msg(s, "<white>/skyadmin cine</white> - make cinematics (rec, new, add, save, play, list...)");
        plugin.msg(s, "<gray>Cinematics named <white>intro</white> replace the start animation and <white>lobby</white> "
                + "loops in the lobby.");
    }

    private void capsuleCmd(CommandSender s, String[] args) {
        TimeCapsuleManager caps = plugin.capsules();
        if (caps == null || args.length < 2 || !args[1].equalsIgnoreCase("give")) {
            plugin.msg(s, "<gray>Usage: /skyadmin capsule give [player]");
            return;
        }
        Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : (s instanceof Player p ? p : null);
        if (target == null) {
            plugin.msg(s, "<red>Say which online player should get it.");
            return;
        }
        caps.giveTo(target);
        plugin.msg(s, "<green>Gave a Time Capsule to " + target.getName() + ".");
    }

    private void worldCmd(CommandSender s, String[] args) {
        if (args.length < 2) {
            if (s instanceof Player p) {
                picker.open(p);
            } else {
                worldInfo(s);
            }
            return;
        }
        String sub = args[1];
        if (sub.equalsIgnoreCase("info")) {
            worldInfo(s);
        } else if (sub.equalsIgnoreCase("keep")) {
            picker.keep(s);
        } else if (sub.equalsIgnoreCase("create")) {
            if (args.length < 3) {
                plugin.msg(s, "<gray>Usage: /skyadmin world create [name]");
            } else {
                picker.create(s, args[2]);
            }
        } else {
            org.bukkit.World w = Bukkit.getWorld(sub);
            if (w == null) {
                plugin.msg(s, "<red>No loaded world called that. Use /skyadmin world create [name] to make or load one.");
            } else {
                picker.select(s, w);
            }
        }
    }

    /** Diagnose "my world isn't void". */
    private void worldInfo(CommandSender s) {
        org.bukkit.World w = plugin.skyWorld();
        if (w == null) {
            plugin.msg(s, "<red>The skyblock world isn't loaded.");
            return;
        }
        boolean isVoid = WorldSetup.isVoid(w);
        plugin.msg(s, "World <white>" + w.getName() + "</white>: "
                + (isVoid ? "<green>void (OK)" : "<red>NOT void - it has normal terrain"));
        for (String problem : plugin.problems()) {
            plugin.msg(s, "<red>" + problem);
        }
        if (!isVoid && plugin.problems().isEmpty()) {
            plugin.msg(s, "<yellow>Stop the server, delete this world's folder and start again.");
        }
    }

    private Player needPlayer(CommandSender s) {
        if (s instanceof Player p) {
            return p;
        }
        plugin.msg(s, "<red>Only players can do that.");
        return null;
    }

    private void preview(CommandSender s, String[] args) {
        Player p = needPlayer(s);
        if (p == null) {
            return;
        }
        if (args.length > 1 && args[1].equalsIgnoreCase("nether")) {
            game.netherIntro(p);
        } else {
            plugin.msg(p, "<gray>Usage: /skyadmin preview nether");
        }
    }

    private void cam(CommandSender s, String[] args) {
        Player p = needPlayer(s);
        if (p == null) {
            return;
        }
        if (args.length < 2) {
            p.setSpectatorTarget(null);
            plugin.msg(p, "<yellow>Stopped spectating.");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg(p, "<red>That player isn't online.");
            return;
        }
        p.setGameMode(GameMode.SPECTATOR);
        p.setSpectatorTarget(target);
        plugin.msg(p, "<green>Spectating " + target.getName() + ". Sneak to leave, or /skyadmin cam to stop.");
    }

    private void cine(CommandSender s, String[] args) {
        String sub = args.length < 2 ? "help" : args[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "rec", "record" -> {
                Player p = needPlayer(s);
                if (p != null) {
                    if (args.length < 3) {
                        plugin.msg(p, "<gray>Usage: /skyadmin cine rec [name]");
                    } else {
                        cine.beginRecording(p, args[2]);
                    }
                }
            }
            case "new" -> {
                Player p = needPlayer(s);
                if (p != null) {
                    if (args.length < 3) {
                        plugin.msg(p, "<gray>Usage: /skyadmin cine new [name]");
                    } else {
                        cine.beginKeyframes(p, args[2]);
                    }
                }
            }
            case "add" -> {
                Player p = needPlayer(s);
                if (p != null) {
                    double seconds = 3.0;
                    if (args.length > 2) {
                        try {
                            seconds = Double.parseDouble(args[2]);
                        } catch (NumberFormatException e) {
                            plugin.msg(p, "<red>Seconds must be a number.");
                            return;
                        }
                    }
                    cine.addKeyframe(p, seconds);
                }
            }
            case "undo" -> {
                Player p = needPlayer(s);
                if (p != null) {
                    cine.undo(p);
                }
            }
            case "save" -> {
                Player p = needPlayer(s);
                if (p != null) {
                    cine.save(p);
                }
            }
            case "cancel" -> {
                Player p = needPlayer(s);
                if (p != null) {
                    cine.cancel(p);
                }
            }
            case "play" -> play(s, args);
            case "stop" -> {
                if (args.length > 2 && args[2].equalsIgnoreCase("all")) {
                    cine.stopAll();
                    plugin.msg(s, "<yellow>Stopped all cinematics.");
                } else {
                    Player p = needPlayer(s);
                    if (p != null) {
                        cine.stopPlayback(p);
                    }
                }
            }
            case "list" -> plugin.msg(s, cine.names().isEmpty() ? "<gray>No cinematics yet."
                    : "<gray>Cinematics: <white>" + String.join(", ", cine.names()));
            case "info" -> {
                Cinematic c = args.length > 2 ? cine.get(args[2]) : null;
                if (c == null) {
                    plugin.msg(s, "<red>Unknown cinematic.");
                } else {
                    cine.info(s, c);
                }
            }
            case "delete" -> {
                if (args.length < 3 || !cine.delete(args[2])) {
                    plugin.msg(s, "<red>Unknown cinematic.");
                } else {
                    plugin.msg(s, "<yellow>Deleted.");
                }
            }
            default -> {
                plugin.msg(s, "<aqua>Cinematics - easiest way:");
                plugin.msg(s, "<white>/skyadmin cine rec [name]</white> then fly your shot, then <white>cine save</white>.");
                plugin.msg(s, "Or place points: <white>cine new [name]</white>, <white>cine add [seconds]</white> at each "
                        + "spot, <white>cine undo</white>, <white>cine save</white>.");
                plugin.msg(s, "<white>cine play [name] [all|player]</white>, <white>cine stop [all]</white>, "
                        + "<white>cine list|info|delete</white>.");
            }
        }
    }

    private void play(CommandSender s, String[] args) {
        if (args.length < 3) {
            plugin.msg(s, "<gray>Usage: /skyadmin cine play [name] [all|player]");
            return;
        }
        Cinematic c = cine.get(args[2]);
        if (c == null) {
            plugin.msg(s, "<red>Unknown cinematic.");
            return;
        }
        List<Player> targets = new ArrayList<>();
        if (args.length > 3) {
            if (args[3].equalsIgnoreCase("all")) {
                targets.addAll(Bukkit.getOnlinePlayers());
            } else {
                Player t = Bukkit.getPlayerExact(args[3]);
                if (t == null) {
                    plugin.msg(s, "<red>That player isn't online.");
                    return;
                }
                targets.add(t);
            }
        } else if (s instanceof Player p) {
            targets.add(p);
        } else {
            plugin.msg(s, "<red>Say who should watch: /skyadmin cine play [name] [all|player]");
            return;
        }
        plugin.msg(s, "<green>Playing for " + targets.size() + " player(s). Stop with /skyadmin cine stop.");
        cine.play(c, targets, true, null);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            addMatching(out, SUBS, args[0]);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("cine")) {
            addMatching(out, CINE_SUBS, args[1]);
        } else if (args.length == 3 && args[0].equalsIgnoreCase("cine")
                && List.of("play", "info", "delete").contains(args[1].toLowerCase(Locale.ROOT))) {
            addMatching(out, new ArrayList<>(cine.names()), args[2]);
        } else if (args.length == 4 && args[0].equalsIgnoreCase("cine") && args[1].equalsIgnoreCase("play")) {
            out.add("all");
            for (Player p : Bukkit.getOnlinePlayers()) {
                out.add(p.getName());
            }
            out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(args[3].toLowerCase(Locale.ROOT)));
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("stats") || args[0].equalsIgnoreCase("cam"))) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add(p.getName());
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("world")) {
            List<String> options = new ArrayList<>(List.of("info", "keep", "create"));
            for (org.bukkit.World w : Bukkit.getWorlds()) {
                if (w.getEnvironment() == org.bukkit.World.Environment.NORMAL) {
                    options.add(w.getName());
                }
            }
            addMatching(out, options, args[1]);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("airdrop")) {
            addMatching(out, List.of("supply", "rare", "legendary", "farmer", "miner"), args[1]);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("preview")) {
            addMatching(out, List.of("nether"), args[1]);
        }
        return out;
    }

    private static void addMatching(List<String> out, List<String> options, String start) {
        String s = start.toLowerCase(Locale.ROOT);
        for (String o : options) {
            if (o.startsWith(s)) {
                out.add(o);
            }
        }
    }
}
