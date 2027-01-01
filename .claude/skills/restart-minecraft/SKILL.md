---
name: restart-minecraft
description: Restart the GT New Horizons game client and rejoin the multiplayer server. Use when the user asks to restart, relaunch or reboot Minecraft or the game, to rejoin or reconnect to the server with a fresh client, or to restart so a new mod jar or config change loads.
---

# Restart Minecraft and rejoin the server

Restarts the **client** only. It does not restart the server. Windows only.

Being asked to restart is permission to close this instance's game. Do not close any other Java process.

## Run

Run the script with the PowerShell tool, from the repo root, with a 600000 ms tool timeout (startup takes a few minutes):

```powershell
& .\.claude\skills\restart-minecraft\restart.ps1
```

It finds the running GT New Horizons game. If it picks none or more than one, add `-Instance "<path>"`. If PowerShell refuses to run scripts, tell the player; don't change or bypass the execution policy.

It closes the game window normally, starts the game again with the same launch arguments plus `--server` and `--port`, and waits until the server sends chat. The server is the last one in `logs/latest.log`. Add `-Server <host> -Port <port>` to choose another, or `-DryRun` to check without closing anything.

Never print, log or save the game's command line: it holds the account's access token.

## Changing files while the game is closed

To swap a mod jar or edit a config, run the script in the background with `-HoldFile <path of a file that does not exist yet>`. It closes the game and waits. Check that the game process is gone, make the change, then create that file and the script starts the game again. It starts anyway after 15 minutes (`-HoldTimeoutSec`).

## Results

| Output starts with | What to do |
|---|---|
| `JOINED` | Confirm with the `mc-bridge` `take_screenshot` tool if it is connected, then report. |
| `NOT_RUNNING` | See "Game not running" below. |
| `STILL_RUNNING` | Take a screenshot. Ask before rerunning with `-Force`. |
| `EXITED` | Read the newest file in `crash-reports/` and the end of the log. |
| `CONNECT_FAILED`, `TIMEOUT` | Take a screenshot and say what is on it. The server may be down or restarting. |
| `MULTIPLE`, `NO_SERVER`, `BAD_SERVER` | Do what the message says. |

## Game not running

The script needs a running game to copy the launch arguments from. Start it first: ask the user to press **Play** on the GT New Horizons instance in CurseForge, or, if they want you to do it, use computer use on CurseForge. Then join from the main menu with Multiplayer, or run the script once the main menu is up.

## Limits

- The game started this way is not tracked by CurseForge, so its Play button stays active. Don't press it while the game is open.
- It is started from the agent's shell, so quitting or updating the Claude app may close it.
- The saved login is reused. If the server rejects the session, start the game from CurseForge instead.
