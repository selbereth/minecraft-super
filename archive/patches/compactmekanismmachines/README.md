# Compact Mekanism Machines 0.1.9, server-only setup fix

`compactmekanismmachines-0.1.9-SERVERONLY-setupfix.jar` is the stock 0.1.9 jar (Forge 1.20.1) with one
class changed. It goes in the server's `mods` folder in place of the stock jar. Clients keep the stock jar.

## What changed

Only `com/CompactMekanismMachines/common/CompactMekanismMachines.class` differs from the stock jar
(compared file by file; every other file is identical).

In that class, `commonSetup` is emptied. The stock method does three things, all template leftovers:

1. logs `HELLO FROM COMMON SETUP`
2. logs the dirt block when `Config.logDirtBlock` is set
3. logs `Config.magicNumberIntroduction` plus `Config.magicNumber`, then loops over `Config.items`

The patched method just returns.

What this was meant to fix is inferred from the file name ("setupfix") and the disassembly. It has not been
tested here against the stock jar's failure, so treat the cause as unconfirmed.

## Origin and licence

- Mod: Compact Mekanism Machines, author `nekorobi_0` (from the jar's `mods.toml`).
- Licence: MIT, as declared in the jar's `mods.toml`. The jar carries no separate licence file, so credit
  the original author when redistributing.
- No source repository for this patch exists. To send it upstream, make the same change in the mod's
  source: remove the body of `commonSetup`.
