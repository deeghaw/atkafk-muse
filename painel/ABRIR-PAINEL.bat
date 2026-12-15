@echo off
chcp 65001 >nul
cd /d "%~dp0"
where python >nul 2>nul
if %errorlevel%==0 (
  python painel_estrategista.py
) else (
  py painel_estrategista.py
)
pause
