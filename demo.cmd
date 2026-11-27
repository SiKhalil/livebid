@echo off
REM ---------------------------------------------------------------------------
REM Demo LiveBid en une commande : broker + serveur + N clients JavaFX.
REM Usage : demo.cmd [nombre de clients]       (par defaut : 3)
REM Dossier d'ActiveMQ : variable ACTIVEMQ_HOME, sinon le dossier par defaut ci-dessous.
REM ---------------------------------------------------------------------------
setlocal
cd /d "%~dp0"
set CLIENTS=%1
if "%CLIENTS%"=="" set CLIENTS=3
if "%ACTIVEMQ_HOME%"=="" set ACTIVEMQ_HOME=%USERPROFILE%\Downloads\apache-activemq-6.3.3-bin\apache-activemq-6.3.3

echo [LiveBid] Compilation (une seule fois)...
call "%~dp0mvnw.cmd" -q -B install -DskipTests || exit /b 1

powershell -NoProfile -Command "if ((Test-NetConnection localhost -Port 61616 -WarningAction SilentlyContinue).TcpTestSucceeded) { exit 0 } else { exit 1 }"
if errorlevel 1 (
    echo [LiveBid] Demarrage du broker ActiveMQ...
    start "LiveBid - broker ActiveMQ" /D "%ACTIVEMQ_HOME%" cmd /c "bin\activemq.bat start"
    powershell -NoProfile -Command "for ($i=0; $i -lt 60; $i++) { if ((Test-NetConnection localhost -Port 61616 -WarningAction SilentlyContinue).TcpTestSucceeded) { exit 0 }; Start-Sleep 1 }; exit 1"
    if errorlevel 1 ( echo [LiveBid] Broker introuvable : verifier ACTIVEMQ_HOME & exit /b 1 )
) else (
    echo [LiveBid] Broker deja demarre.
)

echo [LiveBid] Demarrage du serveur...
start "LiveBid - serveur" cmd /k ""%~dp0mvnw.cmd" -q -B -pl livebid-serveur exec:java"
powershell -NoProfile -Command "for ($i=0; $i -lt 60; $i++) { if ((Test-NetConnection localhost -Port 1099 -WarningAction SilentlyContinue).TcpTestSucceeded) { exit 0 }; Start-Sleep 1 }; exit 1"
if errorlevel 1 ( echo [LiveBid] Le serveur ne demarre pas. & exit /b 1 )

echo [LiveBid] Ouverture de %CLIENTS% client(s) JavaFX...
for /L %%i in (1,1,%CLIENTS%) do (
    start "LiveBid - client %%i" cmd /c ""%~dp0mvnw.cmd" -q -B -pl livebid-client javafx:run"
)
echo [LiveBid] Pret. Connectez chaque client avec un pseudo different (ex. alice, bob, carol).