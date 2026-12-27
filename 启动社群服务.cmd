@rem Launch the local community helper from the project folder.
@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0server\start-local.ps1"
pause
