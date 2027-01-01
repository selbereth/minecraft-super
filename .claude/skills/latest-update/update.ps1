# Pulls this repo and installs its client jars into a Minecraft instance.
# For GT New Horizons (Minecraft 1.7.10). The rules are in AGENTS.md, "Give me the latest update".
# Which jars to install comes from the README table.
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

# Mod ids of a jar, from mcmod.info (Forge 1.7.10). The file is often not strict JSON, so don't parse it.
function Get-ModIds($path) {
    # Share everything, so a jar that a running game holds can still be read.
    $stream = [System.IO.File]::Open($path, 'Open', 'Read', 'ReadWrite, Delete')
    try {
        $zip = New-Object System.IO.Compression.ZipArchive($stream)
        $info = Read-ZipText $zip 'mcmod.info'
        if ($info) { [regex]::Matches($info, '(?i)"modid"\s*:\s*"([^"]+)"') | ForEach-Object { $_.Groups[1].Value } }
    } finally { $stream.Dispose() }
}

# Our patched copies of pack mods, and the pack version each was made from. One is only installed over that
# version (or an earlier build of ours on it), so a pack update is never downgraded.
$patched = @{ findit = '1.4.9' }

function Get-ModVersion($path) {
    $stream = [System.IO.File]::Open($path, 'Open', 'Read', 'ReadWrite, Delete')
    try {
        $zip = New-Object System.IO.Compression.ZipArchive($stream)
        $info = Read-ZipText $zip 'mcmod.info'
        if ($info -and $info -match '(?i)"version"\s*:\s*"([^"]+)"') { $Matches[1] }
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
        $found = @(Get-ChildItem (Join-Path $env:USERPROFILE 'curseforge\minecraft\Instances') -Directory -Filter '*GT New Horizons*' -ErrorAction SilentlyContinue)
        if ($found.Count -ne 1) { Stop-Update "found $($found.Count) GT New Horizons instances. Pass -Instance <path>." }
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
# Columns: Jar | Mod id | SHA-256 | Side | Server needs it | Source
$readme = Get-Content (Join-Path $repo 'README.md') -Encoding UTF8
$wanted = @()
foreach ($row in (Get-TableRows $readme 'Ready-to-install jars')) {
    if ($row[3] -notmatch '^client') { continue }
    if ($row[0] -notmatch '\]\(([^)]+\.jar)\)') { Stop-Update "no jar link in README row: $($row[0])" }
    $jar = Join-Path $repo $Matches[1]
    if (-not (Test-Path -LiteralPath $jar)) { Stop-Update "README.md links a missing jar: $jar" }
    $wanted += [pscustomobject]@{ Id = Get-Code $row[1]; Jar = $jar; Sha = Get-Code $row[2] }
}
if (-not $wanted) { Stop-Update 'README.md lists no client jars.' }

# 4. What is installed.
$installed = @()
$problems = 0
foreach ($file in (Get-ChildItem -LiteralPath $mods -Filter *.jar -File)) {
    try { $ids = @(Get-ModIds $file.FullName) }
    catch { Write-Output "WARNING: could not read $($file.Name)"; continue }
    $installed += [pscustomobject]@{ File = $file; Ids = $ids }
}

# 5. Install.
$backup = Join-Path $Instance ('backup-' + (Get-Date -Format 'yyyy-MM-dd-HHmmss'))
$changed = 0
foreach ($w in $wanted) {
    $name = Split-Path $w.Jar -Leaf
    $ids = @(Get-ModIds $w.Jar)
    if ((Get-Sha $w.Jar) -ne $w.Sha -or $ids -notcontains $w.Id -or $name -like '*SERVERONLY*') {
        Write-Output "PROBLEM $($w.Id): $name does not match its README row. Not installed."
        $problems++; continue
    }
    $have = @($installed | Where-Object { $_.Ids -contains $w.Id })
    $same = @($have | Where-Object { (Get-Sha $_.File.FullName) -eq $w.Sha })
    if ($have.Count -eq 1 -and $same.Count -eq 1) { Write-Output "OK      $($w.Id)"; continue }
    if ($patched.ContainsKey($w.Id)) {
        $base = $patched[$w.Id]
        $versions = @($have | ForEach-Object { Get-ModVersion $_.File.FullName })
        $other = @($versions | Where-Object { $_ -ne $base -and $_ -notlike "$base-*" })
        if (-not $have -or $other) {
            $found = if ($have) { "version $($other -join ', ')" } else { 'no copy of it' }
            Write-Output "PROBLEM $($w.Id): our jar patches $base, this instance has $found. Not installed."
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
            $moved += [pscustomobject]@{ From = $h.File.FullName; To = $to }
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
        Add-Content (Join-Path $backup 'notes.txt') "$($w.Id): $file, replaced by $name"
    }
    Write-Output "UPDATED $($w.Id): $old -> $name"
    $changed++
}

# 6. Report.
$projects = @(git -C $repo diff --name-only $before $after | ForEach-Object { ($_ -split '/')[0] } |
    Where-Object { $_ -match '-1\.7\.10$' } | Sort-Object -Unique)
if (-not $projects) { $projects = @('none') }
Write-Output "Projects changed by this pull: $($projects -join ', ')"
if (-not $changed) { Write-Output 'Nothing to install.' }
if (Test-Path -LiteralPath $backup) {
    Write-Output "Roll back: copy the old jar from $backup into mods\ and remove the new one."
}
if ($problems) { exit 1 }
exit 0
