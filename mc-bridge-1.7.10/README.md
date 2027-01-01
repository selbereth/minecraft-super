# MC Bridge for 1.7.10 (GT New Horizons)

A first slice of [mc-bridge](../archive/mc-bridge) for Minecraft 1.7.10: an MCP server and Forge mod in one
jar that lets Claude see a running game, and send slash commands as you.

The jar runs on the client. Version 0.2.0 adds an **optional** server side: the same jar on a server answers
three read-only `server_*` tools, and from 0.4.0 `move_items`. Players without the mod can still join and play, and the client tools work
without it.

Tools (client): `game_status`, `get_player_view`, `get_inventory`, `get_held_item`, `take_screenshot`,
`read_log`, `list_crash_reports`, `read_crash_report`, `run_command`.

Tools (server, optional): `server_status`, `server_block`, `server_scan_region`, `move_items`. See
[SERVER-INSTALL.md](SERVER-INSTALL.md).

Not ported yet: blocks and areas on the client, entities, recipes (NEI, GregTech), quests (BetterQuesting), AE2,
controlling the player other than by slash command, and any server tool other than the four above.

## Running commands

`run_command` (0.3.0) sends one slash command from your game, as if you had typed it in chat, and returns the chat
lines that arrive in the next 1.5 seconds. It and `move_items` are the only tools that can change anything.

- **On by default.** To switch it off, set `runCommands=false` in the `client` section of your `config/mcbridge.cfg`
  and restart the game.
- It runs with your own permissions on that server. If you are op, so is the command.
- Only slash commands, at most 100 characters. It never sends chat. Client-side commands of other mods are not run.
- It needs no server mod and no server change.
- A session that was already open does not list a new tool. Reconnect the `mc-bridge` server (`/mcp`) or start a
  new session after the game has started once with the new jar.

## Server side

- Optional. Without the mod on the server, `server_status` reports `available: false` and the other tools still work.
- The server part changes nothing except through `move_items`. It loads no chunk and runs no command.
- `move_items` (0.4.0) moves up to 54 stacks per call between vanilla or trapped chests. Ops only, on by default
  (`moveItems=false` switches it off). The stack itself moves. Each move is made whole or refused: no room, chest
  open, protected, not loaded, or the slot does not hold the expected item. `dry_run` changes nothing. A stack may
  land in either half of a double chest.
- Only ops may read by default. The `[server]` section of the server's `config/mcbridge.cfg` has:
  - `enabled` (default `true`): `false` switches the server side off.
  - `allowNonOps` (default `false`): `true` lets players who are not op read any loaded block and chest.
  - `opLevel` (default `2`, range 1 to 4): the permission level that counts as op.
- Settings are read when a player joins, so an edit applies at the next join.
- A scan box holds at most 262,144 blocks. Long lists come in pages (`offset`, `next_offset`). Each player can have
  4 requests waiting, and players are served in turn.

### What gets counted

- Ordinary inventories, by slot. Stacks that several blocks share (multiblock parts) count once.
- Stored counts of Storage Drawers, JABBA barrels (linked ender barrels once), GregTech Super and Quantum Chests, and
  other "deep storage" blocks, and the items in AE2 storage cells (in drives, ME chests or any other inventory).
- Drawer controllers and slaves are skipped, so a drawer outside the box is not counted.
- Not counted: fluids, backpacks and other containers carried as items, minecarts and players' inventories.
- A block with a `warning` has counts that are incomplete or not real (vending or creative storage, or a read
  that failed).

## Status

- The jar builds. It needs Java 17 or newer, on the client and on the server. A server that runs on Java 8 cannot
  load it.
- The MCP server was run on its own: setup, `initialize`, `tools/list` and the log and crash tools work.
- Checked in a running game on 2026-12-31: `game_status`, `get_player_view`, `get_inventory`,
  `take_screenshot` and `read_log` return live data.
- Not yet tried in game: `get_held_item`, `list_crash_reports`, `read_crash_report`.
- Server reads: a chest read (one block, and a box with and without contents) and the refusals for a too large box
  and an unloaded chunk passed on a local dev server, called directly inside the server, with a Java 8 build of the
  same source. Not yet tried over the network or on a real server: `server_status`, `server_block` and
  `server_scan_region`.
- 0.2.0 has wrong item counts for Drawers, barrels and similar big storage. 0.2.1 reads their stored counts and adds
  paged scans. The 0.2.1 changes are only compiled and compared with the mods' classes: not yet run in a game.

- 0.3.0 adds `run_command`. Checked in game on 2027-01-01 with a server running the 0.2.0 server mod: `/list` and
  `/fill` were sent and their replies came back. `runCommands=false` has not been tried.
- Also on that day, `server_block` and `server_scan_region` from 0.2.0 worked over the network on a real server.

- 0.4.0 adds `move_items`. 21 checks (NBT, merges, full and double chests, refusals, dry run, non-op) passed on a
  local dev server with a Java 8 build of the server classes and a fake player. On a real server on 2027-01-01, a dry
  run and one move of an NBT stack there and back worked. Not tried live: refusals, claims, `moveItems=false`, and
  a 0.4.0 client with an older server.

## Build

With JDK 25:

```powershell
$env:VERSION = "0.4.0"; .\gradlew.bat build
```

The mod jar is `build\libs\mcbridge-0.4.0.jar` (not the `-dev` or `-sources` one). The version also
lives in `McBridge.VERSION`; keep the two the same.

## Install

Put the jar in the instance's `mods\` folder, start the game once, then open Claude Code in the instance
folder and approve the `mc-bridge` server.

For the optional server side, see [SERVER-INSTALL.md](SERVER-INSTALL.md).

The files under `src/main/java/dev/mcbridge/mcp/` are copied from `mc-bridge`, with changes for the
older Gson that 1.7.10 ships.
