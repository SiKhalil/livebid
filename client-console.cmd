@echo off
REM ---------------------------------------------------------------------------
REM Lance le client TEXTE de test (phase 2).
REM Usage : client-console.cmd [hote] [port]      (par defaut : localhost 1099)
REM ---------------------------------------------------------------------------
setlocal
cd /d "%~dp0"
call "%~dp0mvnw.cmd" -q -B install -DskipTests || exit /b 1
call "%~dp0mvnw.cmd" -q -B -pl livebid-client exec:java "-Dexec.args=%*"
