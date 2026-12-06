# ExtendedAE Plus 1.6.3, client pattern search filter

**CLIENT ONLY.** `extendedae_plus-1.6.3-searchfilter.jar` replaces the stock `extendedae_plus-1.6.3.jar`
in the client's `mods` folder. Do not put it on the server. The server keeps its own ExtendedAE Plus jar.

Built from stock 1.6.3, not from the server-only reloadfix jar.

SHA-256 of `extendedae_plus-1.6.3-searchfilter.jar`:

    8594d33503823609a63f054fe8e4946c545c5358090c6054d99f7b47a889f2cd

## What it adds

A toggle on the ME Extended Pattern Access Terminal with two modes:

- "Only show pattern search results"
- "Show all patterns in a machine matching search results"

With the filtered view, a pattern is shown only if it matches both search boxes (the output box and the
input box), using the same token rules as stock ExtendedAE. The filtered view updates live when patterns
are added or removed. The toggle saves only its own config key.

## What changed

`extendedae_plus-1.6.3-searchfilter.patch` is the source patch against stock 1.6.3. It touches three files:

- `config/ModConfig.java` (stores the toggle)
- `mixin/extendedae/client/gui/GuiExPatternTerminalMixin.java` (the terminal screen)
- `assets/extendedae_plus/lang/en_us.json` (toggle labels)

## Status

- v1 was verified working in game by the user.
- The current build (SHA-256 `8594d335...`, with both-box matching, live updates and the own-key save) compiles
  only. It is not yet tested in game.

## Install

Replace the stock jar with this one on the client, then restart the game. To check whether an install
is current, compare its SHA-256 with the hash above.
