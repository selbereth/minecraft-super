# AE2 Crafting Status UI

This Forge mod replaces Applied Energistics 2's **Crafting Status** screen. It is the screen you get from a terminal's Crafting Status button, from wireless terminals, and from right-clicking a crafting CPU. The new screen is bigger, rows keep their order, and it helps you find the crafts that are stuck.

The server does not need this mod: the screen reuses AE2's own menu and network packets, so it works on any server running the same AE2 version. Installing the same jar on the server as well adds the crafting tree and the full Locate.

Built for the Project Infinity pack: Minecraft 1.20.1, Forge 47.4.x, AE2 15.4.11.

## Features

- **Large, resizable layout.** CPUs are on the left and the selected CPU's job is on the right.
  - Filter CPUs to All, Busy or Idle.
  - Each CPU shows its size, co-processors, current job, progress and elapsed time.
- **Stable order.** CPUs and rows stay in AE2's order (order of first appearance) and never move while a job runs.
  - New rows are added at the bottom.
  - Click a column header to sort once by that column.
- **Job header.** Shows the job's output, a progress bar, elapsed time and an ETA based on the rate so far.
  - Cancel asks for confirmation first.
  - **AE2 screen** opens the original AE2 screen, so other addons' buttons stay reachable.
  - **Terminal** goes back to the terminal.
- **Job table.** Columns are Crafting (out in a machine), Scheduled (still to push) and Stored (already in the CPU).
  - The search box filters as you type, and **Hide finished** hides rows with nothing left to craft: finished ones and ones that are only Stored. It starts On (0.8.6 or later); click it to turn it off.
  - Click a row to look up its recipe in JEI.
  - Hold Shift while hovering a row to see its details: exact amounts, status explanation and when it last changed.
  - Scroll with the mouse wheel, or drag the scrollbar on the right edge. Clicking the scrollbar track jumps to that spot.
- **Stall timers.** The Changed column shows how long ago each row's numbers last changed. It turns red once a row has stopped moving.
  - The status word tells you what kind of stop it is:
    - **Moving**: the numbers are changing.
    - **Trickling**: changes come in short bursts with long gaps.
    - **Out in machine, no return**: items were sent to a machine and nothing has come back.
    - **Waiting to push**: items are scheduled, but none are being sent.
    - **In stock**: the item is already in the CPU and nothing is left to craft.
    - **Watching**: the row is new, or hasn't been watched for 60 seconds yet.
  - A banner appears when nothing in the whole job has changed for a while.
  - **Shared timers (this mod 0.6.1 or later on the server too).** The server times every row of every CPU all the time, whether or not anyone has a screen open. The screen asks for those times about once a second. So every CPU's timers are right the moment you open the screen or click a CPU, and every player sees the same times.
    - A job that was already running when the server started (or when its CPU's chunk loaded) is timed from then, shown as "≥ N".
    - The small graph in a row's details is still drawn from what your own screen has seen.
- **Locate (L or right-click).** Highlights the machine that the item's pattern provider pushes into, in the world.
  - If the machine is within reach, its screen opens too. This needs an empty hotbar slot, and your held item is put back afterwards.
  - With this mod (0.6.0 or later) on both sides, the server does the search. It finds every kind of crafting provider on the network, including addon providers, by-product patterns, offline providers and level emitters. Up to 8 are highlighted and listed in chat. The machine's screen opens only when there is one machine.
  - Without it, Locate needs [ExtendedAE Plus](https://www.curseforge.com/minecraft/mc-mods/extendedae-plus) on the server. That finds only the first AE2-type pattern provider, so some items show "no provider found".
  - A provider in an unloaded chunk is not on the network, so it can't be found.
- **Crafting tree (T button, or T over a row).** Needs this mod on the server too. Shows what the item is made from, using the patterns of the running job, with each ingredient's counts and status.
  - Red rows are where the branch stops: items out in a machine with no return, or ready and not being pushed. An amber edge means something further down is stuck.
  - The search box and **Hide finished** work on the tree too. The items above a shown one stay listed, so you can see where it belongs. The tree opens with an empty search, and the table's search comes back when you close it.
  - The line under the title names the stuck items. With shared timers on the server they are known at once; otherwise stall timers start when you first open the screen, so give a new screen a minute.
  - Click an item for JEI, right-click to locate its machine, Shift for details. Esc, T or **x** closes the tree.
  - Jobs that were already running when the mod was added to the server may show an incomplete tree.
- **Update banner.** The first time you open the screen in a game session, the mod asks GitHub for the latest release. If it is newer than yours, a blue banner appears across the top of the screen.
  - Click the banner to open the download page. Click its **x** to hide it until you restart the game.
  - If GitHub can't be reached, nothing is shown.

### Limits (client-only)

These apply when the server doesn't have this mod at 0.6.1 or later (no shared timers).

- AE2 tells the client how old a job is, but not when each row last changed, and it sends rows only for the selected CPU. So "Changed" times start when you first open the screen in a game session (for a CPU's rows, when you first select it) and show as "≥ N".
- Timers carry across closing and reopening the screen, and across switching CPUs. They do not survive restarting the game.
- Real machine progress and provider state are not shown.

### Mixed versions

The mod is optional on both sides and never causes a connection to be refused. Players without it, or with 0.2.x, can join a server that has it. A newer client on a server without it works as before, with no tree button.

### Calculation log (server)

AE2 plans a craft on its own thread, but the server thread waits for that thread every tick, so a slow or endlessly repeated plan shows up as lag that spark can't name. With this mod on the server, the server log gets `[AE2 calc]` lines:

Server time is the time spent building a calculation (AE2 snapshots the network's inventory on the server thread) plus every tick the server thread waits for it.

- **Every 60 seconds**, if any calculation ran: how long the server thread spent on calculations in total, and the 10 item-and-source pairs that cost the most, with how many were started and finished and how the last one ended (a plan, missing items, or still running).
- **What a failed calculation was missing** (0.7.1 or later), however quick it was: each missing item with its amount and NBT, the 10 largest. The same failure is named again only after 10 minutes, because a requester plans it many times a minute.
- **Each calculation that held up the server thread for 50 ms or more**: the item, amount, who asked (a player, or the block and its position, plus the part and side for a bus or panel) and how it ended.

Settings are in `config/ae2statusui-common.toml`: `logCalculations` (on by default), `summarySeconds` and `slowCalculationMs`.

### Craft profile (server, 0.7.0 or later)

With this mod on the server, it keeps `logs/ae2statusui-profile-YYYY-MM-DD.json` in the server directory, for finding autocrafts that are consistently slow. It covers AE2 and Advanced AE crafting CPUs (not NeoECO's own). Nothing is needed on the clients and there are no settings.

- **Per item:** how long jobs waited on it alone or with others, why its crafts were not being sent, how many jobs used it, how much was made, one of its patterns and its machine. **Per machine:** busy time and what it made. Also the slowest jobs.
- Time in jobs that got nothing back for over 10 minutes, or on CPUs that were off, is counted separately.
- The file explains its own fields, stays under 60,000 characters, is rewritten about once a minute and when the server stops, and is kept for 14 days. It also records what the profiler itself cost the server.

### Quantum computer jobs that stop sending (server, 0.7.0 or later)

With OmniSequence Transfinite installed, a large job on an Advanced AE quantum computer could stop sending steps it had every ingredient for: OmniSequence gives each job 2 ms per tick, and every tick started at the same first step. This mod now starts each tick one step later, so all of them get a turn. Nothing to configure.

### Why a craft is waiting (0.6.2 or later on both sides)

A row with crafts still to send, and nothing out in a machine, says what is in the way instead of "Waiting to push" (once it has not changed for 10 seconds): Waiting for / Missing an ingredient, Machine busy, Machine not empty (blocking mode), Machine won't take it, Machine full (part sent), Locked, No machine at provider, Provider offline, No pattern provider, Can't check this provider, or Ready, not sent yet. Machine full (part sent) also shows on a row that is already out in a machine, when the provider is still holding the part that did not fit. Hold Shift over the row for details and the machine's position. The stall banner names the rows that are blocking the rest. AE2's pattern providers (including ExtendedAE's) and Advanced AE's are checked against the machine, including ExtendedAE Plus's advanced blocking. For any other kind of provider only locked, busy and missing ingredients can be told apart.

### Calculating screen

With this mod (0.4.0 or later) on both the server and the client, there is a **Calculating** button in the Crafting Status screen, at the right end of the search row. It opens a list of every AE2 crafting calculation on the server, whoever started it. Esc or **Back** returns to Crafting Status.

- The header shows how much of the server thread went to calculations in the last 60 seconds.
- **Running**: each calculation's item and amount, how long it has run, how much server time it has held up, and who asked (a player, or a block and its position).
- **Ended recently**: the last 60 calculations, with how each ended. Failures (missing items, cancelled, errors) are red. Hover over one to see its top missing items. **Failed only** hides the rest.
- **What it is planning** (0.5.0 or later on both sides): each running row shows the planning steps taken so far. Past 100,000 steps the row names its busiest item. Hover over the row to see:
  - which attempt it is on: the full amount, smaller amounts, or the last run that lists what's missing;
  - the five items it has asked for or tried to craft most often, each with its number of patterns.

  An item with two or more patterns is planned one craft at a time, so one with thousands of crafts tried usually explains a calculation that runs for minutes. Fix it by removing the extra pattern, or by keeping that item in stock.
- **Cancel** (click twice) stops a running calculation, as AE2 does when you close the craft confirmation screen. An ME Requester plans its request again within a second unless you turn that request off.
- **Pause** (0.8.5 or later, client only) freezes the list on what it shows now and stops asking the server, so you can read it and hover for missing items. **Resume** carries on.
- Every player can open it and cancel any calculation (0.8.4 or later on both sides). Before 0.8.4 it was for operators (permission level 2) only.

### Requesters screen (0.8.0 or later on both sides)

With [ME Requester](https://www.curseforge.com/minecraft/mc-mods/merequester) on the server, the Crafting Status screen shows a **Requesters** button (**Req** on a narrow screen), at the bottom right of the job header, when the network has a requester, at any distance and in any dimension. A server that wants a distance limit can set `requesterRange` (blocks, in the player's dimension) in `config/ae2statusui-common.toml`; it is 0, no limit, by default (0.8.1 or later).

- **One list** of every used slot of the requesters, A to Z: on/off, item, stock, Keep, Batch and status. Narrow screens drop the Stock column (hover the row for it) and show the status as a coloured dot.
- **Search** by name, or `@mod`. The **All**, **Problems**, **Crafting** and **Off** buttons filter. An `x2` badge marks an item requested more than once; click it to see only those rows.
- **Status** comes from the server: Offline, Crafting, Exporting, Off, Checking, Stocked, No pattern, Missing (hover for the items), No free CPU, CPU too small, Calculating and Waiting. Click **Crafting** to jump to that job's CPU.
- **Edit** Keep or Batch in the row. Enter or Tab sends; Esc or clicking elsewhere reverts. `k`, `m` and `g` are accepted, and fluids and chemicals are in buckets.
- **On/off** is one click. Off stops new starts, but a job already running can start another if stock is still below Keep.
- **Several rows:** click a name to select (Shift for a range, Ctrl to add, Ctrl+A for all shown). Then turn them on or off (Space), set Keep or Batch, or remove them (Delete). Apply and Remove need a second click. A request that is crafting can't be removed.
- **Add:** drag an item, fluid or chemical from JEI's lists (at either side of the panel) onto the panel, type Keep and Batch, press Enter. This needs JEI. While you drag, the bottom line lights up; the drop works anywhere on the panel (0.8.3 or later). (Before 0.8.2 there was a separate **+ Add** button.)
- **Ctrl+Z** undoes the last edit that went through. Whatever part of an undo is refused stays for another Ctrl+Z. A removal it could not send back (item data the screen can't read, or a batch above 16,777,216) can't be undone, and the footer says so.
- The server checks every edit: the requester must still be on the network, and a value someone else changed meanwhile is not overwritten.

## Install

Download the jar from the [latest release](https://github.com/moerderin/ae2-status-ui/releases/latest) and put it in your client's `mods` folder (and, for the crafting tree, the server's). When updating, delete the old `ae2statusui-*.jar` first, because the file name includes the version.

It needs AE2. JEI, ExtendedAE Plus and ME Requester are optional.

## Build

The build needs JDK 17. If only a newer JDK is installed, the foojay resolver downloads JDK 17 automatically.

```
./gradlew build
```

This compiles the mod and runs the unit tests, which cover the screen logic but not the game itself. The jar ends up in `build/libs/`.

No local setup is needed. Every dependency is downloaded and pinned to an exact file:

- ExtendedAE Plus 1.6.3 comes from Modrinth Maven, by version ID.
- ExtendedAE 1.4.21 comes from CurseMaven, by CurseForge file ID, because it isn't on Modrinth.
- ME Requester 1.2.1 comes from Modrinth Maven, by version ID.

## How changes flow: dev → PR → main → release

- **`dev`** is the default branch, and all work lands there. Push to it directly, or open a pull request into it from a feature branch.
- **`main`** only holds released code. It's protected:
  - changes arrive only through a pull request from `dev`;
  - the `build` check must pass first;
  - force-pushes and deletion are blocked.

  No review is required, so a green build is enough to merge.
- **CI** (`.github/workflows/build.yml`) builds and tests every push and pull request to `dev` or `main`. The jar is attached to each run as a downloadable artifact.
- **Release** (`.github/workflows/release.yml`) runs when something is merged into `main`. If `mod_version` in `gradle.properties` has no `v<mod_version>` tag yet, it builds the jar, creates the tag, and publishes a GitHub release with the jar attached. If the version was already released, it does nothing.
  It also does nothing when the mod's code (`src/main`) hasn't changed since the last release. So merges that only touch docs, CI or the build never make players update; the bumped version goes out with the next merge that changes the mod.

To ship a new version:

1. Bump `mod_version` in `gradle.properties` on `dev`. Use semver, e.g. `0.2.1`. A version with a `-` suffix, such as `0.3.0-beta.1`, is published as a pre-release. Pre-releases don't trigger the update banner.
2. Open a pull request from `dev` into `main` and wait for the green `build` check.
3. Merge it with a merge commit. Squash and rebase merges are turned off so that `dev` and `main` keep a shared history.

The release appears a few minutes later. Players on an older version see the update banner the next time they open the Crafting Status screen. The banner only appears once a player has 0.2.0 or later installed.

## License

MIT