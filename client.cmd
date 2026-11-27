@echo off
REM ---------------------------------------------------------------------------
REM Lance le client JavaFX de LiveBid.
REM ---------------------------------------------------------------------------
setlocal
cd /d "%~dp0"
call "%~dp0mvnw.cmd" -q -B install -DskipTests || exit /b 1
call "%~dp0mvnw.cmd" -q -B -pl livebid-client javafx:run
