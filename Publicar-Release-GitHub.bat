@echo off
rem Publica a versao atual do NewSystem no GitHub (repositorio ademar1969/newsystem).
rem Antes: gerar o target\NewSystemV1.jar e escrever o target\release-vX.Y.Z.md
cd /d "%~dp0"
set "GITDIR=%LOCALAPPDATA%\Programs\Git"
if not exist "%GITDIR%\usr\bin\bash.exe" set "GITDIR=%ProgramFiles%\Git"
if not exist "%GITDIR%\usr\bin\bash.exe" (
    echo Git Bash nao encontrado.
    pause
    exit /b 1
)
set "PATH=%GITDIR%\usr\bin;%GITDIR%\ucrt64\bin;%GITDIR%\mingw64\bin;%GITDIR%\cmd;%PATH%"
bash publicar-release.sh
echo.
pause
