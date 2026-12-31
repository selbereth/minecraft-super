# AE2 Wireless Terminal Library 15.3.3, client terminal tabs

**CLIENT ONLY.** `ae2wtlib-15.3.3-forge-tabs.jar` replaces the stock `ae2wtlib-15.3.3-forge.jar` in the
client's `mods` folder. The server keeps the stock ae2wtlib jar. Nothing needs to change on the server,
because the tabs and the JEI "+" use only the stock cycle packet. ExtendedAE stays stock on the client.

SHA-256 of `ae2wtlib-15.3.3-forge-tabs.jar`:

    7971d2c81c6df120647c1900adcb75d9aca0972f878aed6eccd63317c8fb9800

## What it adds

- Tabs are real toolbar buttons at the very top of AE2's left toolbar. There is one per installed
  terminal, with an icon and a name tooltip. The active terminal has a white outline.
- The old "Open next Terminal" button stays.
- The three terminals (Crafting, Pattern Encoding, ExtendedAE Extended Pattern Access) share one window
  position. Only these three are size-normalised, and their size follows AE2's Terminal Style setting.
- A double-click guard: while a terminal switch is pending (up to 8 seconds), further clicks on a tab are
  ignored.
- JEI "+" on recipes opened from the universal terminal's Crafting Terminal and Extended Pattern Access
  terminal. Clicking it switches to the Pattern Encoding Terminal and fills in the recipe (crafting or
  processing). The "+" waits up to 15 seconds for the switch. If it gives up, it shows "Recipe not applied:
  terminal switch took too long".
- On the Crafting Terminal, Shift- or Ctrl-click "+" on a crafting-table recipe fills the crafting grid
  using AE2's crafting grid. Ctrl is AE2's craft-missing action. The tooltip explains this.

## What changed

`ae2wtlib-tabs.patch` is the source patch against stock 15.3.3. It adds `client/TerminalTabs.java`,
`client/TerminalSizing.java` and `client/PatternEncodeRequest.java`, and `reijei/JEIPlugin.java` and
`reijei/EncodeInPatternTerminalTransfer.java` for the JEI "+". It adds client-only mixins
(`ExPatternRowsMixin`, `ItemTerminalRowsMixin`, `ScreenPositionMixin`), registers them in
`ae2wtlib.mixins.json`, and adds the tooltip text to `lang/en_us.json`.

## Status

- Earlier versions were checked in game by the user.
- The JEI "+" basic flow (SHA-256 `610d10ea...`) was verified in game by the user.
- The QA fixes in this build (the double-click guard, the 15-second JEI wait with its message, and the
  Shift/Ctrl-click crafting grid) compile only. They are not yet tested in game.

## Install

Replace the stock jar with this one on the client, then restart the game. To check whether an install
is current, compare its SHA-256 with the hash above.

---

# AE2 Wireless Terminal Library 15.3.3, server research pedestal fix

This is a second, separate patch in this folder. The terminal tabs notes above are about the client jar.

**SERVER ONLY.** `ae2wtlib-15.3.3-forge-pedestal.jar` replaces the stock `ae2wtlib-15.3.3-forge.jar` in the
**server's** `mods` folder. Clients change nothing and keep whichever ae2wtlib jar they have.

SHA-256 of `ae2wtlib-15.3.3-forge-pedestal.jar`:

    963a84574d2cd03e72932323f59e0a65b355224304338c6a74dbe549dac5d320

## The problem

With the wireless terminal's Restock on, right-clicking any block first trims or refills the held stack to
half a stack. A Crazy AE2 Addons research pedestal takes whatever is in the hand, so only 32 items land on it
(the rest goes into the ME network), while research recipes can ask for 64.

## What changed

The right-click Restock handler (`AE2wtlibForge.handle(RightClickBlock)`) now returns at once when the clicked
block is `crazyae2addons:research_pedestal_top`. Restock works as before everywhere else.

`RestockPedestalPatch.java` edits that one class in the stock jar. All other files in the jar are unchanged.
To rebuild (Java 17, with the `asm` and `asm-tree` 9.7.1 jars from any Forge install):

    java -cp "asm-9.7.1.jar;asm-tree-9.7.1.jar" RestockPedestalPatch.java ae2wtlib-15.3.3-forge.jar ae2wtlib-15.3.3-forge-pedestal.jar

## Status

- The patched class passes the Java verifier, and the names it calls exist in Forge 47.4.28.
- **Not tested on a running server.**
- Single-player and LAN worlds run their server inside the client, so this does not cover them. Turn Restock
  off there.

## Install

With the server stopped, remove the stock jar from the server's `mods` folder, add this one, and start the
server. To undo, put the stock jar back. Then check that a held stack of 64 goes onto a pedestal whole, and
that Restock still works on other blocks.
