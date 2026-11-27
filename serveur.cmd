@echo off
REM ---------------------------------------------------------------------------
REM Lance le serveur LiveBid (registre RMI sur le port 1099).
REM Options possibles, passées telles quelles a Maven :
REM   serveur.cmd -Djava.rmi.server.hostname=192.168.1.10   (demo sur 2 machines)
REM   serveur.cmd -Dlivebid.rmi.port=2099
REM ---------------------------------------------------------------------------
setlocal
cd /d "%~dp0"
echo [LiveBid] Compilation...
call "%~dp0mvnw.cmd" -q -B install -DskipTests || exit /b 1
echo [LiveBid] Demarrage du serveur...
call "%~dp0mvnw.cmd" -q -B -pl livebid-serveur exec:java %*
