# Join meeting test (5 Jan 2027 SCHC interim)

This is the meeting-day procedure for issue 51. The capture script records logs
continuously. You do not need to copy logcat every few minutes.

SCHC interim: 5 Jan 2027, 14:00–15:00 UTC (16:00–17:00 Israel). The room usually
opens about 15 minutes early.

Use the phone as you would in a real meeting, including locking and unlocking it
more than once. Join is supposed to keep working across those lock cycles.

## What to enable before the meeting

1. Use the **debug** APK from branch `ys-51`. Release builds hide these logs.
2. Phone: USB debugging on, USB cable left connected. Unlock once to start.
   After that, lock and unlock normally. Do not change the screen timeout for
   this test.
3. PC: Android `adb` available. This repo’s usual path is
   `C:\Users\yaron\Applications\Android\Sdk\platform-tools\adb.exe`.
4. Install the debug build, then **force-stop and reopen** the app so Gecko
   console output is enabled in a fresh process:

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.19.10-hotspot"
$env:Path = "C:\Users\yaron\Applications\Android\Sdk\platform-tools;$env:JAVA_HOME\bin;$env:Path"
cd "c:\Users\yaron\misc\IETF Schedule\ietfsched"
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am force-stop org.ietf.ietfsched
```

5. Confirm the installed package is debuggable:

```powershell
adb shell dumpsys package org.ietf.ietfsched | findstr DEBUGGABLE
```

No extra Android “logging” toggle is required. The debug app already writes
`JoinDiag` lines. The capture script enlarges the phone logcat buffer to 16 MB
and streams it to a file for the whole meeting.

## Start capture

Leave this running from before you open Join until after you leave the session.
Use either a PowerShell window or the `.bat` wrapper. Do not close that window
until the meeting is over.

PowerShell:

```powershell
cd "c:\Users\yaron\misc\IETF Schedule\ietfsched"
powershell -ExecutionPolicy Bypass -File .\tools\capture_join_meeting.ps1
```

Or double-click:

`tools\capture_join_meeting.bat`

Default output folder:

`%USERPROFILE%\ietf-join-logs\<date-time>\`

The script:

- checks that the phone is connected and the app is a debug build
- sets logcat buffer size to 16 MB and clears old logs
- streams logcat to `logcat-full.txt` until you press Ctrl+C
- every 30 seconds saves a screenshot, UI dump, and screen/focus state
- if USB drops, waits and restarts logcat when the phone returns
- on stop, writes `join-diag.txt` with Join/Gecko lines only

Keep the whole folder. Screenshots show whatever is on the phone, including the
Meetecho page and the lock screen.

## During the meeting

Open **Sessions**, search `schc`, and open **INT - schc - SCHC interim mock**.
Join uses `https://meetings.conf.meetecho.com/interim/?session=36180`.

Log in with Datatracker yourself. Leave the PowerShell or `.bat` capture window
open.

Stay in the meeting long enough to see whether Meetecho drops (issue 51 was
~30 min). Use the phone normally:

- watch Join, including with the screen turning off or locking
- lock and unlock several times, then confirm Join is still usable
- switch to Agenda / Content / Notes, then back to Join
- Home, then return to the same session
- if Meetecho shows disconnected / server-gone after unlock or a long stay,
  note the clock time, then tap the circular-arrow **Reload Join** icon left of
  Share

The in-app reload control is icon-only and appears only while Join is selected.

## After the meeting

1. Press Ctrl+C in the PowerShell or `.bat` capture window.
2. Keep `%USERPROFILE%\ietf-join-logs\<date-time>\`.
3. Useful first look:

```powershell
Select-String -Path $env:USERPROFILE\ietf-join-logs\*\join-diag.txt -Pattern "heartbeat|onPause|onResume|tabChanged|setActive|manual reload|recover|CRASH|KILL|pageStart|title"
```

Disconnect without navigation will **not** produce a page reload line. Look for
the last healthy heartbeat, lock/unlock (`onPause` / `onResume`), any recover /
crash / kill line, and the matching screenshot/UI dump around the time the page
looked dead. A lock should **not** show `setActive false` while the session
screen is still open.

4. After the logs have been reviewed, delete the capture folders under
   `%USERPROFILE%\ietf-join-logs\`, including the screenshots. They add up
   quickly and are only needed while diagnosing issue 51.

## Mock code to remove before a production merge

The mock exists only so this branch can open the 5 Jan interim. Remove all of
the following. Keep the keep-alive, Reload Join control, and `JoinDiag` logs
unless a later change decides otherwise.

1. Delete `app/src/main/java/org/ietf/ietfsched/io/JoinInterimMock.java`.
2. `HomeActivity.java`
   - remove `import org.ietf.ietfsched.io.JoinInterimMock;`
   - remove `JoinInterimMock.ensureInstalled(this);` from `onResume()`
3. `SyncService.java`
   - remove `import org.ietf.ietfsched.io.JoinInterimMock;`
   - remove `JoinInterimMock.ensureInstalled(getContentResolver());` after agenda import
4. `SessionDetailFragment.java`
   - remove `import org.ietf.ietfsched.io.JoinInterimMock;`
   - remove `JoinInterimMock.ensureInstalled(getActivity());` from `onCreate()`
5. After installing a build without the mock, run a meeting sync or clear app
   data so the mock session row `mock-schc-interim-36180` disappears from Sessions.
6. Delete `dev-docs/JOIN_MEETING_TEST.md`. It is only for this interim experiment
   and should not stay in the repo indefinitely.

Not part of the mock (do **not** delete just to remove the mock):

- `GeckoViewHelper.setActive` keep-alive
- Join reload menu item / strings
- `JoinDiag` meeting logs
- `tools/capture_join_meeting.ps1` and `tools/capture_join_meeting.bat`