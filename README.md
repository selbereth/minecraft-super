# minecraft-super

Mods and tools for our servers. Everything for the earlier Minecraft version is in [archive/](archive/README.md).

## Ready-to-install jars (Minecraft 1.7.10, GT New Horizons)

| Jar | Mod id | SHA-256 | Side | Server needs it | Source |
| --- | --- | --- | --- | --- | --- |
| [mcbridge-0.5.0.jar](releases/mc-bridge-1.7.10/mcbridge-0.5.0.jar) | `mcbridge` | `9d32a9aeedaddcd43fe9031cc57fad4f5bfb13332e3e3800cef618953744564b` | Client, optional on server | No (the `server_*` tools need 0.2.0 or newer on it, `move_items` 0.4.0) | [mc-bridge-1.7.10](mc-bridge-1.7.10/README.md) |
| [autodump-0.2.0.jar](releases/autodump-1.7.10/autodump-0.2.0.jar) | `autodump` | `0ebb95ca09b4e7ed9915331329c393938fd367755ee1fbbb88f466cedcb1477a` | Client, optional on server | No (longer range if it has it) | [autodump-1.7.10](autodump-1.7.10/README.md) |
| [findit-1.4.9-group.1.jar](releases/findit-1.7.10/findit-1.4.9-group.1.jar) | `findit` | `10a2a281616b5d8b3e404f0553d1df791465fd708e6da8b985284e2204a06383` | Client, optional on server | No (without it there, a group search finds only the item shown) | [findit-1.7.10](findit-1.7.10/README.md) |

`mcbridge` 0.5.0: Claude can now play the character: `use_screen` clicks, drags, types and scrolls in menus, inventories and mod screens, `control_player` moves, looks, uses and walks to a block, and `stop_player` stops it. **Off by default**: set `playerControl=true` in the `client` section of `config/mcbridge.cfg` and restart the game. Stop key: Backspace (rebindable). In GT New Horizons on 2027-01-01, menu and inventory clicks, shift-click, NEI search and recipes, a crafting table, a ModularUI 2 settings screen, look, walk, jump, `go_to` and `stop_player` worked. Holding sneak had no effect in that test; this jar has a fix that has **not** been run in any game. **Not tried:** the stop key itself, GregTech machine and AE2 screens, mining and placing in the pack, and the last change in this jar (a short pause before a click, so that ModularUI screens register what is under the pointer). Details in [mc-bridge-1.7.10](mc-bridge-1.7.10/README.md#player-control).

`mcbridge` 0.4.0: adds `move_items`, which moves stacks between chests on the server, for ops only, **on by default** (`moveItems=false` in the server's `config/mcbridge.cfg`). It moved a stack and back on a real server on 2027-01-01.

`mcbridge` 0.3.0: adds `run_command`, which sends slash commands as you and is **on by default** (`runCommands=false` in `config/mcbridge.cfg` switches it off). `run_command` and reads from a 0.2.0 server worked in game on 2027-01-01. It includes the 0.2.1 paged scans and stored counts for big storage, which have not been run on a server. `autodump` 0.2.0 has not yet been run inside a game or on a server.

`findit` 1.4.9-group.1: a patched copy of the pack's FindIt 1.4.9. T on a collapsed NEI group finds any item of that group. The updater installs it only over FindIt 1.4.9. A dedicated server and a client both start with it and the client joins, but group search itself has **not been tried in game** yet.
