# MC Bridge for 1.7.10 (GT New Horizons)

A first slice of [mc-bridge](../archive/mc-bridge) for Minecraft 1.7.10: an MCP server and Forge mod in one
client-side jar that lets Claude see a running game. It only reads.

Tools: `game_status`, `get_player_view`, `get_inventory`, `get_held_item`, `take_screenshot`,
`read_log`, `list_crash_reports`, `read_crash_report`.

Not ported yet: blocks and areas, entities, recipes (NEI, GregTech), quests (BetterQuesting), AE2,
controlling the player, and every `server_*` tool.

## Status

- The jar builds. It needs Java 17 or newer.
- The MCP server was run on its own: setup, `initialize`, `tools/list` and the log and crash tools work.
- Checked in a running game on 2026-12-31: `game_status`, `get_player_view`, `get_inventory`,
  `take_screenshot` and `read_log` return live data.
- Not yet tried in game: `get_held_item`, `list_crash_reports`, `read_crash_report`.

## Build

With JDK 25:

```powershell
$env:VERSION = "0.1.0"; .\gradlew.bat build
```

The mod jar is `build\libs\mcbridge-0.1.0.jar` (not the `-dev` or `-sources` one). The version also
lives in `McBridge.VERSION`; keep the two the same.

## Install

Put the jar in the instance's `mods\` folder, start the game once, then open Claude Code in the instance
folder and approve the `mc-bridge` server.

The files under `src/main/java/dev/mcbridge/mcp/` are copied from `mc-bridge`, with changes for the
older Gson that 1.7.10 ships.
