# Auto Dump for 1.7.10 (GT New Horizons)

One key moves your items into nearby chests that already hold the same item. It works from the client alone. A
server can also install the same jar for a longer range. Players without the mod can still join such a server.

Press Ctrl+Q (the `ctrlKey` setting; a change applies after the next dump or a restart). A second,
plain key can be bound under Options > Controls > Auto Dump; it starts unbound.

## Settings

`config/autodump.cfg` is created on first start and read again on every key press.

- `range`: 1 to 20 blocks, default 3. Without the mod on the server, only chests within about 8 blocks
  can be opened; farther ones are reported and skipped.
- `includeHotbar`: default true. Armor is never moved.
- `matchDamage`, `matchNbt`: what must be identical for an item to match, both true by default.
- `ignoreDamageFor`, `ignoreNbtFor`: item ids that are exceptions to those two.
- `neverDump`: item ids that stay in your inventory.

## Server side

Put the same jar in the server's `mods\` folder and restart it. The server then moves the items itself, up to
`maxRange` blocks (`server` section of its `config/autodump.cfg`, default 20, 0 turns it off). It skips chests
that spawn protection, a claim or another mod would stop the player from right-clicking, and vanilla chests that
are blocked shut. Locks that a mod only checks when the chest is actually opened are not checked.

## Limits

- Chests means vanilla chests, trapped chests and other block inventories whose class name contains
  "Chest". Barrels, drawers, ender chests and GregTech machines are left alone.
- An empty hotbar slot is selected while it runs. With a full hotbar, the held item is used on the
  chest, so don't hold a wrench or similar tool.
- Some servers count this kind of automation as cheating.

## Status

- The jar builds. It needs Java 17 or newer.
- **Not yet run inside a game or on a server.**

## Build

With JDK 25:

```powershell
$env:VERSION = "0.2.0"; .\gradlew.bat build
```
