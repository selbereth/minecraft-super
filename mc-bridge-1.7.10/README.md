# MC Bridge for 1.7.10 (GT New Horizons)

A first slice of [mc-bridge](../archive/mc-bridge) for Minecraft 1.7.10: an MCP server and Forge mod in one
jar that lets Claude see a running game, and send slash commands as you.

The jar runs on the client. Version 0.2.0 adds an **optional** server side: the same jar on a server answers
three read-only `server_*` tools, and from 0.4.0 `move_items`. Players without the mod can still join and play, and the client tools work
without it.

Tools (client): `game_status`, `get_player_view`, `get_inventory`, `get_held_item`, `take_screenshot`,
`read_log`, `list_crash_reports`, `read_crash_report`, `run_command`, and, from 0.5.0,
`control_player`, `use_screen`, `stop_player` (see [Player control](#player-control)).

Tools (server, optional): `server_status`, `server_block`, `server_scan_region`, `move_items`. See
[SERVER-INSTALL.md](SERVER-INSTALL.md).

Not ported yet: blocks and areas on the client, entities, recipes (NEI, GregTech), quests (BetterQuesting), AE2,
and any server tool other than the four above.

## Running commands

`run_command` (0.3.0) sends one slash command from your game, as if you had typed it in chat, and returns the chat
lines that arrive in the next 1.5 seconds. It, `move_items` and player control are the only tools that can change
anything.

- **On by default.** To switch it off, set `runCommands=false` in the `client` section of your `config/mcbridge.cfg`
  and restart the game.
- It runs with your own permissions on that server. If you are op, so is the command.
- Only slash commands, at most 100 characters. It never sends chat. Client-side commands of other mods are not run.
- It needs no server mod and no server change.
- A session that was already open does not list a new tool. Reconnect the `mc-bridge` server (`/mcp`) or start a
  new session after the game has started once with the new jar.

## Player control

Added in 0.5.0 (see [Status](#status) for what was tried). Client only: it needs no server mod and no server
change.

**Off by default.** To switch it on, set `playerControl=true` in the `client` section of `config/mcbridge.cfg` and
restart the game. While it is off, `control_player` and `use_screen` refuse.

**Stop key:** Backspace by default (Options, Controls, "MC Bridge"). It ends the running action and releases every
key and button, also with a screen open. While an action runs, "MC Bridge is controlling you" is shown on screen.
`stop_player` and `mcbridge/DISABLE` stop it too.

- `control_player`: movement keys, sneak, sprint, jump, attack and use (held or one click), turning or `look_at` a
  point, hotbar slot, drop, open the inventory, press any key binding, and `go_to {x,y,z,range,sprint}`.
- `go_to` walks, steps, jumps, drops at most 3 blocks and swims, over loaded chunks. It never digs, places or opens
  doors, and treats unknown modded blocks as obstacles. It reports `arrived`, `no path`, `unloaded` or `stuck`.
- `use_screen`: click, drag, move, scroll, key, text, wait and inventory `slot` clicks, with Shift, Ctrl and Alt.
  A click with `double: true`
  is a double click. Replies list the screen's vanilla buttons, text fields and slots. It also works on the main menu. Widgets that
  mods draw themselves (ModularUI, NEI, AE2 panels) are not listed: take a screenshot and click their position.
- `stop_player`: stop at once.

Limits:

- One action at a time. `control_player` holds at most 600 ticks (30 s), `use_screen` takes at most 50 steps and 600
  ticks, `go_to` at most 6000 ticks (5 min). A call waits up to 10 s; `control_player {"wait":true}` waits longer.
- It ends on death, on leaving the world (unless it is menu input) and, for movement and `go_to`, when a screen opens.
- It never uses the system's mouse or keyboard and does not need window focus.
- With `runCommands=false`, `use_screen` refuses Enter on a chat line starting `/` and clicks on chat lines that run
  a command. Buttons of other mods that send commands themselves are not covered.
- Holding `sneak` or `sprint` also makes the bound Shift, Ctrl or Alt key read as down, which the Controlling mod
  (in GT New Horizons) requires. Not yet tried in game. Mod hotkeys that are a combination, such as Ctrl and a letter,
  may not respond to `press_binding`.
- With the window in the background, the game opens its pause menu between actions. The next action closes it.
- In a screen, `slot` replies and screenshots show where things are. A drag from a filled slot with an empty cursor
  leaves the stack on the cursor, as a real mouse does; click the target slot to put it down.
- `press_binding` presses the binding and sends Forge's input event. A mod hotkey that reads the keyboard directly
  does not see it; try a `use_screen` `key` step.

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

- Player control was tried on 2027-01-01 over MCP in a dev client (LWJGL 2, Java 8 build of the same source, vanilla
  only): menu and world creation clicks, typing, inventory, chest, crafting table and creative screens (left, right,
  shift, double and middle clicks, drags, scroll, keys), chat, `slot` steps, movement, jump, look, mine, place,
  `stop_player`, `go_to`, the notice, off by default, and menus and mining with the window unfocused. Not tried:
  lwjgl3ify, mod screens and the stop key (see the next two points for what came later).
- GT New Horizons (lwjgl3ify 3.1.0, window unfocused, real server) on 2027-01-01: pause menu, death screen
  (Respawn), inventory clicks (coordinates and `slot`), right and shift clicks, a crafting table, NEI search, recipe
  view and page scroll, the inventory sort settings (ModularUI 2), opening the inventory, look, walk, jump, `go_to`,
  `stop_player`, the notice. Sneak failed. The cause, found in the code of the mods and of SDL: Controlling ignores a
  binding on Shift or Ctrl unless the keyboard reads it as down, and SDL releases an injected Shift at every frame.
  The jar now holds the key and re-holds it just before the player moves; this has not been tried in any game at that point (see below). The first ModularUI click after the pointer moved hit the widget under the
  old position; the jar now waits 2 ticks before a press or scroll, which has **not** been tried in game. Not tried:
  the stop key, GregTech machine and AE2 screens, drag splitting, mining, placing and attacking in the pack.
- GT New Horizons, 0.5.0, window unfocused, real server, on 2027-01-01: sneak now works (1.3 blocks against 4.3
  walking in 20 ticks), a ModularUI 2 tab click with no earlier move, drag splitting (9 into 3, 3, 3), a GregTech
  coke oven screen, drop and pick up, hotbar, place and break a torch, `press_binding` (`key.inventory`), swimming
  with `go_to`. Not tried: the stop key, AE2 screens, attacking.
- The same source, downgraded to Java 8, loaded on a dev dedicated server. The released Java 17 jar has not been
  loaded on a server.
- In single player, vanilla pauses an unfocused game between actions. A teleport or command sent meanwhile takes
  effect at the next action and can override its turn. Servers do not pause.

## Build

With JDK 25:

```powershell
$env:VERSION = "0.5.0"; .\gradlew.bat build --no-daemon
```

Keep `--no-daemon`: a reused Gradle daemon once built a jar whose Minecraft names were not obfuscated, which fails
in the game with `NoSuchMethodError`.

The mod jar is `build\libs\mcbridge-0.5.0.jar` (not the `-dev` or `-sources` one). The version also
lives in `McBridge.VERSION`; keep the two the same.

## Install

Put the jar in the instance's `mods\` folder, start the game once, then open Claude Code in the instance
folder and approve the `mc-bridge` server.

For the optional server side, see [SERVER-INSTALL.md](SERVER-INSTALL.md).

The files under `src/main/java/dev/mcbridge/mcp/` are copied from `mc-bridge`, with changes for the
older Gson that 1.7.10 ships.
