# Pulls this repo and installs its client jars into a Minecraft instance.
# The rules are in AGENTS.md, "Give me the latest update". Which jars to install comes from the README tables.
# Exit code: 0 done, 1 something needs attention, 2 could not run.
param(
    [string]$Instance,
    [switch]$DryRun,   # report only, change nothing in the instance
    [switch]$NoPull
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path

function Stop-Update($message) {
    Write-Output "ERROR: $message"
    exit 2
}

function Get-Sha($path) { (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLower() }

function Read-ZipText($zip, $name) {
    $entry = $zip.GetEntry($name)
    if (-not $entry) { return $null }
    $reader = New-Object System.IO.StreamReader($entry.Open())
    try { $reader.ReadToEnd() } finally { $reader.Dispose() }
}

# Mod ids and version of a jar, from META-INF/mods.toml.
function Get-ModInfo($path) {
    # Share everything, so a jar that a running game holds can still be read.
    $stream = [System.IO.File]::Open($path, 'Open', 'Read', 'ReadWrite, Delete')
    try {
        $zip = New-Object System.IO.Compression.ZipArchive($stream)
        $toml = Read-ZipText $zip 'META-INF/mods.toml'
        $ids = @()
        $version = $null
        if ($toml) {
            foreach ($block in ($toml -split '\[\[mods\]\]' | Select-Object -Skip 1)) {
                $block = ($block -split '(?m)^\s*\[')[0]
                if ($block -match '(?m)^\s*modId\s*=\s*["'']([^"'']+)') { $ids += $Matches[1] }
                if (-not $version -and $block -match '(?m)^\s*version\s*=\s*["'']([^"'']+)') { $version = $Matches[1] }
            }
            if ($version -like '*${*' -and (Read-ZipText $zip 'META-INF/MANIFEST.MF') -match 'Implementation-Version:\s*(\S+)') {
                $version = $Matches[1]
            }
        }
        [pscustomobject]@{ Ids = $ids; Version = $version }
    } finally { $stream.Dispose() }
}

# Rows of the table under a README heading, as arrays of cells.
function Get-TableRows($lines, $heading) {
    $inside = $false
    $rows = @()
    foreach ($line in $lines) {
        if ($line -match '^## ') { $inside = $line.StartsWith("## $heading") }
        elseif ($inside -and $line.StartsWith('|')) {
            $rows += , @($line.Trim('|').Split('|') | ForEach-Object { $_.Trim() })
        }
    }
    if ($rows.Count -lt 3) { Stop-Update "README.md has no '$heading' table." }
    $rows | Select-Object -Skip 2 | ForEach-Object { , $_ }
}

function Get-Code($cell) { if ($cell -match '`([^`]+)`') { $Matches[1] } }

# 1. Find the instance.
if (-not $Instance) {
    $saved = Join-Path $repo '.local\paths.md'
    if ((Test-Path $saved) -and ((Get-Content $saved -Raw) -match '(?m)^Minecraft instance:\s*(.+?)\s*$')) {
        $Instance = $Matches[1]
    } else {
        $found = @(Get-ChildItem (Join-Path $env:USERPROFILE 'curseforge\minecraft\Instances') -Directory -Filter '*Project Infinity*' -ErrorAction SilentlyContinue)
        if ($found.Count -ne 1) { Stop-Update "found $($found.Count) Project Infinity instances. Pass -Instance <path>." }
        $Instance = $found[0].FullName
    }
}
$mods = Join-Path $Instance 'mods'
if (-not (Test-Path -LiteralPath $mods)) { Stop-Update "no mods folder in $Instance" }
Write-Output "Instance: $Instance"

# 2. Pull.
$before = git -C $repo rev-parse HEAD
if (-not $NoPull) {
    $branch = git -C $repo branch --show-current
    if ($branch -ne 'main') { Stop-Update "the clone is on '$branch', not main." }
    $ErrorActionPreference = 'Continue'   # git writes progress to stderr
    $pull = git -C $repo pull --ff-only origin main 2>&1
    $ErrorActionPreference = 'Stop'
    if ($LASTEXITCODE -ne 0) { Stop-Update "git pull failed:`n$($pull -join "`n")" }
}
$after = git -C $repo rev-parse HEAD
Write-Output "Repo: $($before.Substring(0,7)) -> $($after.Substring(0,7))"

# 3. What the README says a client gets.
$readme = Get-Content (Join-Path $repo 'README.md') -Encoding UTF8
$wanted = @()
foreach ($row in (Get-TableRows $readme 'Patched mods')) {
    $folder = Get-Code $row[0]
    if ($row[3] -notmatch '^client') { continue }
    # Pack-file patches (not jars) are applied by hand; the updater skips them.
    if ($row[2] -match '^none' -or $row[1] -match '^none') { Write-Output "SKIPPED (not a jar, apply by hand): $folder"; continue }
    # A folder can hold a client and a server jar, so take the one with the row's SHA-256.
    $sha = Get-Code $row[4]
    $jars = @(Get-ChildItem (Join-Path $repo $folder) -Filter *.jar | Where-Object { (Get-Sha $_.FullName) -eq $sha })
    if (-not $jars) { Stop-Update "no jar in $folder has the SHA-256 in its README row." }
    $wanted += [pscustomobject]@{ Id = Get-Code $row[1]; Jar = $jars[0].FullName; Sha = $sha; Replaces = $row[2] }
}
foreach ($row in (Get-TableRows $readme 'Ready-to-install jars')) {
    $jar = Get-Code $row[0]
    if (-not $jar -or $row[2] -notmatch '^client') { continue }
    $wanted += [pscustomobject]@{ Id = Get-Code $row[1]; Jar = Join-Path $repo $jar; Sha = Get-Code $row[3]; Replaces = $null }
}

# 4. What is installed.
$installed = @()
$problems = 0
foreach ($file in (Get-ChildItem -LiteralPath $mods -Filter *.jar -File)) {
    try { $info = Get-ModInfo $file.FullName }
    catch { Write-Output "WARNING: could not read $($file.Name)"; continue }
    $installed += [pscustomobject]@{ File = $file; Ids = $info.Ids; Version = $info.Version }
}

# 5. Install.
$backup = Join-Path $Instance ('backup-' + (Get-Date -Format 'yyyy-MM-dd-HHmmss'))
$changed = 0
foreach ($w in $wanted) {
    $name = Split-Path $w.Jar -Leaf
    $info = Get-ModInfo $w.Jar
    if ((Get-Sha $w.Jar) -ne $w.Sha -or $info.Ids -notcontains $w.Id -or $name -like '*SERVERONLY*') {
        Write-Output "PROBLEM $($w.Id): $name does not match its README row. Not installed."
        $problems++; continue
    }
    $have = @($installed | Where-Object { $_.Ids -contains $w.Id })
    $same = @($have | Where-Object { (Get-Sha $_.File.FullName) -eq $w.Sha })
    if ($have.Count -eq 1 -and $same.Count -eq 1) { Write-Output "OK      $($w.Id)"; continue }
    if ($w.Replaces) {
        if (-not $have) {
            Write-Output "SKIP    $($w.Id): the mod it patches is not installed."
            continue
        }
        $other = @($have | Where-Object { $_.Version -ne $w.Replaces -and $_.Version -notlike "$($w.Replaces)-*" })
        if ($other) {
            Write-Output "PROBLEM $($w.Id): installed version $($other[0].Version), the patch is for $($w.Replaces). Not installed."
            $problems++; continue
        }
    }
    $old = ($have | ForEach-Object { $_.File.Name }) -join ', '
    if (-not $old) { $old = 'nothing' }
    if ($DryRun) { Write-Output "WOULD   $($w.Id): $old -> $name"; $changed++; continue }

    $moved = @()
    try {
        foreach ($h in $have) {
            New-Item -ItemType Directory -Force $backup | Out-Null
            $to = Join-Path $backup $h.File.Name
            [System.IO.File]::Move($h.File.FullName, $to)
            $moved += [pscustomobject]@{ From = $h.File.FullName; To = $to; Version = $h.Version }
        }
        [System.IO.File]::Copy($w.Jar, (Join-Path $mods $name), $false)
    } catch {
        # Put back what was moved, so the mod is never left missing or doubled.
        foreach ($m in $moved) { [System.IO.File]::Move($m.To, $m.From) }
        Write-Output "PROBLEM $($w.Id): not installed. $($_.Exception.Message)"
        $problems++; continue
    }
    foreach ($m in $moved) {
        $file = Split-Path $m.From -Leaf
        $stock = if ($w.Replaces -and ($file -like "*$($w.Replaces).jar" -or $file -like "*$($m.Version).jar")) { ' (stock jar)' } else { '' }
        Add-Content (Join-Path $backup 'notes.txt') "$($w.Id): $file$stock, replaced by $name"
    }
    Write-Output "UPDATED $($w.Id): $old -> $name"
    $changed++
}

# 6. Report.
$projects = @(git -C $repo diff --name-only $before $after | ForEach-Object { ($_ -split '/')[0] } |
    Where-Object { $_ -match '^(mc-bridge|ae-all-pattern|ae2-status-ui)' } | Sort-Object -Unique)
if (-not $projects) { $projects = @('none') }
Write-Output "Projects changed by this pull: $($projects -join ', ')"
if (-not $changed) { Write-Output 'Nothing to install.' }
if (Test-Path -LiteralPath $backup) {
    Write-Output "Roll back: copy the old jar from $backup into mods\ and remove the new one."
}
if ($problems) { exit 1 }
exit 0
