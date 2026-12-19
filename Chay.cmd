@echo off
cd /d "%~dp0"
call mvn -q compile javafx:run
if errorlevel 1 pause
