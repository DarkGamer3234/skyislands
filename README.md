# SkyIslands

A Paper plugin that turns a world into a void skyblock world. Every player gets their own island on first join,
and each island's border is drawn with particles in that player's colour.

**Requires:** Paper 26.4 and Java 26.

## Build

```
gradle wrapper      # once, if you want a ./gradlew
gradle build
```
The jar ends up in `build/libs/SkyIslands-1.0.0.jar`. Pushing to GitHub also builds it via Actions.

The project compiles against Paper API `26.4.build.+` and uses a Java 26 toolchain.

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
