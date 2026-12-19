@echo off
cd /d "%~dp0"
call mvn -q compile
if errorlevel 1 (
 pause
 exit /b 1
)
start "Thi Tham A" cmd /c call Chay.cmd
start "Thi Tham B" cmd /c call Chay.cmd
