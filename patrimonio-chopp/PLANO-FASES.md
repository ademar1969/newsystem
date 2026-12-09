# Plano em fases — Controle de Patrimônio e Logística (Chopp Kremer)

Data: 13/11/2026 · Base: [REVISAO-ESPECIFICACAO.md](REVISAO-ESPECIFICACAO.md) · Situação: plano, nenhum código ainda.

**Foco:** o ciclo do barril. O objetivo da primeira metade do plano é chegar ao ponto em que **cada barril é rastreado
de ponta a ponta** (fábrica → loja/cliente → volta), mesmo que a NF-e e o PDV ainda sejam feitos pelos sistemas atuais.

---

## Premissas adotadas (enquanto as perguntas 1 a 13 não forem respondidas)

Cada premissa diz qual pergunta da revisão ela substitui. Se a resposta for diferente, muda só a fase indicada.

| # | Premissa | Pergunta | Afeta |
|---|---|---|---|
| P1 | O caminhão **traz barris vazios** e leva cheios: a esteira lê nos dois sentidos. | 1 | Fase 4 |
| P2 | Quem fatura o chopp e emite a remessa em comodato é a **fábrica**. | 2 | Fases 5 e 9 |
| P3 | O PDV das lojas continua sendo o **VendaNF atual**; a integração vem no fim. | 3 | Fase 9 |
| P4 | Na 1ª versão há **um banco central só** (na nuvem); fábrica e lojas acessam pela web. Banco local/offline da fábrica vem na Fase 10. | 4 | Fase 10 |
| P5 | Chopeira e cilindro usam **o mesmo mecanismo** do barril (etiqueta, extrato, comodato). | 5 | — |
| P6 | Comodato **sem prazo nem multa** na 1ª versão; só alerta de barril parado há mais de N dias (configurável). | 6 | Fase 8 |
| P7 | Etiqueta de **código de barras/QR impressa**; leitor USB que funciona como teclado. RFID na Fase 10. | 7 | Fases 1, 4 e 10 |
| P8 | Pedido de 50 L **pode** ser atendido com barris menores que somem 50 L. | 11 | Fase 4 |
| P9 | Gás: o cilindro cheio é **trocado** pelo vazio do cliente. | 12 | Fase 7 |

## Tecnologia

| Parte | Escolha | Observação |
|---|---|---|
| Servidor | Java 17 + Spring Boot 3 + Maven | Nesta máquina só há **Java 8**: é preciso instalar o JDK 17 (Temurin) ao lado, sem mexer no NewSystem. |
| Banco | MariaDB 10.6+ com **Flyway** (scripts de versão do banco) | O DDL da revisão vira os scripts `V1__...sql`, `V2__...sql`. |
| Telas web | Thymeleaf + Bootstrap; JavaScript só na esteira e no mapa | Mesma linguagem, um projeto só. |
| Mapa | Leaflet + OpenStreetMap; Nominatim e ViaCEP | Decidido: gratuito. |
| App | Android nativo (Java ou Kotlin), leitura pela câmera (ML Kit) | Build no seu Android Studio. |
| Servidor na nuvem | VM própria (pergunta 9 em aberto) | **Não usar** a VM do MySQL que não pode ser mexida. |
| Pasta | `patrimonio-chopp/` vira projeto Maven próprio (servidor) + `patrimonio-chopp-android/` | Separado do NewSystem; não entra no jar dele. |

---

## Fases

Tamanho: **P** = poucos dias · **M** = 1 a 2 semanas · **G** = mais de 2 semanas.

### Fase 0 — Fundação · P
- Projeto Spring Boot, Flyway, conexão MariaDB, perfis de usuário (ADMIN, PORTARIA, ESTEIRA, FATURAMENTO, LOJA, ENTREGADOR), login.
- Cadastros: **unidades** (fábrica, lojas), **clientes e choperias** com endereço completo, CEP pelo ViaCEP e
  latitude/longitude pelo Nominatim, com pino ajustável no mapa.
- Cadastro de **produtos** com "Controlar por unidade" e capacidade (Barril 5/10/15/20/30/50 L, cilindros, chopeira,
  Chopp Pilsen/Escuro..., Gás, marketing).
- **Pronto quando:** dá para entrar no sistema, cadastrar fábrica, lojas, clientes (aparecendo num mapa simples) e produtos.

### Fase 1 — Patrimônio do barril · M  ★ núcleo
- Cadastro de **equipamentos** (cada barril com sua etiqueta), cadastro em lote ("50 barris de 50 L, etiquetas 000101 a 000150").
- **Impressão de etiquetas** com código de barras/QR.
- **Inventário inicial**: ler/digitar as etiquetas de todos os barris existentes e dizer onde estão.
- **Extrato** (histórico só de inclusão) e a **ficha do barril**: onde está, com quem, cheio/vazio, produto, lote, histórico.
- Envase e lavagem na fábrica: marcar barril como cheio (produto + lote) ou vazio/aguardando lavagem.
- Consulta "**onde estão os barris**" por local, situação e tipo.
- **Pronto quando:** todos os barris reais estão cadastrados e etiquetados e a ficha de qualquer um responde "onde está".

### Fase 2 — Pedidos · P
- Loja cria pedido em **material** (50 L de Pilsen, gás, chopeira, marketing venda/brinde), com cliente destino opcional.
- Envio para a fábrica, cancelamento, acompanhamento de status.
- **Pronto quando:** a loja lança um pedido e a fábrica vê a fila de pedidos.

### Fase 3 — Portaria · P
- Registrar **entrada**: veículo (placa), motorista, cliente ou loja atendido. Sem acesso a pedido.
- Painel dos veículos na fábrica: **aguardando** (vermelho/amarelo) × **liberado** (verde).
- Botão **SAÍDA** bloqueado até o faturamento liberar.
- **Pronto quando:** um caminhão entra, aparece no painel e só sai depois de liberado.

### Fase 4 — Esteira · M  ★ núcleo
- Esteira escolhe o **veículo presente** e o(s) **pedido(s)** dele.
- **ENTRADA**: ler os vazios que voltaram → baixa do comodato do cliente → **documento de devolução**.
- **SAÍDA**: ler os cheios → soma a capacidade no item do pedido (litros/kg) → conferência ao vivo na tela.
- Validações por leitura: duplicada, desconhecida, produto errado, barril vazio, barril em comodato com outro cliente, em manutenção/baixado.
- **Divergências** com decisão do operador: sobra (comodato extra, devolução, retirar) e falta (faturar parcial, aguardar).
- Marketing não controlado: o operador só confirma a quantidade.
- **Pronto quando:** um caminhão real passa pela esteira, a tela bate pedido × lido e as divergências ficam registradas.

### Fase 5 — Faturamento, comodato e liberação · M  ★ núcleo
- Faturamento vê os pedidos conferidos e gera o **contrato de comodato** (cabeçalho + barris pela etiqueta), com PDF para assinatura.
- 1ª versão: a **NF-e continua sendo emitida no NewSystem**; o faturamento informa o número/chave da nota no sistema
  (a emissão integrada fica para a Fase 9).
- **Liberar saída** (registra usuário e hora) → portaria fica verde.
- Na saída: barris passam para "em trânsito" para a loja/cliente, com evento no extrato.
- **Pronto quando:** o ciclo fábrica completo funciona: entrada → esteira → comodato → liberação → saída.

### Fase 6 — Loja · M
- **Recebimento** na loja com conferência (ler as etiquetas que chegaram; divergência avisa a fábrica).
- Estoque da loja: barris próprios da fábrica × próprios/alugados da loja.
- Entrega ao cliente e recolha de vazio **pela web** (antes do app existir).
- **Extrato por cliente**: que barris estão com ele, desde quando, em que comodato.
- **Pronto quando:** a loja recebe, entrega ao cliente e consulta o extrato dele.

### Fase 7 — App Android · G  ★ núcleo
- Login, ler o código pela câmera (ou digitar), ações **ENTREGAR** e **RECOLHER**, troca de cilindro.
- Grava **GPS** em cada leitura; oferece atualizar a posição da choperia se estiver longe do pino.
- **Fila offline**: grava no celular e envia quando houver rede (hora da leitura preservada).
- API REST no servidor para o app (com token por usuário/aparelho).
- **Pronto quando:** o entregador entrega e recolhe barris na choperia sem sinal, e tudo aparece no extrato ao voltar a rede.

> **Marco "barril rastreado de ponta a ponta"** = Fases 0 a 7.

### Fase 8 — Relatórios e mapa · M
- **Mapa de ativos** (Leaflet): fábrica, lojas, choperias com quantidade de barris, posição do último GPS de cada barril.
- **Auditoria de divergências** da esteira (sobras, faltas, devoluções, comodatos extras).
- Barris **parados** há mais de N dias, barris **extraviados**, giro do barril (dias por ciclo).
- Exportação para Excel.

### Fase 9 — NF-e integrada e PDV · G
- Emissão de NF-e direto do sistema: **venda** do chopp/gás, **remessa em comodato** e **retorno**, **brinde**
  (CFOPs confirmados com o contador), reaproveitando o que já existe de NF-e no NewSystem (certificado A1 por CNPJ).
- Portaria só fica verde com a nota **autorizada** (ou em contingência).
- Integração com o **VendaNF**: a venda no PDV movimenta barris/estoque deste sistema.

### Fase 10 — Robustez multiunidade e hardware · G
- **MariaDB local na fábrica** com sincronização com a nuvem (portaria e esteira funcionando sem internet).
- **RFID** na esteira (leitor fixo), se for adotado.
- **OCR de placa** na portaria (LGPD: sem guardar imagem de documento sem necessidade).

---

## Ordem e dependências

```
F0 ─► F1 ─► F2 ─► F3 ─► F4 ─► F5 ─► F6 ─► F7   (marco: barril ponta a ponta)
                                         └► F8
                         F5 ─────────────────► F9
                         F4/F5 ──────────────► F10
```

F8, F9 e F10 podem ser feitas em qualquer ordem depois do marco.

## O que precisa estar decidido antes de cada fase

| Antes da fase | Decisão |
|---|---|
| 0 | Onde fica o servidor na nuvem (pergunta 9); instalar JDK 17 |
| 1 | Formato da etiqueta (código de barras ou QR) e impressora de etiquetas (pergunta 7) |
| 4 | Confirmar P1 (vazios no caminhão) e P8 (barris menores somando o pedido) |
| 5 | Modelo do contrato de comodato (texto jurídico) |
| 6 | Se a loja confere o recebimento lendo etiqueta ou só confirma |
| 7 | Java ou Kotlin no app; celulares usados pelos entregadores |
| 9 | CFOPs com o contador; se o PDV é mesmo o VendaNF (pergunta 3) |
| 10 | Se as lojas também precisam de banco local (pergunta 4) |

## Próximo passo

Começar a **Fase 0** (esqueleto Spring Boot + MariaDB + Flyway com os cadastros), assim que o JDK 17 estiver
instalado e o local do servidor estiver definido — para desenvolver, dá para usar um MariaDB local nesta máquina.
