@echo off
rem Testa a versao gerada agora (target\NewSystemV1.jar) NESTE computador, com o banco do configuracao.xml desta pasta.
rem Nada e publicado: as lojas so recebem a versao quando ela for publicada no GitHub.
cd /d "%~dp0"
if not exist "target\NewSystemV1.jar" ( echo Falta o target\NewSystemV1.jar - gere o jar antes. & pause & exit /b 1 )
set "JAVAW=%USERPROFILE%\.jdks\ms-17.0.21.0.2\bin\javaw.exe"
if not exist "%JAVAW%" set "JAVAW=javaw"
start "" "%JAVAW%" -Dnewsystem.config="%~dp0configuracao.xml" -jar "%~dp0target\NewSystemV1.jar"
