# Auto Dump for 1.7.10 (GT New Horizons)

A client-only mod. One key moves your items into nearby chests that already hold the same item.

Press Ctrl+Q (the `ctrlKey` setting; a change applies after the next dump or a restart). A second,
plain key can be bound under Options > Controls > Auto Dump; it starts unbound.

## Settings

`config/autodump.cfg` is created on first start and read again on every key press.

- `range`: 1 to 20 blocks, default 3. The game only opens a chest within about 8 blocks, so farther
  ones are reported and skipped.
- `includeHotbar`: default true. Armor is never moved.
- `matchDamage`, `matchNbt`: what must be identical for an item to match, both true by default.
- `ignoreDamageFor`, `ignoreNbtFor`: item ids that are exceptions to those two.
- `neverDump`: item ids that stay in your inventory.

## Limits

- Chests means vanilla chests, trapped chests and other block inventories whose class name contains
  "Chest". Barrels, drawers, ender chests and GregTech machines are left alone.
- An empty hotbar slot is selected while it runs. With a full hotbar, the held item is used on the
  chest, so don't hold a wrench or similar tool.
- Some servers count this kind of automation as cheating.

## Status

- The jar builds. It needs Java 17 or newer.
- **Not yet run inside a game.**

## Build

With JDK 25:

```powershell
$env:VERSION = "0.1.1"; .\gradlew.bat build
```
