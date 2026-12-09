@echo off
setlocal EnableExtensions EnableDelayedExpansion
title NewSystem - Liberar pasta e atualizar
rem =====================================================================
rem  NewSystem - libera a pasta do sistema e (opcional) atualiza a versao
rem
rem  COMO USAR: deixe este arquivo em qualquer lugar (ex.: Area de Trabalho),
rem             clique com o botao direito > Executar como administrador
rem             e, quando pedir, cole o caminho da pasta do NewSystemV1.jar.
rem             (se ele estiver na mesma pasta do jar, nao pergunta nada)
rem
rem  1) fecha o NewSystem;  2) da permissao de Modificar ao grupo Usuarios;
rem  3) (opcional) baixa a versao mais nova do GitHub e troca o jar
rem     (guarda o atual como NewSystemV1.jar.bak);  4) abre o sistema.
rem  Nao usa PowerShell (o antivirus AVG bloqueia).
rem =====================================================================

set "URL=https://github.com/ademar1969/newsystem/releases/latest/download/NewSystemV1.jar"

echo.
echo  ==============================================================
echo    NewSystem - Liberar pasta e atualizar
echo  ==============================================================
echo.

rem ---- precisa ser administrador ----
net session >nul 2>&1
if errorlevel 1 (
    echo  [ERRO] Rode este arquivo como ADMINISTRADOR:
    echo         botao direito no arquivo ^> Executar como administrador.
    echo.
    pause
    exit /b 1
)

rem ---- pasta do sistema: a informada / a do proprio .bat / perguntada ----
set "PASTA=%~1"
if "%PASTA%"=="" if exist "%~dp0NewSystemV1.jar" set "PASTA=%~dp0"
if not "%PASTA%"=="" goto temPasta
echo  Abra a pasta do NewSystem no Explorer (onde fica o NewSystemV1.jar),
echo  clique na barra de endereco, copie o caminho (Ctrl+C)
echo  e cole aqui (clique com o botao direito do mouse para colar).
echo.
set /p "PASTA=  Pasta do NewSystem: "
:temPasta
set "PASTA=%PASTA:"=%"
if "%PASTA%"=="" exit /b 1
if "%PASTA:~-1%"=="\" set "PASTA=%PASTA:~0,-1%"
set "JAR=%PASTA%\NewSystemV1.jar"
if not exist "%PASTA%\" (
    echo.
    echo  [ERRO] A pasta nao existe: %PASTA%
    echo.
    pause
    exit /b 1
)
echo.
echo    Pasta: %PASTA%
echo.

rem ---- 1) fecha o NewSystem ----
echo  [1/4] Fechando o NewSystem (se estiver aberto)...
wmic process where "name='javaw.exe' and commandline like '%%NewSystemV1%%'" call terminate >nul 2>&1
wmic process where "name='java.exe' and commandline like '%%NewSystemV1%%'" call terminate >nul 2>&1
timeout /t 3 /nobreak >nul
where wmic >nul 2>&1
if errorlevel 1 (
    echo         Feche o NewSystem se estiver aberto e tecle algo para continuar.
    pause >nul
)

rem ---- 2) permissoes (ANTES de conferir o jar: a pasta pode estar ate sem leitura) ----
rem registro na Area de Trabalho de quem rodou (a pasta do sistema pode estar bloqueada)
set "LOG=%USERPROFILE%\Desktop\NewSystem-liberar-log.txt"
echo ===== %DATE% %TIME% - pasta: %PASTA% > "%LOG%"
whoami >> "%LOG%" 2>&1
echo  [2/4] Liberando a pasta para os usuarios do Windows...
echo  ---- dono / permissoes ANTES ---- >> "%LOG%"
icacls "%PASTA%" >> "%LOG%" 2>&1
echo  ---- takeown ---- >> "%LOG%"
takeown /f "%PASTA%" /r /d S >> "%LOG%" 2>&1
if errorlevel 1 takeown /f "%PASTA%" /r /d Y >> "%LOG%" 2>&1
rem *S-1-5-32-545 = grupo Usuarios (funciona no Windows em portugues ou ingles)
echo  ---- icacls grant ---- >> "%LOG%"
icacls "%PASTA%" /grant *S-1-5-32-545:(OI)(CI)M /T /C >> "%LOG%" 2>&1
echo  ---- permissoes DEPOIS ---- >> "%LOG%"
icacls "%PASTA%" >> "%LOG%" 2>&1
rem teste real: consegue gravar um arquivo na pasta?
echo teste > "%PASTA%\_teste_escrita.tmp" 2>> "%LOG%"
if exist "%PASTA%\_teste_escrita.tmp" (
    del /f /q "%PASTA%\_teste_escrita.tmp" >nul 2>&1
    echo         Pasta liberada: ja da para gravar nela.
    echo  TESTE DE ESCRITA: OK >> "%LOG%"
) else (
    echo.
    echo         [ERRO] Mesmo como administrador o Windows NAO deixa gravar nesta pasta.
    echo         Causas comuns: antivirus ^(AVG - Escudo contra Ransomware / pasta protegida^),
    echo         "Acesso controlado a pastas" do Windows Defender, ou pasta de rede.
    echo         Mande o arquivo NewSystem-liberar-log.txt da Area de Trabalho para o suporte.
    echo  TESTE DE ESCRITA: FALHOU >> "%LOG%"
    echo.
    pause
    exit /b 1
)
if not exist "%JAR%" (
    echo         [ATENCAO] Nao achei o NewSystemV1.jar nesta pasta.
    echo         Se quiser, responda S abaixo para baixar e instalar agora.
)

rem ---- 3) atualizacao (opcional) ----
echo.
choice /c SN /m "  [3/4] Baixar e instalar a versao mais nova do GitHub agora"
if errorlevel 2 goto abrir

where curl >nul 2>&1
if errorlevel 1 (
    echo         [ATENCAO] Este Windows nao tem o curl. Baixe pelo navegador:
    echo         %URL%
    echo         e copie para esta pasta com o nome NewSystemV1.jar
    goto abrir
)
echo         Baixando... aguarde (cerca de 60 MB)
del /f /q "%JAR%.novo" >nul 2>&1
curl -L --fail --silent --show-error -o "%JAR%.novo" "%URL%"
if errorlevel 1 (
    echo         [ERRO] Nao foi possivel baixar. Confira a internet / o antivirus.
    del /f /q "%JAR%.novo" >nul 2>&1
    goto abrir
)
rem confere o tamanho (arquivo de erro tem poucos KB)
for %%A in ("%JAR%.novo") do set "TAM=%%~zA"
if !TAM! LSS 1000000 (
    echo         [ERRO] O arquivo baixado esta incompleto ^(!TAM! bytes^). Nada foi trocado.
    del /f /q "%JAR%.novo" >nul 2>&1
    goto abrir
)
if exist "%JAR%" copy /y "%JAR%" "%JAR%.bak" >nul
move /y "%JAR%.novo" "%JAR%" >nul
if errorlevel 1 (
    echo         [ERRO] Nao foi possivel trocar o jar. Voltando a versao anterior...
    if exist "%JAR%.bak" copy /y "%JAR%.bak" "%JAR%" >nul
) else (
    echo         Versao nova instalada. A anterior ficou em NewSystemV1.jar.bak
)

:abrir
rem ---- 4) abre o NewSystem ----
echo.
if not exist "%JAR%" (
    echo  [4/4] NewSystemV1.jar nao encontrado: o sistema nao foi aberto.
    goto fim
)
echo  [4/4] Abrindo o NewSystem...
where javaw >nul 2>&1
if errorlevel 1 (
    rem sem o javaw no PATH: abre pelo programa padrao do Windows para .jar
    start "" /d "%PASTA%" "%JAR%"
) else (
    start "" /d "%PASTA%" javaw -jar "%JAR%"
)
echo.
echo  Pronto! Pode fechar esta janela.
:fim
echo.
pause
endlocal
