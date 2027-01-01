@echo off
REM Double-click this file, or run it from cmd/PowerShell.
REM Leave the window open for the whole meeting. Stop with Ctrl+C.
cd /d "%~dp0\.."
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0capture_join_meeting.ps1"
echo.
echo Capture finished. Press any key to close this window.
pause >nul
