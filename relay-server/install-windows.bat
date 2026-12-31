@echo off
cd /d "%~dp0"
title CP-E35Q Live Studio — Headless YouTube Relay
echo ========================================================
echo   CP Plus CP-E35Q Live Studio — Relay Setup (Windows)
echo ========================================================

where node >nul 2>nul
if %errorlevel% neq 0 (
  echo [ERROR] Node.js 20+ is not installed. Download from https://nodejs.org
  pause
  exit /b 1
)

where ffmpeg >nul 2>nul
if %errorlevel% neq 0 (
  echo [WARN] FFmpeg not found on PATH. Installing via winget...
  winget install -e --id Gyan.FFmpeg
)

if not exist .env (
  copy .env.example .env >nul
)

echo Installing relay dependencies...
call npm install --omit=dev

echo.
echo Starting CP-E35Q Live Studio Relay on http://localhost:8787
echo Open that URL in your browser OR enter your PC LAN IP in the Android app.
echo.
node src/index.js
pause
