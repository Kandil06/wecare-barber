@echo off
title Save We Care to GitHub
cd /d "%~dp0"
rem Saves every change in this folder as a new version and uploads it to your private GitHub repo.
rem Files listed in .gitignore (like wecare-secrets.bat with your password) are never uploaded.
git add -A
git diff --cached --quiet && echo No new changes to save. && goto push
set /p MSG=Describe what you changed (then press Enter):
if "%MSG%"=="" set MSG=Update
git commit -m "%MSG%"
:push
git push -u origin main
if errorlevel 1 (echo. & echo *** Upload failed. Check your internet and GitHub sign-in, then try again. ***) else (echo. & echo Saved to GitHub.)
pause
