@echo off
rem Copies the server's daily database backups to Documents\wecare-backups on this PC.
rem Do this now and then, so you still have your data even if the server is lost.
setlocal
cd /d "%~dp0.."
set "SERVER=%~1"
if "%SERVER%"=="" if exist "deploy\server-ip.txt" set /p SERVER=<"deploy\server-ip.txt"
if "%SERVER%"=="" set /p SERVER=Server IP address: 
set "DEST=%USERPROFILE%\Documents\wecare-backups"
if not exist "%DEST%" mkdir "%DEST%"
scp "root@%SERVER%:/opt/wecare/backups/*.dump" "%DEST%\"
echo.
echo Backups are in %DEST%
pause
