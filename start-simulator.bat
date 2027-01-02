@echo off
cd /d "%~dp0"
set BACKEND_URL=https://device-ops-backend.onrender.com
echo Starting Device Simulator -> %BACKEND_URL%
"C:\Program Files\Java\jdk-25.0.2\bin\java.exe" -jar simulator\target\device-simulator-1.0.0.jar
pause
