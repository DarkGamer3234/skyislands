# SkyIslands

A Paper plugin that turns a world into a void skyblock world. Every player gets their own island on first join,
and each island's border is drawn with particles in that player's colour.

**Requires:** Paper 26.4 and Java 26.

## Build

Pushes to GitHub automatically trigger the build workflow. The compiled plugin JAR is uploaded as a workflow artifact.
You can also build locally with Gradle:

```bash
gradle build
```

The jar ends up in `build/libs/SkyIslands-1.0.0.jar`. The project compiles against Paper API `26.4.build.+`
and uses a Java 26 toolchain.

## Install

Download the `SkyIslands` artifact from the latest successful run under the repository's Actions tab.
Drop the jar in `plugins/` and start the server. By default it creates a void world called `skyblock`
and sends players there.

## Features

- Void world, spiral grid of islands (200 blocks apart by default), each with a tree and a starter chest
- Coloured particle border around every island, plus coloured names in chat/tab
- Wild islands: small random islands with loot and occasional animals
- Island protection: only members can build on a player island (`skyislands.bypass` to override)
- Teams: invite / accept / leave / kick (max size configurable)
- Void safety: falling off sends you home instead of killing you
- Island level + top list, enter/leave action-bar messages, per-player border toggle

## Commands

`/is`, `/island`, and `/sb` support home, sethome, color, invite, accept, leave, kick, info, level, top, border, and reload.
