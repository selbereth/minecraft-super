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
| `patches/extendedae_plus` | `extendedae_plus` | 1.6.3 | CLIENT ONLY | `8594d33503823609a63f054fe8e4946c545c5358090c6054d99f7b47a889f2cd` | Pattern search filter toggle (jar, source patch, notes) |

## Ready-to-install jars (`releases/`)

The published release jar of each subtree project that players run. "Give me the latest update" installs the
CLIENT ones into `mods\` (see [AGENTS.md](AGENTS.md)). Match a jar to its mod by the `modId` in its
`META-INF/mods.toml`, not by file name.

| Jar | Mod id | Side | SHA-256 | Notes |
|---|---|---|---|---|
| `releases/mc-bridge/mcbridge-0.16.0.jar` | `mcbridge` | Client; optional on a server | `0b2e92addef44d99a60e9e8a7216eb7f1318b92fdbd0cb7e5c50a5cb176f8036` | Release v0.16.0-build.14, taken from the release zip (`mod/`). Copying the jar is enough; `install.ps1` only does the same and needs the unzipped release. The mod writes its own MCP setup on first start. Server copy only when the player asks (its server half is permissive by default, read its `installer/README.txt`). |
| `releases/ae2-status-ui/ae2statusui-1.20.1-forge-0.5.0.jar` | `ae2statusui` | Client and server | `30a31c6834e31b98d98c14c017d17759e94cb24c81a30ce6ad6c163ab2bdef45` | Release v0.5.0. Adds the operators' Calculating screen (running and recent AE2 crafting calculations, Cancel, and what each one is planning), so the server needs it too; an older server or client still works, without that screen. Sam's server has run 0.5.0 since 2026-12-08. |
| `releases/ae-all-pattern/aeallpattern-1.20.1-forge-0.2.6-beta.1-essenceforge-split.jar` | `aeallpattern` (client jar: not `SERVERONLY`) | Client | `ce9e2668f737182f0152474188bd08771ed3e54d885efaa905ff323edeace619` | 0.2.6-beta.1 (network protocol 1, unchanged) plus the Essenceforge split and the packaged-provider fixes. Essenceforge seed sets 1 to 5 are built into the jar; `config/aeallpattern-essenceforge.txt` is no longer read. It only re-splits when the catalog differs from that list, and never uploads an empty scan. Everyone who runs the essenceforge-split jar must update to this one: an older copy online at the same time makes the catalog flip. Source: subtree `ae-all-pattern-0.2.6` (branch `essenceforge-split-0.2.6`, tip 9b3d481). Talks to the server jar below and to stock 0.2.6 clients, which still work. The server does not need it. |
| `releases/ae-all-pattern/aeallpattern-1.20.1-forge-0.2.6-beta.1-SERVERONLY-packagedfix-smartdoubling-selection-nbt.jar` | `aeallpattern` (name contains `SERVERONLY`) | Server only, never on a client | `adb8b3a71fffdb1b26e021a88556a9de4e039cf96ee66e1d8c2b356a42db84d1` | 0.2.6-beta.1 (protocol 1) with Smart Doubling on normal providers, packaged-provider restart and selection fixes, an empty-refresh guard, and "Ignore input NBT" applied in PackagedAuto's ME Packaging Provider (package-pattern inputs whose recipe item has no NBT accept any copy of that item; package items and recipe items with NBT stay strict). Source: branch `fix/packaged-ignore-input-nbt-0.2.6` of moerderin/ae-all-pattern (53f52b1), on top of `server-only-0.2.6-guard` of selbereth/ae-all-pattern (bb6fb7e). Installed on Sam's server 2026-12-06. Stock 0.2.6 clients can join. |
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
