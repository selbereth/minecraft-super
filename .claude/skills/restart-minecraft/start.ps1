# Starts a closed GT New Horizons client and joins a multiplayer server, with no clicks.
# Windows only. CurseForge is asked to launch the instance through its own curseforge:// link, so it
# uses the player's CurseForge login. The game is then restarted once by restart.ps1 with --server and
# --port added. This script reads no account token; restart.ps1 keeps the command line in memory only.
param(
    [string]$Instance,     # instance folder; default: .local\paths.md, else the only GT New Horizons one
    [string]$Server,       # host; default: -ServerName, else the last server in logs\latest.log, else the only saved one
    [int]$Port,
    [string]$ServerName,   # name of an entry in the game's server list
    [switch]$DryRun,       # report what would happen, start nothing
    [int]$LaunchTimeoutSec = 180,
    [int]$JoinTimeoutSec = 480
)
$ErrorActionPreference = 'Stop'

# The saved server list is uncompressed NBT.
function Read-SavedServers($path) {
    $b = [IO.File]::ReadAllBytes($path)
    $script:pos = 0
    function Read-Number($n) { $v = [long]0; for ($i = 0; $i -lt $n; $i++) { $v = $v * 256 + $b[$script:pos++] }; $v }
    function Read-Text { $n = Read-Number 2; $s = [Text.Encoding]::UTF8.GetString($b, $script:pos, $n); $script:pos += $n; $s }
    function Read-Tag($type) {
        switch ($type) {
            1 { $script:pos += 1 }
            2 { $script:pos += 2 }
            3 { $script:pos += 4 }
            4 { $script:pos += 8 }
            5 { $script:pos += 4 }
            6 { $script:pos += 8 }
            7 { $n = Read-Number 4; $script:pos += $n }
            8 { Read-Text }
            9 { $t = Read-Number 1; $n = Read-Number 4; for ($i = 0; $i -lt $n; $i++) { Read-Tag $t } }
            10 {
                $map = @{}
                while ($t = Read-Number 1) { $name = Read-Text; $map[$name] = @(Read-Tag $t) }
                if ($map.ContainsKey('ip')) { [pscustomobject]@{ Name = "$($map['name'])"; Address = "$($map['ip'])" } }
                else { foreach ($v in $map.Values) { $v | Where-Object { $_ -is [pscustomobject] } } }
            }
            11 { $n = Read-Number 4; $script:pos += 4 * $n }
            default { throw "Unknown tag type $type in servers.dat." }
        }
    }
    $root = Read-Number 1
    $null = Read-Text
    Read-Tag $root
}

if (-not $Instance) {
    $saved = Join-Path $PSScriptRoot '..\..\..\.local\paths.md'
    if ((Test-Path -LiteralPath $saved) -and ((Get-Content -LiteralPath $saved -Raw) -match '(?m)^Minecraft instance:\s*(.+?)\s*$')) {
        $Instance = $Matches[1]
    } else {
        $found = @(Get-ChildItem -Directory (Join-Path $env:USERPROFILE 'curseforge\minecraft\Instances') -EA SilentlyContinue |
            Where-Object { Test-Path -Path (Join-Path ([WildcardPattern]::Escape($_.FullName)) 'mods\gregtech*.jar') })
        if ($found.Count -ne 1) { Write-Output "NO_INSTANCE: found $($found.Count) GT New Horizons instances. Pass -Instance."; exit 2 }
        $Instance = $found[0].FullName
    }
}
$Instance = $Instance.TrimEnd('\', '/')

function Get-Game {
    Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" | Where-Object {
        $_.CommandLine -match '--gameDir\s+(?:"([^"]+)"|(\S+))' -and "$($Matches[1])$($Matches[2])".TrimEnd('\', '/') -eq $Instance
    }
}
if (Get-Game) { Write-Output 'ALREADY_RUNNING: this instance is open. Use restart.ps1 to restart it and rejoin.'; exit 9 }

if (-not $Server) {
    $list = Join-Path $Instance 'servers.dat'
    $log = Join-Path $Instance 'logs\latest.log'
    $last = if (-not $ServerName -and (Test-Path -LiteralPath $log)) {
        Select-String -LiteralPath $log -Pattern 'Connecting to ([^,\s]+), (\d+)' | Select-Object -Last 1
    }
    if ($last) {
        $Server = $last.Matches[0].Groups[1].Value
        if (-not $Port) { $Port = [int]$last.Matches[0].Groups[2].Value }
    } elseif (Test-Path -LiteralPath $list) {
        $entries = @(Read-SavedServers $list)
        if ($ServerName) { $entries = @($entries | Where-Object { $_.Name -eq $ServerName }) }
        if ($entries.Count -eq 1) {
            $Server = $entries[0].Address
            if ($Server -match '^(.+):(\d+)$') { $Server = $Matches[1]; if (-not $Port) { $Port = [int]$Matches[2] } }
        }
    }
}
if (-not $Server) { Write-Output 'NO_SERVER: pass -ServerName (a saved server) or -Server and -Port.'; exit 4 }
if (-not $Port) { $Port = 25565 }
if ($Server -notmatch '^[A-Za-z0-9._:-]+$') { Write-Output 'BAD_SERVER: unexpected characters in the server name.'; exit 4 }

$meta = Get-Content -LiteralPath (Join-Path $Instance 'minecraftinstance.json') -Raw | ConvertFrom-Json
if ("$($meta.guid)" -notmatch '^[A-Za-z0-9-]+$') { Write-Output 'NO_INSTANCE: minecraftinstance.json has no usable guid.'; exit 2 }
$link = "curseforge://launch-game?instanceId=$($meta.guid)&gameId=432"
if ($DryRun) { Write-Output "DRY_RUN: would open $link, then join $Server port $Port. Nothing started."; exit 0 }

Write-Output 'Asking CurseForge to start the instance.'
Start-Process $link
$until = (Get-Date).AddSeconds($LaunchTimeoutSec)
while (-not (Get-Game) -and (Get-Date) -lt $until) { Start-Sleep -Seconds 2 }
if (-not (Get-Game)) {
    Write-Output "NOT_LAUNCHED: no game after $LaunchTimeoutSec s. CurseForge may be signed out, updating, or using the Minecraft Launcher."
    exit 10
}
Start-Sleep -Seconds 5   # restart it early, before the mods load

& (Join-Path $PSScriptRoot 'restart.ps1') -Instance $Instance -Server $Server -Port $Port -Force -JoinTimeoutSec $JoinTimeoutSec
exit $LASTEXITCODE
