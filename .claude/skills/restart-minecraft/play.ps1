# What a desktop shortcut runs: starts GT New Horizons and joins the server with start.ps1.
# If the game is already open, it brings its window to the front and restarts nothing.
# The console window closes by itself on success and stays open when something goes wrong.
param(
    [string]$Instance,     # passed on to start.ps1
    [string]$ServerName    # passed on to start.ps1
)
$ErrorActionPreference = 'Stop'
$Host.UI.RawUI.WindowTitle = 'Starting GT New Horizons'

# A second double-click during a start must not launch a second game.
$mutex = [Threading.Mutex]::new($false, 'Local\gtnh-play')
try { $first = $mutex.WaitOne(0) } catch [Threading.AbandonedMutexException] { $first = $true }
if (-not $first) { Write-Host 'GT New Horizons is already being started.'; Start-Sleep -Seconds 4; exit 0 }

try {
    Write-Host 'Starting GT New Horizons. The game opens, closes once and opens again; that is expected.'
    Write-Host 'Leave this window open until it closes by itself (a few minutes).'
    $arguments = @{}
    if ($Instance) { $arguments.Instance = $Instance }
    if ($ServerName) { $arguments.ServerName = $ServerName }
    & (Join-Path $PSScriptRoot 'start.ps1') @arguments
    $code = $LASTEXITCODE

    if ($code -eq 9) {
        # ALREADY_RUNNING
        $window = Get-Process javaw, java -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowTitle -match 'GT:? ?New Horizons|Minecraft' } | Select-Object -First 1
        if ($window) { $null = (New-Object -ComObject WScript.Shell).AppActivate($window.Id) }
        Write-Host 'The game is already open.'
        Start-Sleep -Seconds 4
        exit 0
    }
} catch {
    Write-Host "ERROR: $_"
    $code = 1
} finally {
    $mutex.ReleaseMutex()
}

if ($code -ne 0) { $null = Read-Host 'Could not get into the game (see above). Press Enter to close' }
exit $code
