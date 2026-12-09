@echo off
title Tunel NewSystem - IntegraNuvem
echo Tunel para a nuvem pela porta 22 (a rede da SEDUC bloqueia a 8091).
echo Deixe esta janela aberta enquanto usar o celular. Para parar: feche a janela.
echo No integracao.properties deste PC: NUVEM_URL=https://127.0.0.1:18091
:de_novo
ssh -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 -N -L 18091:127.0.0.1:8091 oracle-aplica
echo Tunel caiu. Reabrindo em 10 segundos...
timeout /t 10 >nul
goto de_novo
