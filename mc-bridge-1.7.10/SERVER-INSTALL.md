# Installing MC Bridge 0.2.0 on the server

For whoever (person or agent) manages a GT New Horizons (Minecraft 1.7.10) server.

The mod is optional. Players without it can still join and play. Players who have it can let Claude look at the
server's blocks and chests, read-only. Only ops can do this by default.

## File

- [mcbridge-0.2.0.jar](https://raw.githubusercontent.com/selbereth/minecraft-super/main/releases/mc-bridge-1.7.10/mcbridge-0.2.0.jar)
- SHA-256: `1302e84014e457a9bf9de9a4de463fb296f37bb1cf174b8e0019b9f3489ed182`
- Needs Java 17 or newer. GT New Horizons servers can also run on Java 8, which cannot load this jar: check the
  server's Java version first.

## Install

1. Check the download against the SHA-256 above.
2. Stop the server.
3. Back up the world and the `mods/` folder.
4. Remove any other `mcbridge-*.jar` from `mods/` (older versions, such as 0.1.0), then copy in `mcbridge-0.2.0.jar`.
   Two jars with the same mod id stop the server from starting.
5. Start the server and check the log for errors that mention `mcbridge`.

## Settings

The first start creates `config/mcbridge.cfg`. Its `server` section has:

- `enabled` (default `true`): `false` switches the server side off.
- `allowNonOps` (default `false`): `true` also answers players who are not op. They could then read any loaded
  block and chest, so leave it `false` unless you mean it.
- `opLevel` (default `2`, 1 to 4): the permission level that counts as op.

Settings are read when a player joins, so an edit applies at the next join. A restart is not needed for that.

## Test

1. Start the server and check that `logs/latest.log` has no errors that mention `mcbridge`.
2. Join with a player who has the mod 0.2.0 on their game. As an op, ask Claude to run `server_status`. It should
   answer `available: true` and `you_may_read: true`.
3. Look at a chest that holds items, and ask for `server_block`. It should list the items in its slots.
4. Ask for `server_scan_region` over a small box around the chest, with `contents` set to true. The chest should be
   listed.
5. Join with a player who does not have the mod. They should still be able to join and play. Claude should report
   `available: false` for them.
6. If the player is not op, `server_block` should fail with a message that only ops may read.

## Undo

Stop the server, remove `mcbridge-0.2.0.jar` from `mods/` and start it again. To go back to 0.1.0, put
`mcbridge-0.1.0.jar` back in `mods/` from your backup. The client-side tools do not need the server side.

## Status

The jar builds, and a chest read passed on a local dev server (with a Java 8 build of the same source). The three
server tools (`server_status`, `server_block` and `server_scan_region`) have not yet been tried over the network or
on a real server, so try the Test steps when a restart and a rollback are convenient.

Known issue in 0.2.0: item counts for Drawers, barrels and similar big storage can be wrong. A fix (0.2.1) is not yet
published.
