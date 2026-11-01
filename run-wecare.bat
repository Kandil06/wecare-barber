@echo off
title We Care server
cd /d "%~dp0"
where java >NUL 2>NUL || (echo Java was not found. Install Java 25 or newer from https://adoptium.net and try again. & pause & exit /b 1)
java -version
set RUN_ARGS=
echo Starting the PostgreSQL database (needs Docker Desktop running) ...
docker compose up -d --wait db
if errorlevel 1 (
  echo.
  echo *** Could not start PostgreSQL. Is Docker Desktop open and "running"? ***
  echo *** Starting with the temporary in-memory database instead: everything is wiped when you close this window. ***
  echo.
  set RUN_ARGS=-Dspring-boot.run.profiles=h2
)
echo Starting We Care on http://localhost:8080 ...
start "" cmd /c "timeout /t 45 >NUL & start http://localhost:8080"
rem Your admin account is created the first time the server starts with ADMIN_EMAIL and ADMIN_PASSWORD set.
rem They live in wecare-secrets.bat (never uploaded to GitHub). Copy wecare-secrets.example.bat to start one.
if exist wecare-secrets.bat call wecare-secrets.bat
call mvnw.cmd spring-boot:run %RUN_ARGS%
pause
