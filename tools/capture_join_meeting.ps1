# Continuous Join/Meetecho capture for a live meeting.
# Keeps logcat, screenshots, UI dumps, and focus/power state on disk until you stop it.
# Does not require copying logs by hand.

param(
    [string]$OutDir = "",
    [int]$SnapshotSeconds = 30,
    [int]$SmokeSeconds = 0,
    [string]$Adb = "",
    [string]$Serial = "45301JEKB03937"
)

$ErrorActionPreference = "Stop"
$Package = "org.ietf.ietfsched"

function Find-Adb {
    param([string]$Explicit)
    if ($Explicit -and (Test-Path $Explicit)) {
        return $Explicit
    }
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) {
        return $cmd.Source
    }
    $sdkAdb = "C:\Users\yaron\Applications\Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $sdkAdb) {
        return $sdkAdb
    }
    throw "adb not found. Install Android platform-tools or pass -Adb."
}

function Invoke-Adb {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$AdbArgs)
    if ($Serial) {
        & $script:AdbPath -s $Serial @AdbArgs
    } else {
        & $script:AdbPath @AdbArgs
    }
}

function Get-DeviceState {
    $lines = & $script:AdbPath devices
    foreach ($line in $lines) {
        if ($Serial) {
            if ($line -match "^$Serial\s+(\S+)") {
                return $Matches[1]
            }
        } elseif ($line -match "^(\S+)\s+device$") {
            $script:Serial = $Matches[1]
            return "device"
        }
    }
    return "missing"
}

function Write-Status {
    param([string]$Message)
    $stamp = Get-Date -Format "yyyy-MM-dd HH:mm:ss"
    $line = "$stamp $Message"
    Write-Host $line
    Add-Content -Path $script:StatusLog -Value $line
}

function Start-LogcatProcess {
    if ($script:LogcatProc -and -not $script:LogcatProc.HasExited) {
        return
    }
    $launcher = Join-Path $OutDir "run-logcat.cmd"
    $serialArg = ""
    if ($Serial) {
        $serialArg = "-s $Serial "
    }
    @(
        "@echo off"
        "`"$script:AdbPath`" ${serialArg}logcat -v threadtime -b main -b system -b crash >> `"$script:FullLog`" 2>> `"$script:LogcatErr`""
    ) | Set-Content -Path $launcher -Encoding ASCII
    $script:LogcatProc = Start-Process -FilePath $launcher -PassThru -WindowStyle Hidden
    Start-Sleep -Milliseconds 500
    if ($script:LogcatProc.HasExited) {
        throw "logcat failed to start. See $script:LogcatErr"
    }
    Write-Status "logcat started pid=$($script:LogcatProc.Id)"
}

function Stop-LogcatProcess {
    if ($script:LogcatProc) {
        cmd /c "taskkill /PID $($script:LogcatProc.Id) /T /F >NUL 2>&1"
        Write-Status "logcat stopped"
        $script:LogcatProc = $null
    }
}

function Save-Snapshot {
    param([int]$Index)
    $stamp = Get-Date -Format "HHmmss"
    $prefix = "{0:D4}-{1}" -f $Index, $stamp
    $png = Join-Path $script:SnapDir "$prefix.png"
    $xml = Join-Path $script:SnapDir "$prefix.xml"
    $meta = Join-Path $script:SnapDir "$prefix.txt"

    try {
        $focus = Invoke-Adb shell dumpsys window | Select-String -Pattern "mCurrentFocus|mFocusedApp|mDreamingLockscreen|mShowingLockscreen"
        $power = Invoke-Adb shell dumpsys power | Select-String -Pattern "mWakefulness=|Display Power: state="
        $focus | Set-Content -Path $meta
        $power | Add-Content -Path $meta
    } catch {
        "focus/power dump failed: $_" | Set-Content -Path $meta
    }

    try {
        $pngTmp = Join-Path $env:TEMP "ietfsched-join-screencap.png"
        cmd /c "`"$script:AdbPath`" $(if ($Serial) { "-s $Serial " })exec-out screencap -p > `"$pngTmp`""
        if (Test-Path $pngTmp) {
            Copy-Item $pngTmp $png -Force
        }
    } catch {
        Write-Status "screenshot failed: $_"
    }

    try {
        Invoke-Adb shell uiautomator dump /sdcard/ietfsched-join-dump.xml | Out-Null
        Invoke-Adb pull /sdcard/ietfsched-join-dump.xml $xml | Out-Null
    } catch {
        Write-Status "UI dump failed: $_"
    }
}

$script:AdbPath = Find-Adb -Explicit $Adb
if (-not $OutDir) {
    $OutDir = Join-Path $env:USERPROFILE ("ietf-join-logs\" + (Get-Date -Format "yyyyMMdd-HHmmss"))
}
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$script:SnapDir = Join-Path $OutDir "snapshots"
New-Item -ItemType Directory -Force -Path $script:SnapDir | Out-Null
$script:FullLog = Join-Path $OutDir "logcat-full.txt"
$script:LogcatErr = Join-Path $OutDir "logcat-stderr.txt"
$script:StatusLog = Join-Path $OutDir "capture-status.txt"
$script:LogcatProc = $null

Write-Host ""
Write-Host "Join meeting capture"
Write-Host "Output: $OutDir"
Write-Host "Leave this window open for the whole session. Stop with Ctrl+C."
Write-Host "The script records logcat continuously and takes a screenshot/UI dump every $SnapshotSeconds seconds."
Write-Host ""

$state = Get-DeviceState
if ($state -ne "device") {
    throw "Phone $Serial is not ready (state=$state). Connect USB debugging and unlock the phone."
}

$pkg = Invoke-Adb shell dumpsys package $Package | Out-String
if ($pkg -notmatch "DEBUGGABLE") {
    throw "Installed $Package is not a debug build. Install the debug APK before the meeting; release builds hide these logs."
}

Invoke-Adb logcat -G 16M | Out-Null
Invoke-Adb logcat -c | Out-Null
Write-Status "cleared logcat and set buffer to 16M"
Write-Status "device=$Serial snapshotSeconds=$SnapshotSeconds"

$deadline = $null
if ($SmokeSeconds -gt 0) {
    $deadline = (Get-Date).AddSeconds($SmokeSeconds)
    Write-Status "smoke capture for $SmokeSeconds seconds"
}

$index = 0
try {
    Start-LogcatProcess
    while ($true) {
        if ($deadline -and (Get-Date) -ge $deadline) {
            Write-Status "smoke capture finished"
            break
        }

        $state = Get-DeviceState
        if ($state -ne "device") {
            Write-Status "phone not ready (state=$state); waiting for USB"
            Stop-LogcatProcess
            Start-Sleep -Seconds 5
            continue
        }

        if (-not $script:LogcatProc -or $script:LogcatProc.HasExited) {
            Write-Status "logcat process ended; restarting"
            Start-LogcatProcess
        }

        $index++
        Save-Snapshot -Index $index
        Write-Status "snapshot $index saved"
        Start-Sleep -Seconds $SnapshotSeconds
    }
} finally {
    Stop-LogcatProcess
    $diag = Join-Path $OutDir "join-diag.txt"
    if (Test-Path $script:FullLog) {
        Select-String -Path $script:FullLog -Pattern "JoinDiag|GeckoConsole|GeckoViewHelper|SessionJoinTabManager|SessionDetailFragment" |
            ForEach-Object { $_.Line } |
            Set-Content -Path $diag
    }
    Write-Status "capture complete. Files are in $OutDir"
    Write-Host ""
    Write-Host "Keep the whole folder. Useful files:"
    Write-Host "  logcat-full.txt     continuous device log"
    Write-Host "  join-diag.txt       Join/Gecko lines only"
    Write-Host "  snapshots\          screenshots and UI dumps every $SnapshotSeconds s"
}
