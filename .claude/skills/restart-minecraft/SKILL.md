---
name: restart-minecraft
description: Start or restart the GT New Horizons game client and join the multiplayer server. Use when the user asks to start, open, launch, restart, relaunch or reboot Minecraft or the game, to rejoin or reconnect to the server with a fresh client, or to restart so a new mod jar or config change loads.
---

# Start or restart Minecraft and join the server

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

Run `start.ps1`, the same way as above:

```powershell
& .\.claude\skills\restart-minecraft\start.ps1
```

It needs no clicks. It opens `curseforge://launch-game?instanceId=<guid>&gameId=432` (the guid is in the
instance's `minecraftinstance.json`), so CurseForge starts the game with the player's own login. Once the game
process appears, it runs `restart.ps1 -Force`, which closes that early start and starts it again with `--server`
and `--port`. It then reports as `restart.ps1` does.

The server is the last one in `logs/latest.log`. Use `-ServerName "<name in the server list>"` or `-Server <host>
-Port <port>` to choose another. `-Instance "<path>"` chooses the instance; `-DryRun` starts nothing.

| Output starts with | What to do |
|---|---|
| `ALREADY_RUNNING` | Use `restart.ps1`. |
| `NOT_LAUNCHED` | Look at CurseForge: it may be signed out or updating, or set to use the Minecraft Launcher. Never type a password for the player. |
| `NO_INSTANCE`, `NO_SERVER`, `BAD_SERVER` | Do what the message says. |

Tried on 2027-01-01 with CurseForge already open. Starting with CurseForge closed has not been tried.

## Desktop shortcut

`play.ps1` is for a player's own desktop shortcut, so they can get into the game without an agent. It runs
`start.ps1`, only brings the window to the front if the game is already open, and keeps its console open on a
failure. The shortcut's target is `pwsh.exe` with `-NoProfile -File "<repo>\.claude\skills\restart-minecraft\play.ps1"`.

## Limits

- A game started by either script is not tracked by CurseForge, so its Play button stays active. Don't press it while the game is open.
- It is started from the agent's shell, so quitting or updating the Claude app may close it.
- The saved login is reused. If the server rejects the session, start the game from CurseForge instead.
