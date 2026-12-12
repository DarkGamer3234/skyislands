# SkyIslands

A Paper plugin that turns a world into a void skyblock world. Every player gets their own island on first join,
and each island's border is drawn with particles in that player's colour.

**Requires:** Paper 26.4 (26.1+ should work), Java 25.

## Build

```
gradle wrapper      # once, if you want a ./gradlew
gradle build
```
The jar ends up in `build/libs/SkyIslands-1.0.0.jar`. Pushing to GitHub also builds it via Actions.

If `26.4.build.+` can't be resolved, change `paperVersion` in `gradle.properties`.

## Install

Drop the jar in `plugins/` and start the server. By default it creates a void world called `skyblock`
and sends players there.

**Want your MAIN world to be skyblock?** Add this to `bukkit.yml`, set `world-name: world` in
`plugins/SkyIslands/config.yml`, and use a fresh world folder:

```yaml
worlds:
  world:
    generator: SkyIslands
```

If you use the main-world setup, also add the nether (default name is `<world>_nether`):

```yaml
worlds:
  world:
    generator: SkyIslands
  world_nether:
    generator: SkyIslands
```

## Host controls (`/skyadmin`, aliases `/sa`, `/sbadmin`; permission `skyislands.admin`)

| Command | What it does |
|---|---|
| `/sa start` | Runs the start animation (hype, 3-2-1, GO, everyone flies to their island) and begins the game |
| `/sa stop` | Sends everyone back to the spectator lobby |
| `/sa stats [player]` | Distance travelled, blocks broken/placed, most-broken blocks |
| `/sa cam [player]` | Spectate a player (no name = stop) |
| `/sa preview nether` | Preview the first-time nether intro on yourself |
| `/sa cine rec <name>` | Record your own flight, then `/sa cine save` |
| `/sa cine new <name>` / `add [seconds]` / `undo` / `save` | Place keyframes instead |
| `/sa cine play <name> [all\|player]` / `stop [all]` | Play or stop a cinematic |
| `/sa cine list` / `info <name>` / `delete <name>` | Manage cinematics |

To change the prefix, edit the `aliases` of `skyadmin` in `plugin.yml`.

**Lobby:** until `/sa start`, everyone who joins is put in spectator and watches a looping overworld scene and
nether scene (floating island, sun, clouds, portal, fire, ash...). Non-admins ride an automatic orbit camera.

**Cinematics:** record with `/sa cine rec <name>`, fly your shot, `/sa cine save`. A cinematic called `intro` is played
instead of the built-in start animation, and one called `lobby` replaces the lobby orbit camera.
Files are in `plugins/SkyIslands/cinematics/`.

**Tracking:** once the game has started, `plugins/SkyIslands/tracking/` gets `movement.csv` (sampled positions),
`blocks.csv` (every block broken/placed) and `stats.yml`.

**Nether intro:** the first time each player enters the nether they get a short title, sound and flame animation.

## Features

- Void nether linked to the overworld by normal portals (8:1 coordinates). It has random wild islands with
  nether loot. Portals are built on a small obsidian platform if there's nothing to stand on.

- Void world, spiral grid of islands (200 blocks apart by default), each with a tree and a starter chest
- Coloured particle border around every island (visible to everyone nearby), plus coloured names in chat/tab
- Wild islands: small random islands (grass, sand, stone with ores, snow, mushroom, treasure) appear in newly
  generated chunks as you explore, usually with a chest of random loot and sometimes animals
- Island protection: only members can build on a player island (`skyislands.bypass` to override); everywhere else is free
- Teams: invite / accept / leave / kick (max size configurable)
- Void safety: falling off sends you home instead of killing you
- Island level + top list, enter/leave action-bar messages, per-player border toggle

## Commands (`/island`, `/is`, `/sb`)

| Command | What it does |
|---|---|
| `/is` / `/is home` | Teleport home |
| `/is sethome` | Set your island home (owner) |
| `/is color <name\|#hex\|random>` | Change your border / name colour (owner) |
| `/is invite <player>` / `accept` / `leave` / `kick <player>` | Teams |
| `/is info [player]` / `level` / `top` | Stats |
| `/is border` | Toggle border particles for yourself |
| `/is reload` | Reload config (`skyislands.admin`) |

## Notes

- Don't change `island-spacing` once islands exist.
- Wild islands only spawn in chunks generated after the plugin is installed, and are tuned under `wild-islands` in the config.
- Explosions and nether/end portals are not handled specially.
- Data is stored in `plugins/SkyIslands/data.yml`.
