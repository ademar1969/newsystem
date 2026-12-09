@echo off
rem ============================================================
rem  RODAR NO COMPUTADOR DE CASA (o que ja acessa a VM Oracle).
rem  Libera a chave do PC do TRABALHO na VM mysql-micro
rem  (164.152.253.184, usuario opc). Pode rodar mais de uma vez:
rem  se a chave ja estiver la, nao duplica.
rem  Para tirar o acesso depois: apagar a linha "pc-trabalho-lembreremedio"
rem  do arquivo ~/.ssh/authorized_keys na VM.
rem ============================================================
echo Liberando o acesso do PC do trabalho na VM Oracle...
echo.
ssh opc@164.152.253.184 "mkdir -p ~/.ssh && chmod 700 ~/.ssh && touch ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys && (grep -qxF 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOsZPr8DeMZV9biyj9fYG2bJva2ZUrIxuk4yp/6TGg+s pc-trabalho-lembreremedio' ~/.ssh/authorized_keys || echo 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOsZPr8DeMZV9biyj9fYG2bJva2ZUrIxuk4yp/6TGg+s pc-trabalho-lembreremedio' >> ~/.ssh/authorized_keys) && echo OK: chave do trabalho liberada && grep -c . ~/.ssh/authorized_keys"
echo.
echo Se apareceu "OK: chave do trabalho liberada", esta pronto.
echo Se deu "Permission denied", no SSH de casa voce usa outra chave ou outro usuario:
echo   rode o mesmo comando com o seu jeito de entrar, por exemplo  ssh -i C:\caminho\da\chave opc@164.152.253.184
pause