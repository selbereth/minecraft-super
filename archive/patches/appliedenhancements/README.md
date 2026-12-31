# Applied Enhancements 1.1.2, client crafting tree fix

`appliedenhancements-1.1.2-forge-treefix.jar` is the stock 1.1.2 jar (Forge 1.20.1) with one mixin
turned off. It goes in the client's `mods` folder in place of the stock jar. The server keeps the stock jar.

## The crash

Pressing the crafting tree button (from AE2 Crafting Tree, `ae2ct` 1.20.1-1.1.1) on AE2's craft confirm
screen closes the game:

    InvalidInjectionException: 'static' modifier of handler method does not match target in
    com/neuvillette/ae2ct/gui/CraftingTreeWidget::appliedenhancements$attachExactTotals

Applied Enhancements injects a static method into the tree widget's constructor, which Mixin rejects.

## What changed

Only `appliedenhancements.mixins.json` differs from the stock jar. One entry is removed:
`Ae2CraftingTreeWidgetMixin`, the one that crashes.

Applied Enhancements' exact display of huge amounts is lost in the tree only; its other features are
unchanged.

Keep `Ae2CraftingTreeHelperMixin`. It replaces `ae2ct`'s tree builder with one that stops when an item
repeats on a branch. The first version of this patch removed it too, and on a recipe loop (seen with
Mystical Agriculture Awakened Draconium Seeds) the tree stayed blank: `ae2ct`'s own builder recurses
until a `StackOverflowError`, then logs it every frame, adding about 1 GB to `latest.log` in minutes.

`ae2ct` itself is still needed on both client and server.

On 2026-12-05 the kept builder was called in the running game on the Awakened Draconium Seeds plan that
had overflowed, and it returned a tree. This jar has not yet been tested after a game restart.

## Origin and licence

- Mod: Applied Enhancements, by HibikiShino, https://github.com/AyaYumi/AppliedEnhancements
- Licence: MIT. The licence file is still inside the jar.
