@echo off
rem Uploads We Care to your server and (re)starts it. Double-click, or run:  deploy\publish.bat 1.2.3.4
rem First time: it installs everything on the server and asks for your domain and admin email.
rem After that: run it again whenever you change the code, and the server gets the new version.
setlocal
cd /d "%~dp0.."

set "SERVER=%~1"
if "%SERVER%"=="" if exist "deploy\server-ip.txt" set /p SERVER=<"deploy\server-ip.txt"
if "%SERVER%"=="" set /p SERVER=Server IP address (from Hetzner): 
if "%SERVER%"=="" ( echo No IP given. & pause & exit /b 1 )
> "deploy\server-ip.txt" echo %SERVER%

echo.
echo Packing the app...
set "PKG=%TEMP%\wecare-upload.tgz"
tar -czf "%PKG%" Dockerfile .dockerignore pom.xml mvnw .mvn src deploy\docker-compose.prod.yml deploy\Caddyfile deploy\backup.sh deploy\server-deploy.sh deploy\restore-backup.sh deploy\status.sh deploy\.env.example
if errorlevel 1 ( echo Packing failed. & pause & exit /b 1 )

echo Uploading to %SERVER% ...
scp "%PKG%" root@%SERVER%:/tmp/wecare-upload.tgz
if errorlevel 1 ( echo Upload failed. Check the IP and that you can log in with: ssh root@%SERVER% & pause & exit /b 1 )

echo Installing and starting on the server...
ssh -t root@%SERVER% "mkdir -p /opt/wecare && rm -rf /opt/wecare/src && tar -xzf /tmp/wecare-upload.tgz -C /opt/wecare && rm /tmp/wecare-upload.tgz && bash /opt/wecare/deploy/server-deploy.sh"

del "%PKG%" >nul 2>&1
echo.
pause
