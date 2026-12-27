@rem Launch the local community helper from the project folder.
@echo off
chcp 65001 >nul
cd /d "%~dp0server"
where python.exe >nul 2>&1
if errorlevel 1 (
    "C:\ProgramData\anaconda3\python.exe" -B share.py
) else (
    python.exe -B share.py
)
pause
