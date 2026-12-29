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

## Install (important: do this in order)

1. Stop the server. **Delete the world folder(s)**: `world` (on Paper 26.1+ the nether and end live inside it).
   A world's terrain is fixed once it's generated, so an old world will never become void.
2. Drop `SkyIslands-3.2.4.jar` in `plugins/`.
3. Start the server. On first start the plugin adds `generator: SkyIslands` for your main world and its nether to
   `bukkit.yml` itself (backup: `bukkit.yml.bak`) and applies it to that same start. If the console says a restart
   is needed instead, delete the world folder again and start once more.
4. Check the console: it prints `Overworld: 'world' void=true`. Or run `/skyadmin world` in game.

If the main world isn't void the plugin tells you why in the console and to admins on join, and (by default) runs in a
separate void world called `skyblock` so you can still play meanwhile.

## Host controls (`/skyadmin`, aliases `/sa`, `/sbadmin`; permission `skyislands.admin`)

| Command | What it does |
|---|---|
| `/sa start` | Runs the start animation (hype, 3-2-1, GO, everyone flies to their island) and begins the game |
| `/sa world` | Opens a menu to choose which world the islands are built in (before the game starts) |
| `/sa world <name>` / `create <name>` / `keep` | Pick a loaded world, create or load a void world, or keep the current one |
| `/sa stop` | Sends everyone back to the spectator lobby |
| `/sa stats [player]` | Distance travelled, blocks broken/placed, most-broken blocks |
| `/sa cam [player]` | Spectate a player (no name = stop) |
| `/sa preview nether` | Preview the first-time nether intro on yourself |
| `/sa cine rec <name>` | Record your own flight, then `/sa cine save` |
| `/sa cine new <name>` / `add [seconds]` / `undo` / `save` | Place keyframes instead |
| `/sa cine play <name> [all\|player]` / `stop [all]` | Play or stop a cinematic |
| `/sa cine list` / `info <name>` / `delete <name>` | Manage cinematics |

To change the prefix, edit the `aliases` of `skyadmin` in `plugin.yml`.

**Choosing the world:** the first time a host joins before the game has started, a menu asks which world the
islands should be built in (it also marks which worlds are void). The choice is saved. If the world folder gets replaced
(or islands are saved but missing from the world), the plugin drops back to the lobby, and `/sa start` rebuilds every
player's island.

**Lobby:** until `/sa start`, everyone who joins is put in spectator and watches a looping overworld scene and
nether scene (floating island, sun, clouds, portal, fire, ash...). Non-admins ride an automatic orbit camera.

**Cinematics:** record with `/sa cine rec <name>`, fly your shot, `/sa cine save`. A cinematic called `intro` is played
instead of the built-in start animation, and one called `lobby` replaces the lobby orbit camera.
Files are in `plugins/SkyIslands/cinematics/`.

**Tracking:** once the game has started, `plugins/SkyIslands/tracking/` gets `movement.csv` (sampled positions),
`blocks.csv` (every block broken/placed) and `stats.yml`.

**Nether intro:** the first time each player enters the nether they get a short title, sound and flame animation.

## Stealing Time Capsules (3.2.4)

Capsules can be stolen: anyone can break a capsule on another player's island (island protection doesn't apply to it) and
keep the item. The owner is told (or when they next log in), the server is told, and the thief has to place it on their
own island to start the 3 days from zero. Turn it off or tune it under `time-capsule.steal` in `config.yml`.

## Fixes in 3.2.3

- Wandering traders now reliably leave: the trader, the llamas and the island all disappear when their time is up (with a
  1 minute warning), even after a server restart. A camp's timer is saved in `traders.yml`.
- Tamed pets that fall into the void are teleported back to their owner (`pets.void-rescue`).

## Resource pack (optional)

`TimeCapsule-ResourcePack.zip` re-textures reinforced deepslate (the Time Capsule block) with a custom look. Host it
at a direct download link and set `resource-pack`, `resource-pack-sha1` and `require-resource-pack` in
`server.properties`. To give the inventory item its own model, set `time-capsule.item-model` in `config.yml`.

## What's new in 3.2

- **Time Capsule:** a special block, reinforced deepslate by default (you can't get it in survival), or a custom head
  texture via `head-texture`, with a floating timer above it. Place it on your island and leave it there for 3 real
  days (offline time counts), then right-click it with an empty hand to claim diamonds, golden apples, xp and more.
  Breaking it resets the timer. Everyone gets one when the game starts; `/island capsule` shows the timer and
  `/skyadmin capsule give [player]` hands one out. Time, block and rewards are in `config.yml` under `time-capsule`.

## What's new in 3.1

- **Loot drop timer:** a boss bar shows the time until the next drop (then switches to "landing in Ns" once one is
  inbound). Each player can hide it with `/island bossbar`, and you can turn it off for everyone with
  `airdrops.bossbar: false` in `config.yml` (then `/island reload`).

## What's new in 3.0

- **Loot drops with tiers:** supply, rare, legendary (guarded by pillagers), plus a farmer's crate (seeds, saplings, spawn
  eggs) and a miner's crate (ores, tools). Each is announced "inbound" with a light beam visible from far away, then
  lands near a random player. `/skyadmin airdrop [tier]` triggers one.
- **Wandering trader island:** every 45 minutes a trader with two llamas camps on a little island for 15 minutes
  (`/skyadmin trader`).
- **Challenges:** 12 classic skyblock challenges with one-time rewards (`/island challenges`, `/island complete [id]`),
  fully editable in `config.yml`.
- **Six more island types:** jungle, cherry grove, swamp, badlands, lush cave and crumbling stone ruins. Islands now hang
  roots and spore blossoms underneath, and about 6% of wild islands are huge "grand" islands that always have a chest.

## Vanilla-feeling extras

- **Classic starter island:** a natural grass island with a sand patch, an oak tree, bedrock under the middle and the
  traditional skyblock chest (ice, lava bucket, bone meal, melon slice, pumpkin seeds, sugar cane, cactus, mushrooms,
  sapling). Change the contents under `starter-chest` in `config.yml`.
- **Destroyed islands:** if your island is wrecked, you respawn or fall back onto a random other player's island and can
  build there as their guest until yours is back (or get a fresh one if you're alone).
- **Wild islands** now look natural and come in many types: meadows, oases, ore rocks, snowy firs, mushroom isles, ponds
  with fish and frogs, tiny villages with a working villager, monster-spawner dungeons and treasure rocks; in the nether
  netherrack, soul sand (with nether wart), blackstone and blaze-spawner fortresses.
- **Airdrops:** every 20 minutes a loot island with a light beam appears near a random player, announced in chat
  (`/skyadmin airdrop` to trigger one).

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
| `/is bossbar` | Show or hide the loot drop countdown bar |
| `/is challenges` / `complete <id>` | Classic skyblock challenges with rewards |
| `/is reload` | Reload config (`skyislands.admin`) |

## Notes

- Don't change `island-spacing` once islands exist.
- Wild islands only spawn in chunks generated after the plugin is installed, and are tuned under `wild-islands` in the config.
- Explosions and nether/end portals are not handled specially.
- Data is stored in `plugins/SkyIslands/data.yml`.
