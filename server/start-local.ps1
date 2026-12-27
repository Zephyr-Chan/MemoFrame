# Start the local HTTP service backed by SQLite.
$ErrorActionPreference = 'Stop'
$server = Join-Path $PSScriptRoot 'community.py'
$db = Join-Path $PSScriptRoot 'community.sqlite3'
$health = 'http://127.0.0.1:8765/v1/health'
# Query the local health endpoint and verify that the expected service answered.
function Test-MemoFrameHealth {
    try { return (Invoke-RestMethod $health -TimeoutSec 2).ok -eq $true }
    catch { return $false }
}
if (!(Test-MemoFrameHealth)) {
    $python = (Get-Command python.exe -ErrorAction SilentlyContinue).Source
    if (!$python -or $python -like '*WindowsApps*') {
        $python = @('C:\ProgramData\anaconda3\python.exe', (Join-Path $env:USERPROFILE 'anaconda3\python.exe')) |
            Where-Object { Test-Path $_ } | Select-Object -First 1
    }
    if (!$python) { throw 'Install Python 3.12 or newer, then start this script again.' }
    $service = Start-Process -FilePath $python -WindowStyle Hidden -WorkingDirectory $PSScriptRoot -ArgumentList @(
        '-B', ('"' + $server + '"'), '--host', '127.0.0.1', '--port', '8765', '--db', ('"' + $db + '"')
    ) -PassThru
    for ($i = 0; $i -lt 15; $i++) {
        Start-Sleep -Milliseconds 400
        if ($service.HasExited) { throw 'Server failed to start. Check port 8765 and the database.' }
        if (Test-MemoFrameHealth) { break }
    }
    if (!(Test-MemoFrameHealth)) { throw 'Server did not answer.' }
    Write-Host "Server PID $($service.Id)"
}
Write-Host "MemoFrame OK: $health"
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
if (Test-Path (Join-Path $PSScriptRoot '../local.properties')) {
    $sdk = Get-Content (Join-Path $PSScriptRoot '../local.properties') | Where-Object { $_ -like 'sdk.dir=*' } | Select-Object -First 1
    if ($sdk) { $adb = Join-Path ($sdk.Substring(8).Replace('\\','\').Replace('\:',':')) 'platform-tools\adb.exe' }
}
if (Test-Path $adb) {
    foreach ($line in (& $adb devices)) {
        if ($line -match '^(\S+)\s+device$' -and $Matches[1] -notlike 'emulator-*') {
            & $adb -s $Matches[1] reverse tcp:8765 tcp:8765
            if ($LASTEXITCODE -eq 0) { Write-Host 'USB Android: http://127.0.0.1:8765' }
        }
    }
}
Write-Host 'Android emulator: http://10.0.2.2:8765'
