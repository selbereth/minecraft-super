---
name: latest-update
description: Pull the latest changes of this repo and install them into the player's GT New Horizons (Minecraft 1.7.10) instance. Use for "give me the latest update", "get the latest updates", "update me" and similar.
---

# Latest update

Run the script with the PowerShell tool, from the repo root. It does the whole of `AGENTS.md`, "Give me the
latest update": pull, compare, back up, install and report. Don't repeat its steps by hand.

    & .\.claude\skills\latest-update\update.ps1

Then tell the player, briefly, what it printed: the `UPDATED` and `PROBLEM` lines, changed projects, and how
to roll back. If every mod is `OK`, say they are up to date.

Then do the **Players on the map** step in `README.md`. The script does not do it.

Only when needed:

- It can't find the instance: ask the player for the path, run again with `-Instance "<path>"`, and remember it.
- It prints `ERROR` or the script itself fails: say what it said. Read `AGENTS.md` and look into that step only.
- The player only wants to know what would change: add `-DryRun`.
- PowerShell refuses to run scripts: tell the player. Don't change or bypass the execution policy; follow
  `AGENTS.md` by hand.
