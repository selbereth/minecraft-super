# Restarts the running GT New Horizons client and rejoins the server.
# Windows only. Needs a game whose java command line has --gameDir (CurseForge does this).
# The launch command line holds the account's access token: it stays in memory
# and must never be printed, logged or written to disk.
param(
    [string]$Instance,   # instance folder; default: .local\paths.md, else the running GT New Horizons game
    [string]$Server,
    [int]$Port,
    [switch]$DryRun,   # report what would happen, change nothing
    [switch]$Force,    # kill the game if it does not close by itself
    [int]$JoinTimeoutSec = 480,
    [string]$HoldFile,   # after closing, wait for this file before starting again
    [int]$HoldTimeoutSec = 900
)
$ErrorActionPreference = 'Stop'

function Get-GameDir($commandLine) {
    if ($commandLine -match '--gameDir\s+(?:"([^"]+)"|(\S+))') { "$($Matches[1])$($Matches[2])".TrimEnd('\', '/') }
}

if (-not $Instance) {
    $saved = Join-Path $PSScriptRoot '..\..\..\.local\paths.md'
    if ((Test-Path -LiteralPath $saved) -and ((Get-Content -LiteralPath $saved -Raw) -match '(?m)^Minecraft instance:\s*(.+?)\s*$')) {
        $Instance = $Matches[1]
    }
}

$games = @(Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" | Where-Object {
    $dir = Get-GameDir $_.CommandLine
    if (-not $dir) { $false }
    elseif ($Instance) { $dir -eq $Instance.TrimEnd('\', '/') }
    else { Test-Path -Path (Join-Path ([WildcardPattern]::Escape($dir)) 'mods\gregtech*.jar') }
})
if ($games.Count -eq 0) { Write-Output 'NOT_RUNNING: no GT New Horizons game found running.'; exit 2 }
if ($games.Count -gt 1) { Write-Output "MULTIPLE: $($games.Count) matching games are running (PIDs $($games.ProcessId -join ', ')). Close all but one, or pass -Instance."; exit 3 }
$game = $games[0]
$exe = $game.ExecutablePath
$cmd = $game.CommandLine
$instance = Get-GameDir $cmd
$log = Join-Path $instance 'logs\latest.log'

# Server to rejoin: parameter, else the last one joined, else the one this game was started with.
if (-not $Server) {
    $last = if (Test-Path -LiteralPath $log) {
        Select-String -LiteralPath $log -Pattern 'Connecting to ([^,\s]+), (\d+)' | Select-Object -Last 1
    }
    if ($last) {
        $Server = $last.Matches[0].Groups[1].Value
        if (-not $Port) { $Port = [int]$last.Matches[0].Groups[2].Value }
    } elseif ($cmd -match '\s--server\s+(\S+)') {
        $Server = $Matches[1]
        if (-not $Port -and $cmd -match '\s--port\s+(\d+)') { $Port = [int]$Matches[1] }
    }
}
if (-not $Server) { Write-Output 'NO_SERVER: no server found in the log. Pass -Server and -Port.'; exit 4 }
if (-not $Port) { $Port = 25565 }
if ($Server -notmatch '^[A-Za-z0-9._:-]+$') { Write-Output 'BAD_SERVER: unexpected characters in the server name.'; exit 4 }

# Everything after the executable, with any earlier --server/--port replaced.
$argText = if ($cmd.StartsWith('"')) { $cmd.Substring($cmd.IndexOf('"', 1) + 1) } else { $cmd.Substring($cmd.IndexOf(' ')) }
$argText = ($argText -replace '\s--(server|port)\s+\S+', '').Trim() + " --server $Server --port $Port"

Write-Output "Game PID $($game.ProcessId); rejoin $Server port $Port."
if ($DryRun) { Write-Output "DRY_RUN: would close the game and start $exe again. Nothing changed."; exit 0 }

$proc = Get-Process -Id $game.ProcessId
if (-not $proc.CloseMainWindow() -or -not $proc.WaitForExit(90000)) {
    if (-not $Force) { Write-Output 'STILL_RUNNING: the game did not close within 90 s. Check its window, or rerun with -Force.'; exit 5 }
    Stop-Process -Id $proc.Id -Force
    $proc.WaitForExit(30000) | Out-Null
}
Write-Output 'Game closed.'
if ($HoldFile) {
    # The launch arguments stay in this process while the caller works on the closed game.
    $until = (Get-Date).AddSeconds($HoldTimeoutSec)
    while (-not (Test-Path -LiteralPath $HoldFile) -and (Get-Date) -lt $until) { Start-Sleep -Seconds 2 }
    if (-not (Test-Path -LiteralPath $HoldFile)) { Write-Output "HOLD_TIMEOUT: no go-ahead after $HoldTimeoutSec s; starting anyway." }
}
Write-Output 'Starting it again.'

$started = Get-Date
$new = Start-Process -FilePath $exe -ArgumentList $argText -WorkingDirectory $instance -PassThru
Write-Output "Started PID $($new.Id)."

while (((Get-Date) - $started).TotalSeconds -lt $JoinTimeoutSec) {
    Start-Sleep -Seconds 5
    if ($new.HasExited) { Write-Output "EXITED: the game stopped during startup (exit code $($new.ExitCode)). Check crash-reports and logs."; exit 6 }
    if (-not (Test-Path -LiteralPath $log) -or (Get-Item -LiteralPath $log).LastWriteTime -lt $started) { continue }
    $connect = Select-String -LiteralPath $log -Pattern 'Connecting to ' | Select-Object -Last 1
    if (-not $connect) { continue }
    $after = Get-Content -LiteralPath $log | Select-Object -Skip $connect.LineNumber
    if ($after -match '\[CHAT\]') { Write-Output "JOINED: connected to $Server port $Port after $([int]((Get-Date) - $started).TotalSeconds) s."; exit 0 }
    if ($after -match "Couldn't connect to server") { Write-Output 'CONNECT_FAILED: the game is up but could not reach the server.'; exit 7 }
}
Write-Output "TIMEOUT: no sign of joining after $JoinTimeoutSec s. Take a game screenshot to see what is on screen."
exit 8
