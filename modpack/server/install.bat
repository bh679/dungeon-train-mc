@echo off
rem Dungeon Train server pack: install or update. Needs Java 21 or newer.
cd /d "%~dp0"
java Install.java %*
if errorlevel 1 pause
