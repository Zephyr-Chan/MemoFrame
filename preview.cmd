@echo off
setlocal
powershell.exe -NoProfile -File "%~dp0preview.ps1" %*
if errorlevel 1 pause
