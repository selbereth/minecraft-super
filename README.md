# minecraft-super

All our Minecraft projects in one repo. Each upstream project is a `git subtree`, so the code is
committed here and a plain `git clone` gets everything.

| Folder | Upstream | Branch |
|---|---|---|
| `mc-bridge` | https://github.com/selbereth/mc-bridge.git | `main` |
| `ae-all-pattern` | https://github.com/selbereth/ae-all-pattern.git | `main` |
| `ae-all-pattern-1.20.1` | https://github.com/selbereth/ae-all-pattern.git | `mc/1.20.1` (0.2.8, protocol 3; not deployed, kept as the base for a later port) |
| `ae-all-pattern-0.2.6` | https://github.com/moerderin/ae-all-pattern.git | `essenceforge-split-0.2.6` (source of the client jar below) |
| `ae2-status-ui` | https://github.com/moerderin/ae2-status-ui.git (no licence file yet) | `dev` |

The commands below show `main`; use the branch listed here for each project.

`requester-backoff` is not a subtree either; build it the same way.

`tablet-curio` is not a subtree: its source lives only here (build with `./gradlew build` in that folder; JDK 17 is fetched by Gradle).

## New player setup

1. Install Git and Claude Code.
2. Clone the repo, for example into `C:\Code\minecraft-super`:

       git clone https://github.com/selbereth/minecraft-super.git C:\Code\minecraft-super

3. Open Claude Code in that folder and say: "Give me the latest update".

The repo is public, so reading it needs no GitHub account. Only people who push changes need write access; ask Sam.

## Patched mods

| Folder | Mod id | Replaces stock | Side | SHA-256 | What |
|---|---|---|---|---|---|
| `patches/compactmekanismmachines` | `compactmekanismmachines` | 0.1.9 | Server only | `62621d14c46e71db5e0b4ea4a659668d2ade3b7fed0d1d07aca2ff8535ca020f` | Server-only fix for Compact Mekanism Machines 0.1.9 (jar plus notes) |
| `patches/appliedenhancements` | `appliedenhancements` | 1.1.2 | Client | `4917fd0be4cc7152f45cc5f0e076fe372b0e9f551fb7ed92d44248fe99c98228` | Client fix for the AE2 Crafting Tree crash with Applied Enhancements 1.1.2 (jar plus notes) |
| `patches/ae2wtlib` | `ae2wtlib` | 15.3.3-forge | CLIENT ONLY | `7971d2c81c6df120647c1900adcb75d9aca0972f878aed6eccd63317c8fb9800` | Terminal tabs and JEI "+" for the wireless terminal (jar, source patch, notes) |
| `patches/ae2wtlib` | `ae2wtlib` | 15.3.3-forge | **SERVER ONLY** | `963a84574d2cd03e72932323f59e0a65b355224304338c6a74dbe549dac5d320` | Restock no longer trims stacks put on Crazy AE2 Addons research pedestals (jar, patcher source, notes). Not tested in game |
| `patches/extendedae_plus` | `extendedae_plus` | 1.6.3 | Client and server | `96309a3dd41730784014340e091e992cdc747dd4aea80fca26dc853f8597cbc0` | Pattern search filter (the "only matching" view keeps one empty slot per machine, client only, not yet tested in game), Super Assembler reload fix, JEI middle-click for level-emitter items (jar, source patch, notes). Middle-click order verified in game |
| `patches/ftbquests-ae2-title` | none (pack file, not a jar) | Project Infinity 0.1 `en_us.json` | Client | `9b9ba3c3c8c8dbc11dd26055d944fab50eda2332889506083c2bb5656c22adf1` (the patch file) | One-line fix so the Applied Energistics 2 quest chapter title can turn green when complete. Not a mod: the updater skips it, apply it by hand (patch and notes). Not yet seen in game |

## Ready-to-install jars (`releases/`)

The published release jar of each subtree project that players run. "Give me the latest update" installs the
CLIENT ones into `mods\` (see [AGENTS.md](AGENTS.md)). Match a jar to its mod by the `modId` in its
`META-INF/mods.toml`, not by file name.

| Jar | Mod id | Side | SHA-256 | Notes |
|---|---|---|---|---|
| `releases/mc-bridge/mcbridge-0.16.0.jar` | `mcbridge` | Client; optional on a server | `0b2e92addef44d99a60e9e8a7216eb7f1318b92fdbd0cb7e5c50a5cb176f8036` | Release v0.16.0-build.14, taken from the release zip (`mod/`). Copying the jar is enough; `install.ps1` only does the same and needs the unzipped release. The mod writes its own MCP setup on first start. Server copy only when the player asks (its server half is permissive by default, read its `installer/README.txt`). |
| `releases/ae2-status-ui/ae2statusui-1.20.1-forge-0.8.6.jar` | `ae2statusui` | Client and server | `c1f293052d479d04bc758a407fe2a7bc46ec7e828199948f0a08c5e323d9bff9` | Built from this repo's `ae2-status-ui`; same jar as the [v0.8.6 release](https://github.com/moerderin/ae2-status-ui/releases/tag/v0.8.6). **Hide finished starts On (0.8.6, client only):** the crafting status screen opens with **Hide finished** switched on; the button still turns it off (not yet checked in game). **Pause button (0.8.5, client only):** the Calculating screen has a **Pause**/**Resume** button that freezes the list so it can be read (checked in game). A server on 0.8.4 is fine. **Calculating screen for everyone (0.8.4):** it is no longer operator-only; any player can open it and cancel any calculation. Needs 0.8.4 on both the client and the server (not yet checked in game). **Drag to add from the list (0.8.2, client only):** JEI stays at both sides of the Requesters screen and a drag onto the list starts a new request; the **+ Add** button is gone. A server on 0.8.1 is fine. **0.8.3:** dragging lights up only the bottom line, not the whole panel (not yet checked in game). **No distance limit (0.8.1):** the button shows whenever the network has a requester. **Requesters screen (0.8.0):** with ME Requester, a **Requesters** button on the crafting status screen, lists every request A-Z with its status, and lets you edit, bulk edit, remove and add (drag from JEI). Needs 0.8.0 on both the client and the server; `requesterRange` in the server's `config/ae2statusui-common.toml` can add a distance limit (default 0, none). Older clients and servers keep working with each other. Also has everything in 0.7.1 and earlier: the calculation log with missing items, the quantum computer fix, the craft profile, why a row is waiting to push, shared timers and server-side Locate. |
| `releases/ae-all-pattern/aeallpattern-1.20.1-forge-0.2.6-beta.1-essenceforge-split.jar` | `aeallpattern` (client jar: not `SERVERONLY`) | Client | `ce9e2668f737182f0152474188bd08771ed3e54d885efaa905ff323edeace619` | 0.2.6-beta.1 (network protocol 1, unchanged) plus the Essenceforge split and the packaged-provider fixes. Essenceforge seed sets 1 to 5 are built into the jar; `config/aeallpattern-essenceforge.txt` is no longer read. It only re-splits when the catalog differs from that list, and never uploads an empty scan. Everyone who runs the essenceforge-split jar must update to this one: an older copy online at the same time makes the catalog flip. Source: subtree `ae-all-pattern-0.2.6` (branch `essenceforge-split-0.2.6`, tip 9b3d481). Talks to the server jar below and to stock 0.2.6 clients, which still work. The server does not need it. |
| `releases/ae-all-pattern/aeallpattern-1.20.1-forge-0.2.6-beta.1-SERVERONLY-packagedfix-smartdoubling-aggregate-togglefix-partialnbt.jar` | `aeallpattern` (name contains `SERVERONLY`) | Server only, never on a client | `522c00d49bb188b8ecf44c58e4926fea7873dbed4549e4179d19a0ddc86acf47` | Everything in the previous `-togglefix` jar, plus: with "Ignore input NBT" on, a PackagedAuto package input whose recipe item has NBT now accepts stored items that have all the recipe's tags with equal values, extra tags included (a full PneumaticCraft drone charged in a Charging Station, for example). Items with a missing or different tag are still refused. A running job that uses items with extra tags stalls if the server restarts: cancel it and order again. Source: branch `smartdoubling-aggregate` of moerderin/ae-all-pattern (522160f). Running on Sam's server since 2026-12-27. Clients need no change. Earlier description: Everything in the previous `-smartdoubling-aggregate` jar, plus a fix: turning Smart Doubling on or off, or changing its limit, on a loaded provider now takes effect at once (before, the provider did not republish its patterns, so jobs stayed 1x until the pattern list changed or the server restarted). Source: branch `smartdoubling-aggregate` of moerderin/ae-all-pattern (360a91c). Uploaded to Sam's server 2026-12-10; runs after the next restart. Earlier description: Everything in the previous `-smartdoubling-selection-nbt` jar, plus ExtendedAE Plus Smart Doubling for All Pattern aggregate (virtual) patterns: when every provider holding an aggregate child has Smart Doubling on (normal, Extended or AdvancedAE providers), AE2 plans and pushes it in scaled batches instead of 1 at a time. The extra mixins load only when `extendedae_plus` is present. Source: branch `smartdoubling-aggregate` of moerderin/ae-all-pattern (2875657), on top of 53f52b1 below. Installed on Sam's server 2026-12-09. Earlier description: 0.2.6-beta.1 (protocol 1) with Smart Doubling on normal providers, packaged-provider restart and selection fixes, an empty-refresh guard, and "Ignore input NBT" applied in PackagedAuto's ME Packaging Provider (package-pattern inputs whose recipe item has no NBT accept any copy of that item; package items stay strict). Source: branch `fix/packaged-ignore-input-nbt-0.2.6` of moerderin/ae-all-pattern (53f52b1), on top of `server-only-0.2.6-guard` of selbereth/ae-all-pattern (bb6fb7e). Installed on Sam's server 2026-12-06. Stock 0.2.6 clients can join. |
| `releases/tabletcurio/tabletcurio-1.20.1-forge-1.0.0.jar` | `tabletcurio` | Client and server | `9c2bba10e2a6b4964c9a4c183fcd0e2924753cbbbf28d4757d341f72a291b554` | Source: `tablet-curio/`. The ProjectE Transmutation Tablet fits the Curios Hands slot (that part works from the server alone), and Ctrl+X (rebindable under Controls, Inventory) opens it from a curio slot; the key needs the jar on both the server and the player's client. Optional on both sides: nobody is refused for having or lacking it. Installed on Sam's server 2026-12-08. |
| `releases/requester-backoff/requesterbackoff-1.20.1-forge-0.2.0.jar` | `requesterbackoff` | Server only | `52ecdca6988a47f91162c68981533c4a22fe92334e9563ab42823495bf56d765` | Source: `requester-backoff/`. An ME Requester (1.2.1) row whose craft has missing items waits 10 s before trying again, doubling each time up to 20 minutes; a started craft, an edit to the row or a restart resets it. Without it the requester replans at once. Checked on a local test server with only ME Requester and AE2 (the waits grew, an edit reset them); the 20 minute cap is unit tested only. **0.2.0:** an ME Requester calculation also stops listing missing items after 5 (other calculations list everything); it shortens only AE2's second, listing pass, and any pass over 30 s is logged. Also needs AE2 15.4.11. Checked on a local test server with the other AE2 crafting mods; the speed-up is not measured. Uploaded to Sam's server 2026-12-18. |
| none for `ae-all-pattern` (`main`) | | | | `main` is the NeoForge 1.21.1 build and not for Project Infinity. |

## Commands (run from the repo root)

Replace `<name>` with a folder above and `<url>` with its upstream.

Pull upstream changes:

    git subtree pull --prefix=<name> <url> main

Send your changes to a new upstream branch, then open a PR from it:

    git subtree push --prefix=<name> <url> my-branch

No write access to the upstream? Push to your own fork's URL and open the PR from the fork.

Add another project:

    git subtree add --prefix=<name> <url> <branch>

## Rules

- Keep each commit to one project. Its message goes upstream with it, so keep private notes out.
- Add and pull without `--squash`, so history stays consistent.
- Don't rebase commits that include a subtree add or pull; it breaks the merge structure.
- Never commit game files, tokens or passwords.
- Releasing a subtree project is not done until this repo has it: pull the subtree and replace its jar in `releases/` in the same pull request (see AGENTS.md, "Publishing an update").
