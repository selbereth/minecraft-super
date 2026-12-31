# ExtendedAE Plus 1.6.3, combined patch

**CLIENT AND SERVER.** `extendedae_plus-1.6.3-combined.jar` replaces the stock `extendedae_plus-1.6.3.jar`
(and the earlier `-searchfilter` and `-SERVERONLY-reloadfix` jars) in the `mods` folder of every client and
of the server. The network protocol is unchanged, so clients and servers on the older jars can still connect.

SHA-256 of `extendedae_plus-1.6.3-combined.jar`:

    a87ad808507903ae149ab6116956150cf1f27adbcbc090641d3f1498c8bdcb68

## What it adds

- **Pattern search filter** (client): a toggle on the ME Extended Pattern Access Terminal between "Only show
  pattern search results" and "Show all patterns in a machine matching search results".
- **Reload fix** (server): back-port of upstream 1.6.4 fix 030f340f, so Super Assembler Matrix jobs resume
  after a restart.
- **JEI middle-click** (server): items provided only by a level emitter with a Crafting Card now open the
  craft screen, as they do in the AE2 terminal. Shift+left-click and wireless pick block too.
- **Fallback search name** (client): if the server sends a raw translation key, the client translates it.

## What changed

`extendedae_plus-1.6.3-combined.patch` is the source diff against upstream 1.6.3 (GaLicn/ExtendedAE_Plus,
commit eae9ebbc). Built with `./gradlew build`.

## Status

- Compiles. Compared entry by entry with the two jars it replaces: nothing missing.
- Tested in game on a dedicated server: JEI middle-click orders an emitter-only item. The rest is not yet tested in game.

## Install

Replace any other ExtendedAE Plus jar with this one, then restart. Keep only one jar with mod id
`extendedae_plus`.
