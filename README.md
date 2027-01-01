# minecraft-super

Mods and tools for our servers. Everything for the earlier Minecraft version is in [archive/](archive/README.md).

## Ready-to-install jars (Minecraft 1.7.10, GT New Horizons)

| Jar | Mod id | SHA-256 | Side | Server needs it | Source |
| --- | --- | --- | --- | --- | --- |
| [mcbridge-0.4.0.jar](releases/mc-bridge-1.7.10/mcbridge-0.4.0.jar) | `mcbridge` | `af8e53b9b59232528abdaf6139984d13f2901fa7b494d7645b57bf9661a04974` | Client, optional on server | No (the `server_*` tools need 0.2.0 or newer on it, `move_items` 0.4.0) | [mc-bridge-1.7.10](mc-bridge-1.7.10/README.md) |
| [autodump-0.2.0.jar](releases/autodump-1.7.10/autodump-0.2.0.jar) | `autodump` | `0ebb95ca09b4e7ed9915331329c393938fd367755ee1fbbb88f466cedcb1477a` | Client, optional on server | No (longer range if it has it) | [autodump-1.7.10](autodump-1.7.10/README.md) |

`mcbridge` 0.4.0: adds `move_items`, which moves stacks between chests on the server, for ops only, **on by default** (`moveItems=false` in the server's `config/mcbridge.cfg`). It moved a stack and back on a real server on 2027-01-01.

`mcbridge` 0.3.0: adds `run_command`, which sends slash commands as you and is **on by default** (`runCommands=false` in `config/mcbridge.cfg` switches it off). `run_command` and reads from a 0.2.0 server worked in game on 2027-01-01. It includes the 0.2.1 paged scans and stored counts for big storage, which have not been run on a server. `autodump` 0.2.0 has not yet been run inside a game or on a server.
