@echo off
title Fechar tunel NewSystem
echo Fechando o tunel da nuvem (porta 18091)...
rem 1) fecha a janela do TUNEL-NUVEM-SEDUC.bat (senao ela reabre o tunel)
taskkill /FI "WINDOWTITLE eq Tunel NewSystem - IntegraNuvem*" /T /F >nul 2>&1
rem 2) fecha so o ssh que esta usando a porta 18091 (outros ssh continuam)
for /f "tokens=5" %%p in ('netstat -ano ^| findstr "127.0.0.1:18091" ^| findstr LISTENING') do taskkill /PID %%p /F >nul 2>&1
timeout /t 2 >nul
netstat -ano | findstr "127.0.0.1:18091" | findstr LISTENING >nul
if errorlevel 1 (echo Tunel FECHADO.) else (echo Nao consegui fechar o tunel. Feche a janela dele manualmente.)
pause
