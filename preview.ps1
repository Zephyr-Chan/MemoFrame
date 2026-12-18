# Windows PowerShell 5.1 or PowerShell 7. Run from any directory.
param(
    [ValidatePattern('^[A-Za-z0-9_.-]+$')][string]$Avd = 'Medium_Phone',
    [ValidateRange(5554,5682)][int]$Port = 5570,
    [switch]$Once,
    [switch]$Attach
)

$ErrorActionPreference = 'Stop'
if ($Port % 2) { throw 'Choose an even emulator port.' }
$serial = "emulator-$Port"
$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
$sdk = $env:ANDROID_HOME
$local = Join-Path $PSScriptRoot 'local.properties'
if (Test-Path -LiteralPath $local) {
    $line = Get-Content -LiteralPath $local | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
    if ($line) { $sdk = $line.Substring(8).Trim().Replace('\:', ':').Replace('\\', '\') }
}
if (!$sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$emulator = Join-Path $sdk 'emulator\emulator.exe'
foreach ($tool in @($adb,$emulator)) {
    if (!(Test-Path -LiteralPath $tool)) { throw "Missing $tool. Set sdk.dir or ANDROID_HOME." }
}
if (!$env:JAVA_HOME) {
    $jbr = @((Join-Path (Split-Path $sdk) 'Android Studio\jbr'), "$env:ProgramFiles\Android\Android Studio\jbr") |
        Where-Object { Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe') } | Select-Object -First 1
    if ($jbr) { $env:JAVA_HOME = $jbr }
}

function Test-MemoDevice {
    return [bool]((& $adb devices) -match "^$serial\s+device$")
}

function Assert-MemoAvd {
    $name = & $adb -s $serial emu avd name
    if ($LASTEXITCODE -ne 0 -or $name -notcontains $Avd) {
        throw "Port $Port does not belong to $Avd. Choose another preview port."
    }
}

function Get-MemoSourceStamp {
    # Ignore build outputs, IDE files, test fixtures and Toolkit. Detect removals too.
    $files = Get-ChildItem -LiteralPath 'app\src\main','docs\db' -File -Recurse
    return ($files | ForEach-Object { "$($_.FullName)|$($_.Length)|$($_.LastWriteTimeUtc.Ticks)" }) -join "`n"
}

function Publish-MemoPreview {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    Write-Host "[$(Get-Date -Format HH:mm:ss)] Building MemoFrame..."
    & .\gradlew.bat --offline --console plain -q :app:assembleDebug
    if ($LASTEXITCODE -ne 0) { throw 'Build failed. The previous installed version is unchanged.' }
    Assert-MemoAvd
    & $adb -s $serial install -r $apk
    if ($LASTEXITCODE -ne 0) { throw 'Install failed. No app data has been cleared.' }
    & $adb -s $serial shell am start -W -n com.memoframe.app/.MainActivity
    if ($LASTEXITCODE -ne 0) { throw 'Could not start MemoFrame.' }
    Write-Host "[$(Get-Date -Format HH:mm:ss)] Preview updated in $([math]::Round($timer.Elapsed.TotalSeconds,1)) s."
}

Push-Location -LiteralPath $PSScriptRoot
$guard = New-Object System.Threading.Mutex($false, "Local\MemoFramePreview-$Port")
$owner = $false
try {
    $owner = $guard.WaitOne(0)
    if (!$owner) { Write-Host "A preview is already running on $serial."; return }
    & $adb start-server
    if (!(Test-MemoDevice)) {
        if ($Attach) { throw "$serial is not running." }
        if ((& $adb devices) -match "^$serial\s") { throw "$serial is present but not ready." }
        if ((& $emulator -list-avds) -notcontains $Avd) { throw "AVD $Avd not found. Pass -Avd NAME." }
        Write-Host "Opening $Avd in a temporary interactive window..."
        $window = Start-Process -FilePath $emulator -ArgumentList @('-avd',$Avd,'-port',$Port,'-read-only','-no-snapshot','-no-boot-anim') -PassThru -WindowStyle Normal
        $deadline = (Get-Date).AddMinutes(3)
        while (!(Test-MemoDevice)) {
            if ($window.HasExited -or (Get-Date) -gt $deadline) { throw 'Emulator did not start.' }
            Start-Sleep -Seconds 2
        }
    }
    Assert-MemoAvd
    $deadline = (Get-Date).AddMinutes(3)
    while ((& $adb -s $serial shell getprop sys.boot_completed) -ne '1') {
        if ((Get-Date) -gt $deadline) { throw 'Android boot timed out.' }
        Start-Sleep -Seconds 2
    }
    $last = Get-MemoSourceStamp
    if (!$Attach) { Publish-MemoPreview }
    if ($Once) { return }
    Write-Host "Watching app/src/main and docs/db on $serial. Close the emulator or press Ctrl+C to stop."
    $checks = 0
    while ($true) {
        Start-Sleep -Milliseconds 850
        if (++$checks -ge 6) {
            if (!(Test-MemoDevice)) { break }
            $checks = 0
        }
        $next = Get-MemoSourceStamp
        if ($next -eq $last) { continue }
        Start-Sleep -Milliseconds 550
        if ($next -ne (Get-MemoSourceStamp)) { continue }
        $last = $next
        try { Publish-MemoPreview } catch { Write-Warning "$_ Waiting for the next save." }
    }
} finally {
    if ($owner) { $guard.ReleaseMutex() }
    $guard.Dispose()
    Pop-Location
}
