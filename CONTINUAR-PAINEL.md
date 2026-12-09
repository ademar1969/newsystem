# Continuar em outra máquina — Painel de Gestão / NewSystem (30/11/2026)

## Onde está cada coisa
- **NewSystem (fonte):** esta pasta do OneDrive (sincroniza sozinha). Versão publicada: **1.22.0** (GitHub ademar1969/newsystem → Releases).
  Fonte também no repositório privado do NewSystem (clone usado para publicar).
- **IntegraNuvem / Painel (fonte):** repositório privado no GitHub (o mesmo `origin` do clone `infonte`). Último commit: **1.14.0**.
  Instalado no servidor: **1.14.0** (`/opt/integranuvem/IntegraNuvem.jar`, backups `IntegraNuvem-OLD-antes-*.jar`).
- **Servidor:** VM Oracle `oracle-aplica` (Painel em https://gestao.aplicadigital.app.br, Caddy → 127.0.0.1:8091).
  Para acessar de outra máquina é preciso a **chave SSH** e a entrada `oracle-aplica` no `~/.ssh/config` (copiar da máquina atual).
- **Manual do pedido pela internet:** `MANUAL-PEDIDO-PELA-INTERNET.html` (nesta pasta).

## O que foi feito hoje
- Painel 1.11 → 1.14: Notas com coluna NF-e/NFC-e, número abre DANFE/cupom, XML, **E-mail** (enviado pela loja) e **WhatsApp**
  (celular: compartilhar com PDF anexo; computador: baixa o PDF e abre o WhatsApp); **Novo pedido** (App de Vendas da loja dentro
  do Painel, imprimir DANFE em outra loja/matriz); **login com o mesmo usuário e senha do NewSystem**; Usuários lista os do NewSystem com "Alterar".
- NewSystem 1.20 → 1.22: DANFE/XML para o Painel, celular acha produto sem loja (chopeiras da Kremer), pedido pelo Painel, e-mail da nota pelo Painel.
- Kremer = LUCIENE LEITE BUFFET, CNPJ 11.241.428/0001-42 (cliente 7 na nuvem). Login no Painel com `luciene` já funcionou.

## Pendências
- Kremer: atualizar o NewSystem para 1.22.0 e testar Novo pedido / E-mail / WhatsApp com a loja conectada.
- Cadastrar cliente pelo CNPJ e emitir nota pelo Painel: feito via Novo pedido (testar com loja real).
- Crediário por loja (matriz e filiais) no Painel e no fluxo de caixa.
- Depois: levar a integração para o VendasNFe, sem mexer no funcionamento atual.
- Suporte Remoto: som e câmera 1:1 em andamento numa sessão separada (pasta `remoto-v1.22-ultima`, repositório privado
  `suporte-remoto-fonte`); depois sala de reunião até 5 pessoas e Android.

## Build (lembrete)
- NewSystem: `JAVA_HOME=%USERPROFILE%\.jdks\ms-17.0.21.0.2` + mvn do IntelliJ `-o -q -DskipTests package` (apagar `target/classes`, nunca `mvn clean`).
- Publicar: `publicar-release.sh` (precisa do token do GitHub configurado na máquina).
