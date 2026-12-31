# Installing Auto Dump 0.2.0 on the server

For whoever (person or agent) manages a GT New Horizons (Minecraft 1.7.10) server.

The mod is optional. Players without it can still join and play. Players who have it can dump into chests up to
20 blocks away.

## File

- [autodump-0.2.0.jar](https://raw.githubusercontent.com/selbereth/minecraft-super/main/releases/autodump-1.7.10/autodump-0.2.0.jar)
- SHA-256: `0ebb95ca09b4e7ed9915331329c393938fd367755ee1fbbb88f466cedcb1477a`
- Needs Java 17 or newer.

## Install

1. Check the download against the SHA-256 above.
2. Stop the server.
3. Back up the world and the `mods/` folder.
4. Remove any other `autodump-*.jar` from `mods/`, then copy in `autodump-0.2.0.jar`.
5. Start the server and check the log for errors that mention `autodump`.

## Settings

The first start creates `config/autodump.cfg`. In its `server` section, `maxRange` (default 20) is the farthest
any player can dump to. `0` turns the server side off. Nothing else needs editing: each player's own settings are
used, limited by `maxRange`.

## Test

With the same jar on a player's game, rejoin, stand more than 8 blocks (and at most 20) from a chest that already
holds an item the player is carrying, and press Ctrl+Q. The item should move, with no chest screen opening, and
chat should show how many items moved.

Also check that a player without the mod can join, and that a player cannot dump into another team's claimed chunk.

## Undo

Stop the server, remove the jar from `mods/` and start it again.

## Status

The jar builds. It has not yet been run on a server or in a game, so try it when a restart and a rollback are
convenient. A lock that a mod only checks when a chest is actually opened is not checked by the server side.
