# FTB Quests: Applied Energistics 2 chapter title color

Not a mod jar. This is a one-line fix to a pack file, `ae2-chapter-title.patch`.

## The problem

In the quest list, the "Applied Energistics 2" chapter stays cyan when it is complete, while every other
chapter turns green. The title has a color code written into its text, so the quest book can't recolor it.

## What changed

In `kubejs/assets/ftbquestlocalizer/lang/en_us.json`, the value of
`ftbquests.chapter.applied_energistics_2.title` goes from `\u00263Applied Energistics 2\u0026r` to plain
`Applied Energistics 2`, written the same way as the Mekanism and Flux Networks chapter titles. Nothing else
in the file changes. The quest file itself only points at that key.

Other languages' files (for example `es_es.json`) were left alone; they only matter if the game language
is not English.

## Install (client only)

From the instance folder, back the file up first, then apply the patch:

    copy kubejs\assets\ftbquestlocalizer\lang\en_us.json kubejs\assets\ftbquestlocalizer\lang\en_us.json.bak
    git apply --check path\to\ae2-chapter-title.patch
    git apply path\to\ae2-chapter-title.patch

Run the commands from the instance folder (the one that contains `kubejs\`). `git apply` works there
without a git repository. If `--check` fails, the line in your file is already changed or the pack's
quest text is a different version; don't force it. Restart the game (or reload resources) to see it.

To undo, restore the backup, or run `git apply -R` with the same patch.

The server doesn't need it: the title is shown by each player's own client.

## Checked

- The patch applies cleanly to the stock `en_us.json` of Project Infinity 0.1 (`git apply --check`).
- Not yet seen in game: whether the title turns green after the chapter is completed.
