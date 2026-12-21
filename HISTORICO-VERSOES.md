# Histórico de versões — NewSystem

A versão atual fica em `src/main/java/util/Versao.java` e aparece na tela de login e no Menu Principal.
A cada entrega: suba o número em `Versao.java` (e no `<version>` do `pom.xml`) e anote abaixo o que mudou.

- Correção pequena: 1.0.0 → 1.0.1
- Função nova: 1.0.1 → 1.1.0
- Mudança grande ou na estrutura do banco: 1.1.0 → 2.0.0

---

## 1.37.2 — 21/12/2026

- **Clonar pedido para orçamento**: cria um orçamento NOVO (ABERTO) com o cliente (nome, telefone, CPF/CNPJ, e-mail) e os itens de um pedido de venda, em **qualquer situação, inclusive CANCELADO**.
  - **Cancelar Pedido**: selecione o pedido e clique em **Clonar para Orçamento**; a tela de Orçamentos abre com o orçamento criado.
  - **Orçamentos**: botão **Clonar Pedido** (na edição e na consulta) pede o Nº do pedido.
  - O preço de cada item é o que foi cobrado no pedido (já com o desconto do item). Produto que não existe mais no cadastro fica de fora e aparece no aviso e na observação.
  - A observação do orçamento fica "Clonado do pedido Nº X (situação)".
  - **Não mexe** no estoque, na ficha do cliente, nas notas nem no pedido original. O estoque só baixa quando o orçamento for convertido em venda (F9), como sempre.

## 1.37.1 — 18/12/2026

- **Datas e horas dos relatórios**: apareciam com **3 horas a menos** do que foi gravado. Agora mostram a hora certa, também nas vendas antigas. Vale para vendas, pedido em A4, NF-e/NFC-e, segunda via do cupom, cancelamentos, devoluções, estoque, entrada de notas, faturamento, financeiro e crediário. Nada foi alterado no banco.
- **Extrato do crediário** e **histórico do cliente devedor** (Central de Relatórios): voltaram a abrir (davam erro de coluna).
- **Painel de Gestão**: vendas, crediário e movimentos de estoque passam a ir com a hora certa. O envio completo regrava as vendas dos últimos 60 dias.

## 1.37.0 — 17/12/2026

- **Crediário no Painel de Gestão**: a sincronização com a nuvem agora manda as **compras em aberto do crediário** desta loja, para a tela nova **Crediário** do Painel (lista de clientes devedores, com filtro de período). Precisa do Painel 1.18.0.
  - Os pagamentos abatem primeiro as compras mais antigas do cliente; vai para a nuvem só o que falta pagar de cada compra (cliente, CPF/CNPJ, telefone, pedido, data e valor).
  - Venda à vista lançada na ficha do cliente não entra (não é crediário).
  - Só é enviado quando muda. Nada é alterado no crediário da loja.

## 1.36.3 — 16/12/2026

- **Correção: atualização que baixava mas continuava na versão anterior.** A troca do arquivo agora espera até **3 minutos** o sistema fechar (antes eram 60 segundos) e, se algo travar o fechamento, o sistema é encerrado à força para liberar o arquivo.
- **Antes de baixar**, o sistema confere se tem permissão para gravar na pasta (sem permissão, avisa para rodar o `Liberar-e-Atualizar-NewSystem.bat` como administrador) e pede para fechar o NewSystem nos outros lugares do computador.
- **Se a troca não der certo**, ao abrir o sistema aparece o **motivo** (arquivo em uso por outro NewSystem aberto, sem permissão na pasta, antivírus) e o botão **Tentar de novo**, que usa o arquivo já baixado. Tudo continua registrado no `atualizacao.log`.
## 1.36.2 — 16/12/2026

- **Crediário sem a tela vermelha**: ao escolher **F7 Crediário** na tela de recebimento (F12), a tela continua com as cores normais. A senha do operador logado continua sendo pedida.

## 1.36.1 — 16/12/2026

- **Correção: "Conexão segura com a SEFAZ recusada" ao buscar a nota pela chave** (e na manifestação do destinatário). Esses serviços ficam no **Ambiente Nacional** (www.nfe.fazenda.gov.br e www1.nfe.fazenda.gov.br), que usa certificados de outras Autoridades Certificadoras (Let's Encrypt e GlobalSign/SERPRO), diferentes dos da SEFAZ-SP. Agora esses certificados vêm dentro do programa: não é preciso instalar nada.
- **Ferramentas SEFAZ > "Instalar certificados da SEFAZ"** passa a conferir também os servidores do Ambiente Nacional (se um dia trocarem de certificado, o botão resolve).

## 1.36.0 — 16/12/2026

- **Converter em Orçamento** (tela de vendas, acima do "Finalizar Venda"): quando o cliente desiste da venda que está sendo digitada, os itens vão para um orçamento ABERTO (quantidade e preço da tela) e **voltam para o estoque** pelo mesmo caminho do F1 (ficha Kardex "Retorno PDV", documento "ORÇAMENTO Nº"). Pede confirmação e deixa a tela livre para outra venda.
  - Se a venda tinha vindo de um orçamento, **o mesmo orçamento volta a ficar ABERTO**, com as alterações feitas no caixa (itens incluídos no caixa entram nele). Numa conversão parcial, o orçamento de origem também volta a ABERTO.
  - Só para a venda em digitação: venda já finalizada continua pelo cancelamento de vendas.
- **Pedidos Finalizados — busca pelo número**: campo "Pedido Nº" + **Buscar** (ou Enter), ao lado do "Faturar Bonif.". Mostra só aquele pedido na lista, de qualquer data, já selecionado (duplo clique / Enter / Faturar Bonif. funcionam como antes). Se não existir, avisa. **Atualizar** volta à lista do período.
- **Crediário com senha do operador** (tela de recebimento, F12): ao clicar em **F7 Crediário** o sistema pede a senha do **operador logado** (só a dele; a de outro usuário ou de administrador não vale). Sem a senha certa, a venda não vai para o crediário. A senha é pedida uma vez por venda.
  - Com o crediário escolhido, **a tela fica vermelha** (o TOTAL fica branco); escolhendo outra forma de pagamento, as cores voltam ao normal.
- Pedido de chopp e cascos da Kremer (TelaPedidoKremer) e script de backup no pen drive.

## 1.35.0 — 10/12/2026

- **Devolução de compra — pedido de devolução** (Faturamento > Outras opções > Devolução de compra):
  - **Chave de origem**: digite ou cole a chave (44 números) da NF-e de compra e a nota já abre com os itens. Se a nota ainda não estiver na Entrada de NF-e, o sistema avisa para dar entrada nela primeiro.
  - **Lançar pedido (tira do estoque)**: marque os itens e as quantidades, informe o motivo e lance o pedido. As quantidades **saem do estoque na hora** (ficha Kardex: devolução ao fornecedor), antes da nota.
  - **Pedidos de devolução**: lista os pedidos ainda sem nota. **Emitir NF-e deste pedido** abre a nota de compra com os itens e as quantidades do pedido (travados) e emite a NF-e de devolução (finalidade 4, chave de origem referenciada, CFOP 5202/6202 ou 5411/6411 com ST, impostos da nota de compra). O estoque **não baixa de novo** e o pedido fica FATURADO.
  - **Cancelar pedido**: a mercadoria **volta para o estoque** (Kardex), com o motivo.
  - Os itens de um pedido contam como "já devolvidos": não dá para devolver mais do que foi comprado.
  - A emissão direta (sem pedido) continua igual: o estoque baixa quando a nota é autorizada.

## 1.34.0 — 09/12/2026

- Novo módulo **Manufatura** (fábrica de cerveja), em tela inteira, só para administradores: menu **Manufatura (PP)** e cartão **MAN** no Início.
  - **Insumos e estoque** próprios (malte, lúpulo, fermento, água, embalagens...): entrada com custo médio, ajuste, inventário e histórico.
  - **Importar das notas de entrada**: cada insumo é ligado ao produto do sistema (com fator, ex.: saco 25 KG); os itens das notas lançadas na Entrada de NF-e entram no estoque de insumos com o custo da nota e saem do estoque de venda (Kardex "Transferido para a Manufatura"). Cada item é importado uma vez só.
  - **Produtos e fórmulas**: composição por lote e por etapa, rendimento, hora homem, kWh, dias de fermentação, maturação e quarentena e o produto de venda que recebe o estoque.
  - **Ficha de custo** (planilha detalhada, exporta para o Excel): insumos pelo **custo médio** ou pelo **último preço de compra** (escolha na tela; o padrão dos lotes fica em Custos Indiretos), insumos, mão de obra, energia elétrica, aluguel e despesas fixas rateados por litro, custo por litro e por unidade e preço sugerido.
  - **Validade**: dias de validade no produto (padrão 180); o lote ganha a data de validade ao ir para a quarentena; o insumo tem data de validade (vencido aparece em vermelho).
  - **Descarte**: de cerveja (lote em produção ou quarentena; total = REPROVADO; o custo fica nos litros que sobram) e de insumo (baixa pelo custo médio). Tabela fab_descarte.
  - **Várias fórmulas**: botão "Nova fórmula a partir desta" copia o produto e a fórmula. Já cadastradas: CERVEJA PILSEN - LUPULO OCEANIA (GALAXY) e CERVEJA PILSEN - LUPULO CITRA E MAGNUM.
  - **Lúpulos por grupo e origem**: 22 lúpulos (Oceania, EUA, Alemanha, Reino Unido, Brasil) com país e perfil; o Saaz recebe República Tcheca. Pesquisa por grupo ou país.
  - **Relatório de Produção**: gráfico mensal (envasado x descartado, 12 meses), por produto/fórmula (rendimento, custo/L), lotes e descartes do período; exporta CSV.
  - **Fábrica (caldeira e tanques)**: cadastro dos equipamentos (caldeira, brassagem, resfriamento, fermentação, maturação, envase) e desenho da fábrica em tela: caldeira em batelada em **vermelho** (chama piscando), brassagem e resfriamento em **amarelo**, fermentação laranja, maturação azul; livre, limpeza e manutenção. Clique no equipamento: colocar lote, transferir para o próximo tanque, esvaziar, limpeza concluída, manutenção, temperatura e histórico. Ao ir para a quarentena os tanques do lote vão para limpeza. Exemplo em `docs/manufatura-fabrica-exemplo.png`.
  - **Trilha de produção** (topo da aba Fábrica): quadros clicáveis 1 Novo lote → 2 Brassagem → 3 Resfriamento → 4 Fermentação → 5 Maturação → 6 Envase / Quarentena. O quadro 1 abre o lote, escolhe o produto e já coloca no primeiro tanque de brassagem livre (fica **vermelho**). Cada fórmula tem o **tempo médio de brassagem** e de **resfriamento** (horas) além dos dias de fermentação e maturação; o tanque mostra "faltam X h". Quando o tempo acaba o tanque fica **amarelo** ("TEMPO CONCLUÍDO") e, com o parâmetro `avanco_automatico_tanques` = 1, o lote passa sozinho para o próximo tanque livre e o sistema avisa (o avanço roda enquanto o módulo Manufatura está aberto). Nos quadros: avançar agora, transferir, ver o lote e fim da produção → quarentena. Exemplo em `docs/manufatura-trilha-exemplo.png`.
  - **Lotes de fabricação** (baixa dos insumos) → **Quarentena** (custo real) → **Liberar** (entra no estoque do produto de venda, ficha Kardex "Entrada de produção") ou **Reprovar**.
  - **Consulta no Painel de Gestão (nuvem)**: o Agente de Integração manda insumos, fichas de custo e lotes para o menu **Manufatura** do Painel 1.17.0 (só administrador, só consulta), apenas quando algo muda e só nas lojas que usam a Manufatura.
  - Já vem com a fórmula básica CERVEJA PILSEN (lote de 500 L: malte, lúpulo, fermento e água) e os custos indiretos de exemplo.
- **Número do lote na nota e no pedido**: quando o produto vendido recebeu estoque de um lote liberado da Manufatura, a NF-e / NFC-e (informações complementares) e o pedido (A4 e térmico) trazem "LOTE FABRICACAO: <produto>: <lote> VAL <validade>". O lote é estimado pelo PEPS (o mais antigo ainda em estoque sai primeiro). Sem Manufatura, nada muda.
- **Menu Financeiro (módulos do VendasNFe)**: contas a pagar (FI01) e a receber (FI02) com parcelamento, baixa parcial, juros, multa, desconto, estorno e cancelamento; bancos e caixa (FI05) com saldo, lançamentos, transferências e extrato; aviso de contas vencendo (FI06); em "Relatórios financeiros": fluxo de caixa (FI03, previsto x realizado) e DRE gerencial (RL06, só administrador) com as vendas do NewSystem como receita e o CMV pelo custo dos produtos; plano de contas e centros de custo (CT01). Tudo grava no banco do NewSystem (tabelas fin_titulo, fin_baixa, fin_categoria, fin_conta, fin_conta_mov, plano_conta e centro_custo, criadas na primeira abertura). Clientes vêm do cadastro do NewSystem e fornecedores do cadastro da Entrada de NF-e. O crediário e o PIX continuam nas telas próprias do NewSystem.
- **FI04 Despesas e BC01 Bens de consumo**: lê cupom NFC-e, DANFE em PDF ou XML (inclusive notas emitidas no CPF ou em outro CNPJ), consulta o fornecedor na Receita e cadastra no cadastro de Fornecedores do NewSystem, cadastra os itens como bens de consumo (fora dos produtos de venda, com saldo e histórico) e lança a conta no Contas a pagar, já paga (baixa no banco/caixa) ou em parcelas. Cancelar devolve o saldo dos bens e estorna o pagamento. Tabelas novas: despesa, despesa_item, bem_consumo, bem_consumo_mov e bem_fornecedor.

## 1.33.0 — 09/12/2026

- Inventário feito no Painel de Gestão (menu Inventário, só administrador) e aplicado pelo Agente de Integração: estoque = contagem, ficha Kardex INVENTÁRIO (autorizado por PAINEL: usuário), saldo de volta no Painel. Produto inexistente na loja ou controlado por unidade não é ajustado. Não aplica duas vezes; pendências terminam no ciclo seguinte. Requer Painel 1.16.0.

## 1.32.0 — 07/12/2026

- **Tela de Vendas – nova coluna "Desconto (R$ ou %)"** nos itens do pedido (fica antes do Subtotal): digite o valor (ex.: **5,00**) ou a porcentagem (ex.: **10%**). O subtotal do item e o total do pedido já saem com o desconto.
  - Se, com o desconto, o item ficar abaixo do preço de venda ou do custo, aparece o mesmo aviso de sempre e o **F12 pede a senha do administrador**.
  - Ao reabrir uma pré-venda, o desconto volta na coluna (em R$).
- **NF-e e cupom (NFC-e):** o produto sai com o valor cheio e o **desconto do item** (vDesc); o total da nota sai com o desconto e bate com o valor pago. Vale para o caixa, o App de Vendas e o Faturamento. Venda sem desconto sai igual a antes.
- **Cupom impresso (PDF e impressora térmica):** mostra **Valor total**, **Desconto** e **Valor a pagar**.

Inclui tudo da 1.31.9 (correção da rejeição 853 no crediário).

---

## 1.31.9 — 07/12/2026

- **Correção – NF-e no crediário (App de Vendas e Faturamento):** a venda no **crediário com vencimento no dia da nota** era rejeitada pela SEFAZ com **"853 - Dados de cobrança não devem ser informados para pagamento à vista"**. A SEFAZ entende uma única parcela vencendo no dia da emissão como pagamento à vista.
  - Agora, nesse caso, a nota sai **a prazo (crediário da loja)** sem o quadro de fatura/duplicata; o **vencimento continua impresso** nas informações complementares do DANFE ("CONDIÇÃO DE PAGAMENTO: CREDIÁRIO DA LOJA - VENCIMENTO: ...").
  - Com vencimento em outro dia, ou em várias parcelas, a fatura e as duplicatas continuam saindo como antes.
- Nota que ficou rejeitada: depois de atualizar, **peça a nota de novo no app** — será usado o mesmo número.

Inclui tudo da 1.31.8 (Fechamento de caixa na tela do App).

---

## 1.31.8 — 04/12/2026

- **App de Vendas – Fechamento de caixa na tela do celular** (aba **Fiscal › Fechamento de caixa**, só administrador): escolha o dia e toque em **Ver caixa**. O fechamento aparece direto na tela, arrumado para o celular:
  - cartões com o **total do dia**, o **(–) crediário**, o **subtotal à vista** e o **ticket médio** (com a maior venda);
  - **recebido à vista por forma** (débito, crédito, PIX, dinheiro) com % e barra;
  - **movimento por caixa** (e App de vendas), com à vista, crediário e o valor de cada forma;
  - **dinheiro na gaveta** por caixa, **vendas no crediário** (cliente, pedido, hora, origem, vendedor), **ocorrências do dia** (cancelamentos), **vendas por hora** e **indicadores**.
  - Trocar o dia atualiza a tela. O botão **PDF** continua para imprimir ou enviar o relatório completo.
- Mesmas contas do PDF: pedidos cancelados não entram nos valores.

Inclui tudo da 1.31.7 (total do pedido sem corte na tela de Vendas) e da 1.31.5 / 1.31.6 (Faturar Consignado, Ordem de Entrega ao finalizar a venda).

---

## 1.31.7 — 04/12/2026

- **Correção – Tela de Vendas:** o **TOTAL DO PEDIDO** ficava cortado pelos botões do rodapé. Agora, quando não cabe tudo na mesma linha, o total sobe para a linha de cima (à esquerda) e os botões continuam juntos na mesma linha; com a janela larga, o total fica ao lado dos botões.

Inclui tudo da 1.31.6 e da 1.31.5 (Faturar Consignado, Ordem de Entrega ao finalizar a venda, botões 15% maiores).

---

## 1.31.6 — 04/12/2026

- **Tela de Vendas:** o botão **Faturar Consignado** agora fica **na mesma linha** dos botões Nova Venda / Remover Item / F9 / Finalizar (antes ficava numa linha embaixo).

Inclui tudo da 1.31.5 (Faturar Consignado com Faturar / Retornar ao estoque, Ordem de Entrega ao finalizar a venda, botões 15% maiores).

---

## 1.31.5 — 04/12/2026

- **Botão novo "Faturar Consignado"** na tela de Vendas, embaixo dos botões Nova Venda / Remover Item / F9 / Finalizar. Mostra **todos os pedidos com consignado em aberto** (ainda não faturado nem devolvido): pedido, data, cliente, itens, quantidade e valor estimado, com o total. Selecione o pedido e clique em **Abrir pedido** (ou dê dois cliques).
- **Na tela do pedido:** informe a **Quantidade** de cada item e escolha um dos dois botões:
  - **Faturar (gerar pedido)**: o que o cliente pagou vira um **pedido novo, venda de hoje**, entra no **faturamento do dia** e segue o processo normal (escolher o documento e a Ordem de Entrega). Pode faturar uma parte e **o resto depois**, quantas vezes precisar.
  - **Retornar ao estoque**: o que voltou sem usar. Avisa antes que **vai retornar para o estoque** e então a quantidade **entra de novo no estoque** (com registro na ficha Kardex como devolução de cliente). Na Ordem de Entrega do pedido de origem o item passa a mostrar `DEVOLVIDO N`.
- O que não foi faturado nem devolvido **continua em aberto** na lista.
- **Ordem de Entrega ao finalizar a venda:** depois de finalizar o pedido (e emitir o documento), o sistema pergunta **"Emitir a ORDEM DE ENTREGA?"**. **Sim** abre a mesma tela do **Entregar (F12)**: endereço, data de entrega e de retirada, observações, e imprime na **Térmica (80mm)** ou em **A4 (PDF)**. Venda com equipamento em comodato continua com a pergunta do Pedido A4 com o termo de devolução.
- **Tela de Vendas:** os botões **Nova Venda, Remover Item, F9 Brinde e Finalizar** ficaram **15% maiores**.
- Banco: coluna nova `itens_venda.devolvido_qtd` (criada sozinha).
---

## 1.31.4 — 04/12/2026

- **Tela de Vendas:** nova tecla **F9** e botão roxo **"F9 Brinde / Troca / Bonificado"** ao lado do Remover Item. Com o item do pedido selecionado, escolha **BRINDE, BONIFICADO, TROCA ou CONSIGNADO**: o item fica com **valor zero** (o estoque continua baixado) e a coluna Observação mostra o tipo em roxo. F9 de novo dá a opção "Voltar ao preço normal". Item sem valor não pede senha de preço no F12.
- **Nota fiscal (NF-e e NFC-e):** o item sem valor **não vai como item** (a nota não aceita item zerado); vai escrito nas **observações** (informações complementares), ex.: `BONIFICADO (SEM VALOR): 1 UN - PRODUTO (COD 123)`. Pedido só com itens sem valor avisa que não dá nota.
- **Ordem de Entrega (A4 e térmica):** o item sai na **linha do produto** com `*** BONIFICADO (SEM VALOR) ***`.
- **Faturar bonificado / consignado consumido:** botão roxo **"Faturar Bonif."** no painel **Pedidos Finalizados** (vale para qualquer número de pedido). Mostra os itens sem valor do pedido; informe a quantidade consumida (pode ser parte, ex.: 4 de 10 consignados) e o preço, e a forma de pagamento. Gera um **pedido novo (venda efetiva)**, **sem mexer no estoque** (já foi baixado), lança na ficha do cliente como uma venda normal e oferece emitir a nota. Na Ordem do pedido de origem o item passa a mostrar `FATURADO NO PEDIDO N`.
- **Correção – sistema travando no "Emitir Documento":** ao fechar a tela de escolha do documento no **X** ou no **ESC**, a janela antiga ficava aberta escondida fora da tela e travava o sistema inteiro. Agora fecha sempre.
- Banco: colunas novas `pre_vendas.TIPO_ITEM` e `itens_venda.tipo_item` (criadas sozinhas).

---

## 1.31.3 — 04/12/2026

- **App de Vendas – Ordem de Entrega com observação**: na tela do pedido com a nota emitida, campo **Observações (na Ordem de Entrega)**, já preenchido com a observação gravada (ou a da nota). O texto sai na Ordem de Entrega (**Imprimir só a Ordem de Entrega** ou junto com a nota) e **fica gravado** no pedido, igual ao **Entregar** do sistema.
- **App de Vendas – datas de entrega e retirada na agenda**: as datas escolhidas no pedido vão para a **Agenda de Entregas** (a mesma do sistema, menu Vendas › Agenda de Entregas).
- **App de Vendas e Portal – aba Agenda**: calendário do mês com as **entregas** (azul) e **retiradas** (laranja) de cada dia. Toque no dia para ver os pedidos (cliente, endereço, observações, valor); pedido do app abre com um toque.

Inclui tudo da 1.31.2 (crediário a prazo na NF-e e troca da forma de pagamento no App).

## 1.31.2 — 04/12/2026

- **Correção – NF-e no crediário rejeitada (853 "Dados de cobrança não devem ser informados para pagamento à vista")**: a nota no crediário com vencimento no próprio dia saía como pagamento à vista junto com a fatura/duplicata. Agora o crediário sai sempre **a prazo**, como no Faturamento.
- **App de Vendas – trocar a forma de pagamento antes da nota**: na tela do pedido (pré-venda ou nota com erro), campo **Forma de pagamento (condição da nota)** para trocar entre dinheiro, PIX, cartão de débito, cartão de crédito e crediário. Depois é só tocar em **Tentar emitir de novo** (usa o mesmo número da nota). Depois da nota autorizada não muda mais.

Inclui tudo da 1.31.1 (Entregar e Agenda de Entregas, Ordem de Entrega com entrega/retirada, chopp da matriz liberado no App).

## 1.31.1 — 04/12/2026

- **Entregar (F12)** na tela **Emitir Documento** (ao fechar a venda e em Pedidos Finalizados): abre a **Ordem de Entrega** do pedido com o **endereço de entrega** (vem do cadastro do cliente e pode ser mudado), a **data de entrega** e a **data de retirada** (com **calendário**) e as **observações**. Tudo **fica gravado** no pedido. Imprime na **Térmica (80mm)** ou em **A4 (PDF)**, ou só grava. Depois é só escolher o documento (cupom, nota, pedido) normalmente.
- **Agenda de Entregas** (menu **Vendas › Agenda de Entregas**): calendário do mês com as **entregas** (azul) e **retiradas** (laranja) de cada dia. Clique no dia para ver a lista (pedido, cliente, endereço, observações, valor); duplo clique abre o pedido para mudar as datas ou imprimir de novo.
- **Ordem de Entrega (A4)**:
  - Quadro grande **ENTREGA / RETIRADA** com as datas em letra grande (em branco = linha para preencher à mão), horário e responsável.
  - **Observações** já vêm com a **observação da nota** (informações complementares da NF-e / NFC-e, sem os textos automáticos como o do Simples Nacional) e a observação digitada no App.
  - No menu Pedido A4 / Ordem de Entrega, a janela pede também a data de entrega e a de retirada.
- **App de Vendas**:
  - Com a NF-e já emitida, botão **Imprimir só a Ordem de Entrega** (sai na impressora da loja, sem o DANFE).
  - Campos **Data de entrega** e **Data de retirada** na tela do pedido; ficam guardados e aparecem na **Agenda de Entregas**.
- **App de Vendas – busca de produtos:** produto com outro código de loja no cadastro (ex.: produtos da matriz com loja 1 e a configuração fiscal com LOJA=000956) **não aparece mais em vermelho "OUTRA LOJA"**: entra na venda normalmente, igual ao PDV. Só o produto **inativo** continua bloqueado. Na emissão da NFC-e / NF-e, o sistema acha o cadastro do produto (NCM, CFOP) mesmo fora do código da loja.

Inclui tudo da 1.31.0 (Fechamento de Caixa do dia e Excluir pedido no App).

## 1.31.0 — 04/12/2026

- **Relatório novo: Fechamento de Caixa do dia** (menu **Relatórios (IS) › Fechamento de Caixa do dia**). Escolha o dia e clique em **Gerar PDF**, **Imprimir A4** ou **Enviar por e-mail**:
  - Cartões com o **total do dia**, o **(−) crediário**, o **subtotal à vista** e o **ticket médio à vista** (com a maior venda).
  - **1. Resumo do caixa** e **2. Subtotal à vista por forma de pagamento** (débito, crédito, PIX, dinheiro), com % e barra.
  - **3. Movimento por caixa**: cada caixa e o **App de vendas (sem caixa)**, com dinheiro, PIX, débito, crédito, à vista, crediário e total.
  - **4. Conferência de dinheiro em gaveta**, com colunas em branco para o **valor contado** e a **diferença**, e a situação dos caixas (abertos desde quando, suprimento não somado).
  - **5. Vendas no crediário** (pedido, hora, cliente, origem App / Caixa N, vendedor e valor).
  - **6. Ocorrências do dia**: pedidos cancelados, com a hora, a origem, a forma, as notas ligadas, quem autorizou o cancelamento e o motivo.
  - **7. Vendas à vista por hora** (com barras) e **8. Indicadores** (primeira e última venda, pico, participação do crediário, cartões, PIX + dinheiro, NF-e do dia, cancelados), com as assinaturas **Responsável pelo caixa** e **Conferido por**.
  - Vendas canceladas não entram nos totais. Crediário = venda marcada como crediário.
- **App de Vendas › aba Fiscal** (só administrador): quadro **"Fechamento de caixa"**: escolha o dia e toque em **Abrir PDF** (o mesmo relatório do sistema).
- **App de Vendas › Excluir pedido** (só administrador): na tela do pedido, botão **Excluir pedido**. Vale só para pedido **sem nota fiscal** (pré-venda, erro na emissão, cancelado ou finalizado no caixa); a pré-venda aberta é cancelada antes e o estoque volta. Pedido com NF-e autorizada ou cancelada na SEFAZ não pode ser excluído.

Inclui tudo da 1.30.0.

## 1.30.0 — 03/12/2026

- **NF-e em CREDIÁRIO agora mostra a condição de pagamento e o vencimento**:
  - O XML sai com o grupo **Fatura / Duplicatas** (número da fatura, parcela, vencimento e valor) e o DANFE mostra o quadro **"FATURA / DUPLICATAS"**.
  - Nas informações complementares sai o texto, por exemplo: "CONDICAO DE PAGAMENTO: CREDIARIO DA LOJA - VENCIMENTO: 001 03/12/2026 R$ 5.555,40".
  - **Padrão: vence no dia da emissão da nota.** Só muda se alguém informar outra data.
  - Vale para o **caixa**, **Pedidos Finalizados** e o **App de Vendas**. No Faturamento, o 1º vencimento sugerido passa a ser o dia da emissão (antes: 30 dias); dá para alterar as parcelas na tela, como antes.
- **App de Vendas**: com a forma CREDIARIO aparece o campo **"Vencimento do crediario"** no pedido novo e na tela de emitir a nota (padrão: hoje). O pedido mostra o vencimento ao lado da forma de pagamento.
- Notas em dinheiro, PIX e cartão não mudam.

Inclui tudo da 1.29.1.

## 1.29.1 — 03/12/2026

- **App de Vendas › lista de pedidos**: cada pedido mostra o **CNPJ / CPF do cliente** abaixo do nome.
- **App de Vendas › pedido com NF-e cancelada**: novo botão **"Refazer pedido (mesmos itens)"**. Abre um pedido novo já com o cliente, os itens, as quantidades, os valores e a forma de pagamento da nota cancelada; dá para trocar o cliente (ex.: faturar para outra loja) antes de gravar e faturar de novo. A nota nova sai com outro número.
- Lembrete: a lista de pedidos mostra só as vendas feitas **pelo App**. Notas emitidas pelo sistema da loja (Faturamento / PDV) aparecem na aba **Fiscal**.

Inclui tudo da 1.29.0.

## 1.29.0 — 03/12/2026

- **Relatório Analítico de NF-e / NFC-e (enviado ao contador) corrigido**: o destinatário (nome e CPF/CNPJ), o valor e a hora de cada nota autorizada agora vêm do **XML autorizado** da nota. Antes, quando um número era reaproveitado, a nota podia sair com o cliente de outra tentativa (ex.: NF-e 713 aparecia como ZARELLI, mas é EMPORIO CONTATTO). A mensagem "539 - Duplicidade" deixa de aparecer em nota autorizada.
- **Hora das notas certa** no relatório e na aba Fiscal do App (antes aparecia 3 horas a menos, e o filtro por data pegava notas do dia errado perto da meia-noite).
- **Numeração: nota autorizada não é mais reaproveitada**. Antes de reusar o número de uma nota "REJEITADA" que já tinha chave enviada, o sistema consulta a chave na SEFAZ: se estiver autorizada (ou cancelada), corrige a situação no banco e pula o número; se a SEFAZ não responder, o número também não é reusado.
- **App de Vendas › aba Fiscal** (administrador):
  - Cada nota mostra **qual loja emitiu** (CNPJ da chave) e a **origem**: "App de Vendas - APP-n - vendedor" ou "Sistema da loja (PDV / Faturamento)".
  - Aviso quando a **forma de pagamento da nota é diferente da venda** (ex.: nota em dinheiro, venda no crediário).
  - Aviso de **números pulados** na sequência (sem nota e sem inutilização).
  - Tocar na nota abre o **detalhe**: loja, origem, pedido, destinatário, valor, formas, chave, **Consultar na SEFAZ** (situação oficial da chave: autorizada, cancelada, não consta), **Abrir DANFE** e **Copiar chave**.
  - A busca também encontra pela loja e pela origem.

Inclui tudo da 1.28.1.

## 1.28.1 — 03/12/2026

- **Tela "Produto origem" refeita**: o texto de ajuda não fica mais espremido, os botões "Buscar" e o campo da quantidade aparecem inteiros. Agora dá para **escolher o produto vendido (ex.: o barril) na própria tela** ("Buscar produto"), mesmo abrindo sem produto carregado no cadastro.
- **Orçamento e Ordem de Entrega**: o endereço da empresa não sai mais repetido quando a rua também está preenchida no campo "Endereço" do cadastro (ex.: "AV DOS IMIGRANTES, 507, AV DOS IMIGRANTES, 507").
- **Painel de Relatórios › 1. Faturamento**: venda marcada como crediário conta como **CREDIÁRIO** mesmo que a forma de pagamento gravada seja outra — mesma regra do Módulo Faturamento.

Inclui tudo da 1.28.0.

## 1.28.0 — 02/12/2026

- **Documentos com logo, contatos e PIX** (Orçamento e Ordem de Entrega / Pedido A4):
  - **Logo** no começo do documento (o escolhido na nova tela ou, sem ele, o mesmo do DANFE).
  - **Razão social** em destaque no topo (não mais o nome fantasia); nome longo quebra em 2 linhas.
  - **Linhas extras abaixo do nome da empresa**: WhatsApp, outros telefones, Instagram, Facebook, site... (uma por linha, até 6).
  - **Quadro "PAGUE COM PIX"** com QR Code (já com o valor do documento, se marcado), chave PIX em negrito, favorecido e uma frase sua (ex.: "Envie o comprovante pelo WhatsApp"). Não aparece em orçamento cancelado.
  - Onde configurar: **Cadastro da Empresa › "Logo, telefones, redes e PIX dos documentos..."**. Na primeira vez o PIX vem preenchido com a conta PIX padrão do sistema. O botão "Ver um exemplo (PDF)" mostra como fica.
- **App de Vendas mostrava produtos como "outra loja"** quando o código LOJA do emitente.properties (ex.: 000956) não batia com nenhum produto. Agora, se nenhum produto usa o código configurado, o filtro de loja é ignorado (fica registrado no log). Recomendado mesmo assim acertar o LOJA (afeta a NFC-e).

Inclui tudo da 1.27.1.

## 1.27.1 — 02/12/2026

- **Produto origem também no App de Vendas** (aba Estoque, só administrador):
  - **Pela origem:** no produto que tem o estoque (ex.: 100294 CHOPP KREMER PILSEN), o botão **"Produtos que baixam deste estoque"** lista os produtos ligados. A busca (ex.: PILSEN) mostra os barris, growlers etc., e você informa a **capacidade** de cada um: barril de 10 L = 10, growler de 1 L = 1. Também dá para preencher sozinho com a capacidade escrita no nome. Apagar a capacidade remove a regra.
  - **Pelo produto vendido:** em "Alterar cadastro", a parte "Produto origem" permite definir, trocar ou remover a regra e **transferir agora**. Se o saldo estiver negativo, o app já sugere a quantidade que zera.
  - Mesmas regras e mesma tabela do Cadastro de Produtos do sistema; tudo pede confirmação e fica no log do agente.

Inclui tudo da 1.27.0.

## 1.27.0 — 02/12/2026

- **Produto origem (fracionamento de estoque).** Novo botão **"Produto origem (baixa de outro estoque)..."** no Cadastro de Produtos. Nele se informa de qual produto sai o estoque e quanto vai em 1 unidade vendida. Ex.: CHOPP KREMER BARRIL 50L tira 50 L do 100294 CHOPP KREMER PILSEN.
  - Na venda (PDV, App de Vendas e orçamento convertido), antes de baixar o produto vendido, o sistema transfere da origem o que falta para ele não ficar negativo. Ex.: origem 1645 L; venda de 2 barris de 10 L; a origem fica com 1625 L e o barril com 0.
  - O Kardex registra "Fracionamento – saída da origem" e "Fracionamento – entrada", com o mesmo documento da venda. O filtro de Movimentações do EST tem os dois tipos novos.
  - Barril devolvido ou venda cancelada volta para o estoque do barril, e a próxima venda usa esse saldo primeiro.
  - O botão **"Transferir agora..."** transfere na mão, por exemplo para zerar um barril que já está negativo. A tela mostra a lista de todas as regras.
  - Não aceita produto controlado por unidade (equipamento) nem regra em cadeia (a origem tirando estoque de outro produto).
- **App de Vendas – busca da Nova venda:** acha as palavras em qualquer ordem ("CHOPP IPA" acha "CHOPP KREMER IPA"). Produto **inativo** ou de **outra loja** aparece em vermelho e riscado, com o motivo, e não entra na venda.
- **App de Vendas – aba Estoque:** produto inativo (baixado) aparece em vermelho, riscado e com a etiqueta INATIVO.
- **App de Vendas – natureza da operação:** a natureza padrão da loja (ex.: 5405/6404) vem em primeiro na lista.

Inclui tudo da 1.26.0.

## 1.26.0 — 02/12/2026

- **App de Vendas: cadastro de produto pela aba Estoque (só administrador).**
  - **Novo produto:** descrição, unidade, preço, EAN e NCM (opcionais) e um **produto modelo**. O produto novo copia a tributação do modelo (NCM, CFOP, grupo, alíquotas e o complemento fiscal), para a nota não ser rejeitada. Recebe o próximo código livre, entra com estoque 0 e já abre a Contagem para lançar a quantidade.
  - **Alterar cadastro:** descrição, preço de venda e EAN. O sistema confere se o EAN já está em outro produto.
  - **Inativar / reativar:** a mesma marca do Cadastro de Produtos. Produto inativo some do PDV, do orçamento e do celular; o estoque e o histórico continuam.
  - Tudo fica no log do agente, com o usuário. A tela de vendas do desktop recarrega os produtos.
- **Comprovante do ajuste de estoque na térmica da loja:** botão "Imprimir na térmica da loja" na lista "Lançados agora", ou a opção "Imprimir cada ajuste ao gravar". O comprovante sai com os dados do Kardex: antes → depois, diferença, usuário, autorizado por e "Conferido por".
- **Confirmações na própria tela do app** (sair, cancelar pré-venda, diferença grande na contagem, inativar). Alguns navegadores embutidos cancelavam a caixa de confirmação do navegador.

Inclui tudo da 1.25.0.

## 1.25.0 — 02/12/2026

- **App de Vendas: aba Estoque (só administrador).** Busca o produto (descrição, código ou EAN), mostra o estoque atual e lança: **Contagem** (o estoque passa a ser o número digitado — estoque inicial / inventário) ou **Entrada** (soma ao estoque). Prévia antes de gravar (ex.: 1249 → 1200) e lista "Lançados agora". Funciona no Wi-Fi, pela internet e pelo Painel.
- Grava pelo mesmo caminho da tela EST - Estoque de Materiais: atualiza o estoque do produto e o **Kardex** (INVENTÁRIO / ENTRADA, origem "App de Vendas", com o usuário). Mesmas regras: contagem que **baixa** o estoque pede usuário e senha de **outro administrador**; se o saldo mudou com a tela aberta nada é gravado; chopeira / equipamento controlado por unidade não é ajustado pelo app.

Inclui tudo da 1.24.x.

## 1.24.3 — 02/12/2026

- **App de Vendas: a tela nova aparece mesmo com a pasta "agente-app" antiga.** Uma cópia antiga do app na pasta agente-app (ao lado do sistema) tinha prioridade sobre a atualização e o celular continuava com a tela velha (sem a Nova venda dividida). Agora o agente ignora arquivos dessa pasta mais antigos que o sistema instalado e usa o app da atualização (fica anotado no log do agente).

Inclui tudo da 1.24.2 (NF-e cancelada no app, cache do celular) e da 1.24.1 (Nova venda dividida, Fiscal no Painel).

## 1.24.2 — 02/12/2026

- **App de Vendas: NF-e cancelada aparece como cancelada.** A venda do app conferia a nota só na emissão; se a NF-e fosse cancelada depois pelo sistema, o app continuava mostrando "NF-e autorizada". Agora a lista e a venda conferem com as notas do sistema e mostram **NF-e cancelada** (em vermelho, com o motivo e o protocolo), sem imprimir nem enviar por e-mail; o DANFE (cancelada) continua abrindo. Vale também para as vendas antigas.
- **App de Vendas: tela nova aparece logo depois de atualizar.** O celular guardava o app antigo por até 1 hora (a tela Nova venda dividida não aparecia). Agora o app é pedido com o número da versão e sempre conferido com a loja.

Inclui tudo da 1.24.1 (tela Nova venda dividida, Fiscal no Painel).

## 1.24.1 — 02/12/2026

- **App de Vendas: tela Nova venda dividida.** Produtos na esquerda e os itens da venda na direita, com valor, quantidade e o total sempre à vista. O produto que já está na venda fica marcado em verde na lista ("na venda: 2"). No celular as duas colunas ficam lado a lado; no tablet/computador a tela usa a largura toda.
- **Painel de Gestão › Fiscal (precisa do Painel 1.15.0):** a loja passa a responder ao Painel a lista de todas as notas (NF-e, NFC-e e NFS-e, inclusive rejeitadas e canceladas) e o PDF de cada uma (DANFE, cupom, DANFSe). Só leitura.

Inclui tudo da 1.24.0 (aba Fiscal no app).

## 1.24.0 — 02/12/2026

- **App de Vendas: aba Fiscal (só administrador).** Novo botão **Fiscal** na barra do app, na loja (Wi-Fi) e pela internet / Painel de Gestão. Lista todas as notas emitidas pela loja no período: NF-e, NFC-e e NFS-e, com número, data, pedido, cliente, valor e situação (autorizada, cancelada, rejeitada com o motivo da SEFAZ).
- Filtros por período (padrão: últimos 30 dias), tipo de nota e busca por número, pedido, nome, CPF/CNPJ ou chave. Resumo no topo com a quantidade e o valor das autorizadas, as canceladas e as rejeitadas.
- **Tocar na nota abre o PDF:** DANFE (NF-e), cupom (NFC-e) ou DANFSe (NFS-e). Nota rejeitada ou pendente não tem PDF e o app avisa.
- Só consulta: nada é emitido, cancelado ou alterado pela aba Fiscal.

Inclui tudo da 1.23.x.

## 1.23.1 — 02/12/2026

- **App de Vendas: versão do sistema na tela.** O topo do app mostra a versão do sistema da loja (ex.: v1.23.1) e a tela
  de entrar mostra "Conectado ao sistema: LOJA - versão ...". Assim dá para conferir se a loja já foi atualizada.

## 1.23.0 — 02/12/2026

- **App de Vendas: equipamento controlado (chopeira).** Na busca de produto o celular mostra quantas unidades estão
  livres e quantas estão em cliente (com o nome do cliente) e avisa quando uma já está com o cliente da venda.
- **App de Vendas: a venda vai para o sistema depois da NF-e autorizada** (como no PDV, sem caixa): a chopeira vai para o
  cliente no Controle de Equipamentos, sai no Pedido A4 / Ordem de Entrega e a venda entra no Painel. A nota fica ligada
  ao pedido.
- **App de Vendas: código do cliente no produto da nota** (ex.: CH05823_28), igual à Observação do Faturamento. O
  celular lembra o último código usado por cliente e produto.
- **App de Vendas: crediário.** Só para cliente identificado; mostra o saldo devedor atual e, depois da nota autorizada,
  lança na ficha do crediário (na nota sai como crédito loja). Venda à vista de cliente identificado fica registrada na
  ficha, como no PDV.
- **App de Vendas: imprimir na loja ao emitir.** Na hora de emitir escolhe enviar por e-mail, imprimir na loja e o número
  de vias; com "Ordem de Entrega (carregamento)" cada via sai nota + ordem, o mesmo documento do desktop.

## 1.22.2 — 02/12/2026

- **Cadastro de Empresas: campo Número próprio.** O endereço agora tem os campos **Número** (obrigatório; sem número,
  digite S/N) e **Complemento**. Antes o número ficava junto com o complemento e, quando não era achado, a NF-e e a
  NFC-e saíam com "S/N" no endereço do emitente.
- O número digitado no fim da rua ("RUA ANTIGA 99", "RODOVIA X KM 92") passa a ser reconhecido mesmo antes de salvar a
  ficha de novo. Abra a empresa, confira o Número e clique em Salvar.

## 1.22.1 — 01/12/2026

- **Fechamento Fiscal por Tipo de Produto (litros): a NF de ÁGUA volta a aparecer.** O item marcado como "Ignorar" na
  entrada da nota (não entra no estoque) era pulado e a nota inteira sumia do relatório; agora entra, porque o fechamento
  é fiscal. A água também passa a ser reconhecida sem "20L" na descrição (ÁGUA MINERAL, GALÃO, 500ML = 0,5 L...).
  Água raz, sanitária, lixa d'água etc. continuam fora.
- **O saldo final de um mês passa a ser o saldo inicial do mês seguinte.** Antes, sem saldo informado, cada mês começava
  em zero. Se um mês tiver saldo informado à mão diferente do final do mês anterior, o relatório avisa e mostra a
  diferença ("Saldo inicial do mês... > Apagar (voltar a calcular)" resolve).

## 1.22.0 — 30/11/2026

- **Painel de Gestão › Notas › E-mail** (precisa do IntegraNuvem 1.14.0): o administrador manda a nota (DANFE/cupom em PDF +
  XML) por e-mail pelo Painel; quem envia é o NewSystem da loja, com o e-mail configurado nele. Destino digitado no Painel ou,
  em branco, o e-mail da ficha do cliente (achado pelo CPF/CNPJ da nota) ou o e-mail que está na própria nota.
- No Painel também há **WhatsApp**: no celular abre o compartilhar com o PDF anexado; no computador baixa o PDF e abre o WhatsApp.

## 1.21.0 — 30/11/2026

- **App de Vendas (celular): produtos sem loja definida voltam a aparecer na busca.** Produtos cadastrados à mão
  (ex.: chopeiras / equipamentos controlados) ficavam com a loja vazia e o celular só mostrava os da loja configurada;
  no computador eles apareciam. Agora a busca e o pedido aceitam a loja da configuração ou loja vazia.
- **Novo pedido pelo Painel de Gestão** (precisa do IntegraNuvem 1.12.0): o administrador do Painel abre o App de Vendas
  da loja dentro do Painel (sem a senha da loja), cadastra o cliente pelo CNPJ, monta o pedido, muda o preço e emite a
  NF-e na loja. O DANFE pode ser impresso na própria loja ou em OUTRA loja da empresa (ex.: na matriz): o Painel busca o
  PDF na loja que emitiu e manda para a impressora padrão do agente da outra loja.

## 1.20.0 — 30/11/2026

- **Painel de Gestão abre o DANFE, o cupom e o XML das notas da loja** (precisa do IntegraNuvem 1.11.0): na aba Notas,
  ao tocar no número da nota (ou em DANFE/Cupom/XML), o painel pede o arquivo ao computador da loja pela ponte do celular;
  o NewSystem gera o PDF do DANFE (NF-e) ou do cupom (NFC-e), ou devolve o XML autorizado, e o painel abre no navegador.
- Precisa do agente de vendas com a ponte do celular ligada na loja (NewSystem aberto).

## 1.19.0 — 30/11/2026

- **Integração › equipamentos controlados no Painel de Gestão** (precisa do IntegraNuvem 1.10.0): o agente passa a enviar a
  lista do Controle de Comodato (chopeiras, barris, cilindros...), com a situação (disponível, com cliente, na fábrica),
  o cliente, desde quando, a retirada prevista e o endereço do cliente. Vai só quando algo muda. No Painel, a aba
  **Equipamentos** mostra os totais, a lista e um **mapa com um pino por cliente**, com atalho para a rota no Google Maps.
  O endereço é procurado pelo código do cliente da unidade e, se não achar, pelo nome. Nada muda no Controle de Comodato.

## 1.18.0 — 30/11/2026

- **Integração › caixa do dia na nuvem** (precisa do IntegraNuvem 1.8.0): o agente passa a enviar, por dia, a abertura do caixa (troco) com os operadores e horários, o fechamento informado, os pedidos cancelados e as notas canceladas. No aplicativo Painel de Gestão, a tela **Caixa** mostra: Abertura + Dinheiro + PIX + Cartão de débito + Cartão de crédito + Recebimento de crediário = Subtotal; Crediário em linha separada; Total; e, abaixo, os cancelamentos (que não somam).

- **Integração › dados e logo da empresa:** o agente envia os dados da empresa (razão social, CNPJ, IE, endereço, telefone, e-mail) e o logo (o mesmo do DANFE), reduzido. Só envia quando algo muda. Aparecem no alto do aplicativo e no painel.

- **Correção: venda no cartão de crédito contada como crediário.** "CARTAO CREDITO" era confundido com crediário no faturamento enviado para a nuvem e no filtro "somente crediário" do Faturamento. Agora só conta como crediário a forma CREDIÁRIO (ou a venda marcada como crediário).

## 1.17.0 — 30/11/2026

- **Integração › clientes entre as lojas** (precisa do IntegraNuvem 1.7.0): a cada sincronização cada loja envia os clientes incluídos ou alterados (de qualquer tela: cadastro, PDV, celular, orçamento) e recebe os das outras lojas. O mesmo cliente é reconhecido pelo CPF/CNPJ (sem CPF/CNPJ fica só na loja). Se o mesmo cliente for alterado nas duas lojas, vale a alteração mais recente. O crediário (limite e saldo) continua separado em cada loja. Na primeira vez, a filial recebe antes de enviar, para o cadastro da matriz prevalecer.

- **Integração › usuários a cada sincronização:** o agente automático (a cada 30 min) agora também leva os usuários: a matriz envia e as filiais recebem. Senha, perfil ou situação alterados na matriz passam a valer na filial no próximo ciclo, sem precisar clicar em ENVIAR TUDO. Usuários que só existem na filial continuam como estão.

## 1.16.3 — 30/11/2026

- **Integração › chave da filial:** botão do olho para ver a chave (Opções avançadas) e as senhas. A chave pode ser digitada sem hífens e em minúsculas; sem a barra, vale o número da filial. Em Opções avançadas a chave é gravada no formato certo e avisa se for de outra filial.

## 1.16.2 — 28/11/2026

- **Empresas:** se a ficha da empresa emitente sumiu do banco (ou ficou com campos em branco), ao abrir a aba Empresas ela é refeita sozinha com os dados do emitente.properties deste computador. Só preenche o que está vazio. Não precisa cadastrar de novo. (Feita em outro PC; fonte refeito em 30/11 a partir do jar publicado.)

## 1.16.1 — 27/11/2026

- **Agente do App de Vendas:** o QR Code ficou menor e se ajusta ao espaço da tela (antes cortava em telas com pouca altura).

## 1.16.0 — 27/11/2026

- **Controle de Equipamentos em Comodato: coluna "Nº"** fixa à esquerda da grade, numerando 1, 2, 3... na ordem em
  que as linhas aparecem (acompanha a ordenação e os filtros).
- **Relatório (lista)** na mesma tela: PDF simples com Nº, código, descrição, identificação, situação e cliente.
  Pergunta o texto da descrição (já vem **CHOPEIRA**; em branco lista tudo o que está na grade) e mostra no topo
  o total, disponíveis e com cliente. Salva em Documentos\PedidosA4.
- **Chave da nuvem gerada no próprio NewSystem, pelo CNPJ** (precisa do servidor IntegraNuvem 1.6.0, já instalado):
  Integração entre Filiais › aba 5 (Sincronização) › **Gerar chave pelo CNPJ**: CNPJ da matriz + número da loja
  (1 = matriz, 2, 3... = filiais) + senha do usuário **admin** do aplicativo de consulta. Não precisa mais de código da
  Aplica Digital nem de gerar a chave em outro lugar.
  - CNPJ que ainda não está na nuvem é cadastrado na hora e a senha digitada vira a do admin do aplicativo.
  - A chave é **sempre a mesma** para o mesmo CNPJ e a mesma loja: se perder, é só gerar de novo (botão
    "Ver a chave desta loja"). As chaves antigas continuam valendo.
  - Já conecta a loja (grava CNPJ, número, nome e chave) e, na filial, já traz os usuários da matriz. O app de vendas
    do celular pode usar a ponte pela nuvem em seguida.
  - "Sou a MATRIZ (código)" e "Sou uma FILIAL (chave da matriz)" continuam funcionando.

## 1.15.0 — 27/11/2026

- **App de vendas do celular com perfil OPERADOR e ADMINISTRADOR** (o perfil é o do cadastro de usuários do sistema):
  - **Operador:** faz pedido sempre com o **valor de tabela** (não edita preço), cadastra clientes e vê **só os clientes
    dele** (os que cadastrou, os que já existiam e ele digitou o CNPJ, e os que têm pedido dele). Vê só os pedidos dele.
    Não altera a ficha do cliente, não fatura, não imprime, não envia e-mail nem cancela. Depois de faturado, abre o DANFE.
  - **Administrador:** vê os **pedidos de todos os vendedores** (com o nome do vendedor), cadastra e altera clientes,
    pode mudar o valor do produto, **fatura (emite a NF-e)**, imprime na loja, envia por e-mail e cancela.
  - As regras valem no agente da loja (não só na tela do celular). Tabela nova `app_cliente_vendedor` (criada sozinha).

## 1.14.0 — 26/11/2026

- **Entrada de notas sem pedir o certificado:** baixar a NF-e pela chave (Entrada de NF-e) e consultar as Notas da SEFAZ
  usam o certificado A1 e a senha já gravados no cadastro (emitente.properties / Cadastros > Empresas). O arquivo e a
  senha só são pedidos se não houver certificado cadastrado ou se ele não abrir (senha errada, vencido).
- **Matriz e filiais na entrada:** cada filial cadastrada em Cadastros > Empresas, com o seu CNPJ, certificado (.pfx) e
  senha, pode receber notas de compra.
  - Na janela "Baixar NF-e da SEFAZ", escolha **Nota da loja (destinatário)**: matriz ou filial. O sistema usa o
    certificado dela (ou o da matriz, se a filial tiver a mesma raiz de CNPJ e não tiver certificado próprio) e consulta
    e dá a Ciência da Operação em nome dessa loja. "Outro certificado..." continua disponível.
  - Notas da SEFAZ: botão **Lojas ▾** ao lado do CNPJ da loja; ao trocar a loja, o certificado dela é carregado sozinho.
  - Uma NF-e cujo destinatário é uma filial cadastrada é aceita sem aviso e entra no **mesmo estoque** desta loja
    (a Entrada mostra "Nota da Filial ..."). Destinatário fora do cadastro continua com o aviso.
- **Notas da SEFAZ:** barra de processamento embaixo da lista enquanto a SEFAZ trabalha (consultar, buscar pela chave,
  Ciência, baixar XML) e na leitura dos arquivos XML importados (arquivo n de total, com a porcentagem e o tempo
  decorrido). A importação de XML não trava mais a tela.
- Notas da SEFAZ: o **duplo clique na nota** faz o mesmo da "Buscar pela chave (F8)": baixa e grava o XML (dá a Ciência
  sozinho, se precisar) e abre os itens na Entrada de NF-e para conferir, vincular os produtos e ajustar custo/preço.
  O estoque só muda depois, ao clicar em INCLUIR NOTA. Nota já integrada ou cancelada abre só os detalhes.
- Entrada de NF-e: o cabeçalho da grade de itens fica com a altura dos títulos de duas linhas e não corta mais. Se a grade couber na tela, os títulos saem por extenso (Código fornecedor, Estoque atual, Valor produto, Custo anterior, Aumento %...); senão, abreviados. As colunas de valor ficam só do tamanho do título e do conteúdo, próximas; a sobra vai para a descrição e o produto.
- Etiquetas de identificação: ao abrir, se houver produtos sem localização, abre a janela "Incluir localização dos produtos" (armazém, corredor, prateleira, posição; botão para repetir a linha nas de baixo). Grava no cadastro do produto (produto_complemento, mantendo a observação e o controle de unidades) e já sai na etiqueta. Também pelo botão "Incluir localização..." ou com duplo clique na coluna Localização.
- Janela "Aguarde, processando..." com a barra andando e o tempo (mesmo estilo da janela do backup ao sair) ao clicar na nota em Notas da SEFAZ (baixar o XML / abrir os itens e ver detalhes), ao ler e relacionar a nota na Entrada de NF-e e ao consultar / abrir os itens em Notas lançadas. Só aparece se demorar mais de 1/4 de segundo.
- Produtos a Comprar: a aba consulta de novo toda vez que volta a aparecer. Antes, com a aba já aberta, o produto marcado com F10 nas Vendas não aparecia na lista nem no relatório até clicar em Buscar.
- Notas lançadas: botões maiores e coloridos (Consultar azul, Etiquetas da nota verde, Etiquetas dos selecionados azul claro), os de etiquetas à esquerda.
- Notas da SEFAZ: "Ver detalhes" abre a nota com a lista de **itens** (código, descrição, EAN, NCM,
  CFOP, unidade, quantidade e valores) lida do XML completo, com os botões Salvar XML e Integrar na Entrada. Nota só com
  o resumo explica que falta a Ciência e oferece "Baixar XML completo".
- Notas da SEFAZ: CNPJ lembrado que não é desta empresa volta para o emitente deste computador; o botão
  "Certificado A1..." usa primeiro o certificado e a senha do cadastro.
- **NF-e pelo celular — Imprimir na loja:** na nota autorizada, o app tem o botão **Imprimir na loja** com o número de
  **vias** (1 a 5). O computador da loja (onde o agente está ligado) imprime o DANFE na **impressora padrão do Windows**,
  sozinho, sem janela. O app mostra a situação: na fila, impresso, ou o erro (sem impressora padrão, impressora
  desligada/fora de linha/pausada, sem papel, tampa aberta...). Algumas impressoras USB aceitam o trabalho desligadas e
  imprimem quando ligar: nesse caso o app mostra "enviado". Nova biblioteca no jar: Apache PDFBox 2.0.32.
- **NF-e pelo celular — valor do produto editável:** nos itens da venda o valor unitário vem do cadastro e pode ser
  mudado tocando nele (vale só para esta venda; o cadastro não muda). Valor diferente do cadastro fica em vermelho com
  "Valor alterado (cadastro R$ ...)", e o agente registra no log quem mudou, de quanto para quanto. Produto sem preço no
  cadastro pode ser vendido digitando o valor.

## 1.13.2 — 26/11/2026

- **NFS-e:** corrige a rejeição **E0008** (data de emissão da DPS posterior ao processamento): a data/hora da nota segue o relógio da Sefin Nacional.

## 1.13.1 — 25/11/2026

- **Relatório Fiscal** (Relatórios > Relatório Fiscal): agora traz também as **NFS-e** (nota de serviço), com seção própria por série,
  tomador, **chave de acesso**, código de verificação e coluna NFS-e no total geral. Novo filtro *Somente NFS-e (serviço)*.
- **Envio ao contador:** quando houver NFS-e no mês, vai também o ZIP com os XMLs das NFS-e e o relatório analítico das NFS-e.

## 1.13.0 — 24/11/2026

- **NFS-e (nota de serviço - padrão nacional)** para Valinhos, Campinas e Vinhedo (Simples Nacional, Emissor Nacional / Sefin Nacional),
  assinada com o mesmo certificado A1 da NF-e e validada no schema oficial antes de enviar.
- **Cadastro de produto:** linha *Serviço* com **"É serviço (NFS-e)"**, código de tributação nacional (6 números, LC 116), NBS,
  código municipal e alíquota do ISS.
- **Um pedido, duas notas:** a NFC-e / NF-e (caixa, Pedidos Finalizados e Módulo Faturamento) leva só os produtos; os serviços vão na
  NFS-e. Depois da nota dos produtos o sistema oferece a NFS-e; pedido só de serviços vai direto para a NFS-e
  (Pedidos Finalizados: duplo clique > **NFS-e (serviço)**).
- **Vendas > Consulta de Notas Fiscais:** NF-e (55), NFC-e (65) e NFS-e na mesma tela; para a NFS-e: DANFSe (PDF com QR Code),
  consultar, ver retorno, XML, cancelar e emitir de um pedido.
- **Cadastros > Configuração da NFS-e:** município, ambiente (homologação / produção), inscrição municipal, série e próxima DPS,
  regime do Simples e % aproximado de tributos.

## 1.12.1 — 24/11/2026

- **NFC-e / NF-e com NCM recusado pela SEFAZ** (ex.: "Rejeição 778 - Informado NCM inexistente [nItem:1]"): assim que o
  retorno aparece, abre uma janela com o produto do item apontado, o NCM recusado, um campo para o NCM novo e o botão
  **Pesquisar na internet** (a mesma pesquisa do Faturamento, tabela oficial Siscomex). O NCM digitado é conferido na tabela
  oficial vigente e gravado no cadastro do produto. **Gravar e transmitir de novo** reenvia com o mesmo número.
  Vale no caixa (F12 NFC-e e NF-e) e na emissão pelos Pedidos Finalizados.
- **Orçamento para outro cliente:** em *Converter Selecionados (F8)* dá para abrir o novo orçamento já no nome de **outro
  cliente** (ex.: orçamento da matriz faturado para a filial). Em *Converter em Venda (F9)* há também
  **Faturar para OUTRO cliente**: a venda vai para o PDV com o cliente escolhido e o orçamento fica registrado no nome dele.

---

## 1.12.0 — 24/11/2026

- **Agente de envio ao Responsável fiscal (contador):** no 1º dia útil do mês (segunda a sexta, sem feriados), quando o
  primeiro usuário entra, o agente manda por e-mail os arquivos fiscais do mês anterior:
  - o ZIP dos XMLs: pasta local mais a pasta FISCAL (servidor e local), com as notas de todos os caixas;
  - um relatório analítico das NF-e (modelo 55) e outro das NFC-e (modelo 65), em PDF, nota a nota: emitidas e canceladas.
  - Antes, confere se a pasta FISCAL (unidade mapeada ou rede) está acessível. Se não estiver, não envia, avisa e tenta de
    novo de hora em hora e no próximo login.
  - **Só um computador envia:** o mês fica travado no banco (tabela `fiscal_envio_mes`, `SELECT ... FOR UPDATE`).
    Uma trava parada há mais de 30 minutos é considerada abandonada.
  - Histórico em `fiscal_envio_historico`: mês, data e hora, tipo (automático, manual, reenvio), quem, computador,
    destinatário, arquivos, e-mails e situação. Os envios também entram em `email_enviado`.
  - Janelinha no canto da tela com o andamento, a contagem dos arquivos e a hora. Ela fecha sozinha 15 s depois de enviar.
  - Cópia do ZIP e dos PDFs em `FISCAL/CNPJ/AAAA/MM/ENVIO_CONTADOR`. Acima de 18 MB, vai em dois e-mails
    (NF-e + eventos / NFC-e).
- **Configuração Fiscal do Emitente:** aba nova **Responsável fiscal** (nome, e-mail, cópia, telefone, enviar sozinho).
  Fica no `emitente.properties`: `RESP_FISCAL_*`. E-mail vazio = "E-mail do contador" da Configuração de E-mail. O
  automático começa pelo mês em que foi ligado (`RESP_FISCAL_DESDE`).
- **Central dos Agentes:** cartão do envio ao Responsável fiscal com os botões Ligar/Desligar, **Enviar agora** (qualquer
  mês), **Enviar novamente** (mês já enviado) e **Histórico**.
- Relatório Fiscal: opção de PDF sintético (só o resumo por série e o total geral) e filtro por CNPJ do emitente.
- Ajuda do Dema: tópico do envio ao Responsável fiscal.
- **Empresas / Filiais e certificado A1 num lugar só:** a tela Empresas ganhou o bloco **Certificado digital A1**
  (opcional), com arquivo e senha.
  - Ao escolher o .pfx, o sistema lê o CNPJ e o nome do certificado e consulta a Receita, a SEFAZ (cadastro e IE, a mesma
    base do Sintegra), o CEP, o código IBGE e as coordenadas (OpenStreetMap/BrasilAPI). Depois preenche a ficha inteira.
  - O .pfx é copiado para a pasta do `emitente.properties` (`C:\certificados\CNPJ.pfx`). Um certificado antigo com o
    mesmo nome vira `CNPJ_ate_AAAAMMDD_HHMMSS.pfx`.
  - Cada filial guarda o seu certificado.
  - Campos novos na ficha: **Regime (CRT)**, **Inscrição Municipal** e **Mapa** (latitude/longitude, com o botão
    "Buscar no mapa").
  - Tabela `empresa`: colunas novas `crt`, `inscricao_municipal`, `latitude`, `longitude`, `cert_arquivo` e `cert_senha`,
    criadas sozinhas (`ALTER`). A senha fica em Base64 com o prefixo `B64:`: isso só a esconde de relance, não é
    criptografia.
  - **Ao salvar, a empresa grava o `emitente.properties`:** CNPJ, razão, IE, IM, CRT, endereço/número, bairro, município,
    código IBGE, UF, código da UF, CEP, telefone, certificado e senha, mais a chave nova `FILIAL_EMITENTE`. Isso acontece
    quando a filial já é o emitente deste computador. Se o computador emite por outra filial, o sistema pergunta antes
    de trocar.
- **Configuração Fiscal do Emitente:** saíram a aba **Emitente** e o botão "Preencher pela tabela Empresa".
  - No topo aparece o emitente em uso, que vem de Empresas.
  - O certificado e a senha aparecem só para leitura (alteração em Empresas).
  - Ficam as abas SEFAZ, Parâmetros e Responsável fiscal.
- `ConfigFiscal`: o que estiver em branco no arquivo é completado pela linha da empresa do **mesmo CNPJ/filial** do
  emitente (antes vinha da primeira empresa da tabela). Isso inclui IM, CRT, número, município, IBGE, telefone e o
  certificado da filial.
- **Mapa / Rota:** a saída da rota usa a empresa emitente e as coordenadas gravadas no cadastro, sem precisar geocodificar.
  Rua e número saem certos mesmo quando o endereço está dividido entre os campos Logradouro e Endereço.
- Ajuda do Dema: tópicos "Empresas e certificado digital" e "Configuração Fiscal do Emitente".

## 1.11.0 — 23/11/2026

- **NF-e pelo celular (Agente do App de Vendas):**
  - **Natureza da operação escolhida no celular** (mesma lista do Faturamento): 5102/6102 venda de mercadoria,
    5405/6404 com ST, 5101/6101 venda de produção, 5949/6949 outras saídas. Cliente de outro estado usa o CFOP 6xxx
    sozinho (conferido de novo na hora de emitir). A natureza vai no XML/DANFE. A natureza que já vem escolhida fica na
    tela do agente (antes era só o "CFOP da NF-e").
  - **Só pagamento à vista** pelo celular: dinheiro, PIX, cartão de débito e de crédito (crediário saiu).
  - **E-mail digitado no celular** ao pedir a nota (vazio = e-mail da ficha do cliente; ficha sem e-mail recebe o digitado).
  - Cliente novo pelo CNPJ ou pela ficha: o celular recebe **"Cliente cadastrado com sucesso"**.
  - Tabela `app_venda` ganha `CFOP`, `NATUREZA` e `EMAIL_DESTINO` (criadas sozinhas).
- **Ponte pela nuvem — celular fora da loja:** botão **Ligar nuvem** na tela do agente (ou "Ligar a ponte pela nuvem
  junto com o sistema"). O celular abre `https://<nuvem>:8091/celular/<código>/` em qualquer internet; este computador
  busca os pedidos na nuvem (só conexão de saída, sem abrir porta no roteador) e atende com a mesma lógica do Wi-Fi.
  A loja se identifica pela chave da integração (precisa estar conectada no módulo Integração entre Filiais); login do
  celular = usuário e senha do sistema; certificado e banco ficam na loja. **Trocar código da nuvem** gera outro
  endereço. Precisa do **IntegraNuvem 1.4.0** no servidor. Agente sem tela: `agente.AgenteVendas --ponte`.
- Tela do agente mostra Wi-Fi e nuvem separados, QR Code de cada endereço; Central dos Agentes mostra "+ nuvem".
- Ajuda do Dema: tópico do Agente do App de Vendas.
- **Emitente MEI (CRT 4):** a Configuração Fiscal do Emitente aceita **4 = MEI** (tratado como Simples Nacional:
  CSOSN 102/500). Antes só 1, 2 ou 3 — o MEI com CRT 1 levava a rejeição 180 da SEFAZ.
- **CST/CSOSN padrão vazio** na configuração do emitente agora usa o padrão do regime (Simples 102/500, Normal 00/60)
  em vez de sair em branco ("CSOSN não suportado").

## 1.10.1 — 23/11/2026

- **Integração entre filiais — FILIAL recebe sozinha o cadastro da MATRIZ:** a cada ciclo do Agente de Integração e ao
  fechar o sistema, a filial busca na nuvem as alterações de cadastro feitas **pela matriz** e aplica (antes de enviar as
  suas): descrição, unidade, preço, ativo/inativo, **EAN, NCM, grupo e custo**, e cadastra os **produtos novos com
  estoque zero**. O **estoque de cada loja nunca muda** (matriz e filial têm estoques separados) e o **CFOP de cada loja
  fica como está**. Campo vazio na nuvem não apaga o da loja. Na matriz nada muda (ela é a origem).
- Receber atualizações (tela manual) também mostra/aplica EAN, NCM, grupo e custo.
- Produto novo vindo de outra loja não recebe mais CFOP 5102 fixo.

## 1.10.0 — 22/11/2026

- **ETQ - Impressão de Etiquetas** (menu *Estoque*, Ctrl+Shift+T, e cartão "Etiquetas" na tela inicial): módulo
  independente, com subabas:
  - **1. Produtos:** busca por código, controle, código de barras ou descrição; escolha um ou **vários produtos**
    (Ctrl/Shift) e monte a fila. A quantidade de cada um é **editável** (coluna Etiquetas) e, ao adicionar, pode vir da
    **última quantidade impressa** daquele produto, do **estoque atual** ou 1. Leitor de código de barras adiciona direto.
  - **2. Notas de entrada:** lista as notas de compra lançadas (período e fornecedor/nº/chave); ao escolher a nota, os
    itens vêm com a **quantidade que deu entrada** (1 etiqueta por unidade; KG/M fracionado = 1), **editável** item a item.
    Botões "Quantidade que entrou", "1 de cada item" e "Enviar para a fila de Produtos".
  - **3. Texto livre:** qualquer texto (até 8 linhas, no maior tamanho que couber), código de barras opcional e
    **qualquer quantidade**.
  - **4. Histórico / última impressão:** toda impressão fica guardada (data, usuário, origem, produtos/textos e
    quantidades — tabela `etiqueta_impressao`, criada sozinha), **inclusive as impressas pela Entrada de NF-e**.
    **Dois cliques** numa impressão = reimprimir; ou reimprimir só as linhas escolhidas, ou **levar para a fila para
    editar as quantidades**. Na aba Produtos: "Carregar a última impressão" e **"Reimprimir a última"**.
  - **5. Impressora:** tipo de impressora, **medida da etiqueta (largura x altura em mm)**, resolução (dpi), margens,
    campos da etiqueta, prévia, **Imprimir teste** e **Teste de medida** (moldura no tamanho configurado, para acertar a
    medida e as margens). Salva em `config/etiqueta.properties` (a mesma configuração da Entrada de NF-e).
- **Relatório "Ficha de Movimentação por Cliente"** (menu Relatórios — Tela, PDF e E-mail): pedidos do período por cliente
  (todos / faturados / não faturados; um cliente pelo código ou todos; ordem por nome, maior valor ou mais litros).
  **Sintético:** uma linha por cliente (pedidos, quantidade, litros, faturado, valor) e os litros de chopp por tipo.
  **Analítico:** cada pedido (data, nº, NF-e/NFC-e, faturado SIM/NÃO — não faturado em vermelho) com os itens e os litros.
  **No final, o resumo por tipo e embalagem em litros** (igual ao relatório de chopp) e o quadro com clientes, pedidos,
  valor, faturado, não faturado e litros por tipo.
  No fim: **equipamentos controlados com o cliente** (comodato — possui / quantos / quais) e **movimentação do crediário**
  (saldo anterior + compras − pagamentos = saldo; no analítico, cada compra/pagamento). Opção "No fim: equipamentos... e crediário".
- **Todos os relatórios** (Ficha, Vendas por Tipo, Produtos agrupados...): novos botões **"Imprimir A4"** (direto na impressora
  padrão) e **"Imprimir na térmica"** (bobina, com quebra de linha), além de Tela, PDF e E-mail.
- **Ficha por Cliente:** **duplo clique** sobre um cliente no relatório (linha do cliente, pedido, item, equipamento ou crediário)
  refaz a ficha só dele; campo do cliente com **"Pesquisar (F2)"** (abre a pesquisa por nome, CPF/CNPJ ou código), o nome
  aparece ao lado do código, e **"Todos"** volta a mostrar todos os clientes.
- **Ficha por Cliente — equipamentos e crediário:** mostram **todos** os clientes com equipamento controlado ou saldo no crediário,
  mesmo os que **não tiveram pedido no período** (marcados "sem pedido no período"); no analítico, os dias fora de cada equipamento.
- **Equipamentos — descrição:** quando a unidade foi gravada com o **código do produto** (saída automática pela venda), a
  descrição agora é achada pelo código; sem cadastro aparece "PRODUTO n (sem descrição no cadastro)". Vale para o Monitor,
  Controle de Equipamentos, Ficha por Cliente, Pedido A4 e relatórios.
- **Equipamentos — agenda (opcional):** ao enviar para o cliente, campos **Entrega prevista**, **Dia do evento** e
  **Retirada prevista** (com calendarinho e dia da semana). A retirada é sugerida no **próximo dia útil depois do evento**
  (evento na sexta, sábado ou domingo → segunda), podendo alterar. Botão **"Datas / Agenda (F9)"** no Controle de
  Equipamentos para os que já estão com o cliente (ex.: saída pela venda); nova coluna "Agenda" na lista.
- **Calendário de Equipamentos** (menu Controle de Equipamentos): mês na tela com entregas (azul), eventos (verde) e
  retiradas (laranja; vermelho = atrasada) — código e nome do cliente, nº e nome do equipamento. Clique no dia = lista;
  duplo clique = muda as datas; aba "Com cliente, sem data"; botão "Rota de retirada do dia".
- **Relatório de Retirada com Rota** (menu Controle de Equipamentos; tela / A4 / PDF / e-mail / térmica): clientes com
  retirada (ou entrega / evento) no período na ordem da rota pelas coordenadas — sai da empresa, vai ao mais próximo e
  desfaz trechos cruzados; km por trecho e acumulado (linha reta), retiradas atrasadas em vermelho, clientes sem
  localização à parte. Botão **"Abrir rota no mapa"**: paradas numeradas, linha da rota e links do Google Maps.
- **Venda — agenda da chopeira:** ao escolher um equipamento controlado disponível na venda, abre a tela de **entrega /
  evento / retirada** (opcional, botão "Pular"; uma vez por produto na venda). As datas são gravadas com a venda e vão para
  a chopeira quando ela for ligada ao cliente.
- **Retirada atrasada** (chopeira não devolvida no dia da retirada): cartão do Monitor com **fundo laranja pulsando** e
  "RETIRADA ATRASADA n dias"; no dia da retirada, fundo laranja claro e "RETIRAR HOJE"; contador "Retirada atrasada" no topo;
  no Calendário o dia pulsa em laranja; no Controle de Equipamentos a linha fica laranja.
- **Calendário:** equipamento com cliente **sem data marcada** também aparece, no dia em que saiu ("Saída", roxo).
- **Menu Controle de Equipamentos:** primeiro item agora é **"Controle de Equipamentos em Comodato"** (a mesma tela que abre
  ao clicar na chopeira — enviar, devolver, datas / agenda F9, placa de ativo), em negrito.
- **Cadastro de Clientes — CEP:** digitou os 8 números, **3 segundos depois busca sozinho** (ou ao sair do campo); CEP
  inexistente avisa "CEP não foi encontrado". O CEP agora **atualiza** bairro, cidade, UF e IBGE, e a rua quando for outra
  rua (mantém o número se for a mesma). Nova linha **"Mapa (coordenadas)"**: busca a coordenada do endereço e, ao salvar,
  grava para o Mapa / Rota dos equipamentos.
- **Mapa dos equipamentos / Rota:** o servidor do OpenStreetMap passou a bloquear ("Access blocked") — o mapa agora usa o
  Esri (ruas, sem chave) e, se falhar, o Esri topográfico (o CARTO exige chave paga). Coordenada buscada por partes (rua e número, cidade, UF, CEP), depois
  pela rua, pelo CEP (BrasilAPI) e só por último pela cidade; as posições "aproximado (cidade)" antigas são refeitas.
- **Etiquetas dos equipamentos** (chopeira, cilindro, barril, transformador...): nova aba **"6. Equipamentos"** no ETQ, botão
  **"Etiqueta (cód. barras)"** no Controle de Equipamentos e item no menu Controle de Equipamentos. Etiqueta com descrição,
  nº da unidade, placa de ativo e **código de barras = nº da unidade** (o leitor acha o equipamento).
- **Ficha / Kit dos Equipamentos** (menu Estoque e Controle de Equipamentos; botão "Ficha / Kit" no Controle de Equipamentos):
  o que vai junto com cada chopeira — engate (quegue), mangueiras, cilindro de CO2, transformador... (botão "Usar modelo de
  chopeira", copiar de outro). **Peso do cilindro de CO2 pela quantidade de chopp** do pedido (faixas: até 50 L = 4 kg,
  até 100 L = 6 kg... ajustáveis), com simulação.
- **Venda:** a tela da chopeira mostra o que vai junto; ao gravar, o sistema soma os litros de chopp do pedido e grava
  **"ACOMPANHA: ..."** (com o peso do CO2) na chopeira — aparece na Observação do Controle de Equipamentos, no Monitor e
  na **Ordem de Entrega A4** (que também usa a retirada marcada como retorno previsto).
- **Controle de Anexos** (opcional, menu Estoque e Controle de Equipamentos): ligado, ao gravar venda com chopeira ou chopp
  abre a **leitura dos códigos de barras** da chopeira, barril, cilindro e transformador (itens da ficha com "Ler código").
  As unidades lidas vão para o cliente ligadas à venda e entram no "Acompanha" ("LIDOS: ..."); histórico com busca por
  venda, código ou cliente; "Ler anexos de uma venda já gravada".
- **Correção:** "Duplicate column name 'obs_kit'" ao abrir o Controle de Equipamentos — a conferência das colunas agora olha
  todas as tabelas e, se a coluna já existir, segue sem erro.
- **Correção:** a tela de agenda da chopeira aparecia duas vezes na venda (ao escolher e depois da quantidade) — agora
  pergunta uma vez por venda; F1 (nova venda) e cancelar limpam.
- **Correção:** o kit ("Acompanha") não aparecia quando a venda reaproveitava a chopeira que já estava com o cliente. Agora,
  depois de ligar as chopeiras à venda (qualquer caminho), o sistema aplica o kit e as datas da venda; a Ordem de Entrega A4
  mostra o "Acompanha" no quadro **OBSERVAÇÕES** (e monta pela ficha se a venda for anterior).
- **Cadastro de Produtos:** o CFOP não vem mais preenchido com **5102**. Em branco, a NF-e / NFC-e usa o CFOP padrão da
  Configuração do Emitente.
- **Venda — equipamento controlado:** a tela da chopeira mostra as **unidades do equipamento**: **verde = disponível** (na
  empresa), **laranja = com cliente** (nome, dias fora e retirada), cinza = fábrica. Clicando no verde, escolhe **qual
  chopeira vai** (Ctrl + clique = mais de uma); sem escolher, o sistema manda a primeira disponível.
- **Venda — pesquisa de produtos:** chopeira / equipamento controlado já aparece **verde** (tem disponível) ou **laranja**
  (todas com cliente) na lista, com "[ n disponível · n com cliente ]" na descrição, antes de escolher.
- **Relatório "Vendas por Tipo e Embalagem (litros)"** (menu Relatórios — Tela, PDF e E-mail): os pedidos do período
  (todos / faturados / não faturados) agrupados por **tipo** (chopp claro/pilsen, escuro, vinho, IPA...) e por
  **embalagem** (50 L, 40 L, 30 L..., a granel), com quantidade, **litros**, % e valor. Ex.: CHOPP CLARO: 50 L x1 + 40 L x1
  = **90 L**. No fim, **total por embalagem** de todos os tipos (ex.: 50 L: Claro 1, Escuro 2) e o total geral em litros.
  Analítico mostra os produtos de cada embalagem. Tipo e litros por unidade vêm da tela "Tipos dos produtos" (botão no
  próprio relatório); sem cadastro, o tipo é achado pela descrição (CHOPP ... CLARO / PILSEN / ESCURO...).
- **Vendas - F10 = Produto a Comprar:** na tela de Vendas, com o cursor na grade de produtos da pesquisa ou na grade
  de itens do pedido, **F10 sobre a linha** coloca o produto na lista de compras (aviso verde rápido, sem parar a venda).
  F10 de novo no mesmo produto pergunta se quer tirar da lista. Fora das grades o F10 continua abrindo o Monitor.
  Tabela `produto_comprar` (criada sozinha).
- **Relatório "Produtos a Comprar"** (menu Estoque, menu Relatórios e cartão na tela inicial): pendentes / já comprados /
  todos, período e filtro; estoque atual, **último fornecedor e último custo** (da última nota de entrada), quem marcou.
  "Qtd a comprar" e "Observação" editáveis na grade. **Imprimir A4** (PDF com logo e dados da empresa; estoque zerado em
  vermelho), **Enviar por e-mail** (PDF anexo) e **Imprimir na térmica**. Marcar como comprado, voltar para "a comprar"
  e excluir da lista. Sem linhas selecionadas sai a lista inteira; com linhas selecionadas, só elas.
- **Novo tipo de impressora: "Driver do Windows"** — imprime em qualquer impressora instalada (Elgin, Argox, Zebra,
  Bematech de etiqueta ou impressora comum), cada etiqueta numa página do tamanho configurado. Continuam ESC/POS
  (térmica de cupom) e ZPL.
- **Corte** para todos os tipos de impressora: *não cortar*, *cortar no fim da impressão* ou *cortar depois de cada
  etiqueta (ou linha)*. ZPL usa ^MMC/^MMT; driver do Windows manda um trabalho por linha (no driver, corte "ao final do
  trabalho"); térmica de cupom corta como escolhido.
- **Etiquetas por linha** (1 a 6, rolos com etiquetas lado a lado) e **espaço entre as colunas** em mm (ZPL e driver do
  Windows). **Regra:** a largura informada é o **espaço total** (ex.: 70 mm); com 2 por linha as etiquetas são organizadas
  dentro desses 70 mm e cada uma é **ajustada / reduzida** ((70 − espaço) ÷ 2 = 34 mm com 2 mm de espaço). O sistema
  **avisa** ao mudar a quantidade por linha, mostra o aviso na tela e pede confirmação ao salvar; textos e código de
  barras diminuem para caber. A prévia mostra a linha inteira.
- **Distância entre as etiquetas** em mm e **sensor** (espaço/gap, marca preta ou papel contínuo — no contínuo a
  distância entra no avanço de cada etiqueta). **Teste de distância**: 3 linhas de etiquetas com **régua em mm** e o
  número de cada uma, para ver se cada etiqueta começa no lugar certo. **Medir automático (calibrar sensor)**: no ZPL a
  impressora puxa algumas etiquetas e mede sozinha o tamanho e o espaço (~JC); no driver do Windows mostra como calibrar.
- Etiqueta de produto: a descrição agora é quebrada pela largura real da letra e diminui até caber inteira; código,
  controle e localização diminuem a letra em vez de cortar (etiquetas pequenas, como 34 x 23 mm).

## 1.9.12 — 19/11/2026

- **Restaurar Backup do Banco de Dados** (menu *Utilitários*): **só abre para quem está logado como administrador** e,
  para restaurar, pede a **senha de DOIS administradores diferentes**. Botão **"Escolher a pasta do backup..."**: a pasta
  escolhida passa a ser também a do backup automático (grava `PASTA_BACKUP` no saida.properties). Lista os backups da pasta do
  backup automático (o feito ao sair do sistema; pasta `backup` ao lado do jar ou `PASTA_BACKUP` do
  saida.properties), do mais novo para o mais antigo, e permite escolher outro arquivo (.zip ou .sql).
  - Antes de restaurar, **confere se o backup está inteiro** (zip danificado ou dump interrompido é recusado).
  - Pede para digitar **RESTAURAR** e faz um **backup do banco atual** (`..._ANTES_RESTAURAR_...zip`) para poder voltar.
  - Restaura sempre no banco que o sistema usa agora. No fim, pede para fechar e abrir o NewSystem de novo.
- **Backup ao sair:** o .zip é gravado com nome temporário e só vira .zip quando termina. Clicar em
  "Sair sem esperar" no meio não deixa mais um .zip pela metade (fica o .sql completo, que também pode ser restaurado).
- **Consulta de Produtos MSSQL - Conferir ativo/inativo (contábil C)** (substitui o botão "Inativar no MySQL"): no MSSQL
  cada produto tem uma linha contábil **C** e outra **D**; só a C vale. A conferência compara o MySQL com a linha C:
  status 9 = deve estar **inativo**, outro status = deve estar **ativo**, e mostra o que vai **inativar** e
  **reativar** para conferir antes de aplicar. **Só muda o ativo/inativo**: preço, custo, estoque e descrição ficam
  como estão; produto que não está no MSSQL (cadastrado depois no NewSystem) não é tocado. Produto que **só existe como
  D** (veio a mais) e **cópia a mais de código repetido** no MySQL vêm marcados para **inativar**. Linha com descrição
  muito diferente da do MSSQL vem desmarcada para conferir. Antes de aplicar, faz um **backup do MySQL**
  (`..._ANTES_CONFERIR_ATIVOS_...zip`), que pode ser restaurado pela tela Restaurar Backup.
- **PDV - pesquisa de produtos:** depois de incluir um item, o cursor volta para o **campo de pesquisa vazio**, mas a
  **grade continua com os produtos da última pesquisa** (ex.: as lixas, com o estoque já atualizado) para escolher outro
  parecido. A grade só muda quando você começa a digitar outro produto. Seta para baixo na pesquisa vai para a grade.
- **Cadastro de Produtos - botão "Excluir produto"** (só **administrador**: logado como admin ou com a senha de um
  administrador): só exclui produto que **nunca foi usado**. Se tiver qualquer
  registro (venda/pré-venda, pedido, cupom ou nota, compra/nota de entrada, devolução, movimento de estoque, orçamento,
  equipamento), mostra onde foi usado e oferece **"Inativar agora"**. O excluído vai para `produtos_excluido` (com data
  e usuário) e pode ser restaurado no botão **"Produtos excluídos..."**.
- **Gravar no MySQL (importação):** exige "Só contábil = 'C'" (grade recarregada com o filtro), **não traz os de
  status 9** e **pula o código que já existe** na loja (não duplica nem muda preço). Antes, as linhas C e D entravam
  juntas e o produto podia ficar em dobro ou com o ativo/inativo errado.

## 1.9.11 — 19/11/2026

- **Código do produto na NF-e e na NFC-e (cupom):** o campo código do item (cProd) agora mostra o **código do
  produto** do cadastro, e não mais o número de controle interno. O controle continua sendo usado por dentro
  (achar o produto, ST retido, conferência de nota em dobro). Produto sem código no cadastro continua saindo
  com o controle. Vale para NFC-e, NF-e do caixa, NF-e do Módulo Faturamento, 2ª via do cupom e prévia.
  Também no **pedido impresso** (térmica e prévia "Pedido N - Prévia de Impressão"), no **comprovante do crediário**
  e no **Pedido A4**: a linha do item fica "001 100008 PARAFUSO..." (sequência + código do produto), e não mais
  "001 10 ..." (sequência + controle).
- **Faturamento - observação da nota guardada no cliente:** ao emitir a NF-e, o texto da aba
  *Mensagem / observação* fica gravado no cliente (tabela nova `fat_obs_cliente`). No próximo faturamento desse
  cliente o campo já vem preenchido; sem observação guardada, continua vindo a mensagem padrão. Apagar o texto e
  emitir apaga a observação guardada.
- **Faturamento - observação por item (opcional):** a grade *Itens a serem faturados* ganhou a coluna
  **Observação (opcional)** com as opções CONSIGNADO, COM DEFEITO, TROCA e BRINDE (ou texto livre). A observação
  vai na nota nas informações adicionais do produto (junto com "PEDIDO nº") e aparece na pré-visualização. Itens
  iguais com observações diferentes não são agrupados.
- **Faturamento - mesmo produto lançado duas vezes no pedido:** não é mais somado numa linha só (ex.: CHOPP PILSEN 50
  10 un + CHOPP PILSEN 50 1 un em COMODATO saem como duas linhas na NF-e). A opção "Agrupar itens iguais" agora
  junta somente o mesmo produto/preço/observação de **pedidos diferentes**. (No cupom/NFC-e e na NF-e do caixa cada
  lançamento já saía em linha separada.)
- **Relatórios > 1. Faturamento (fechamento do dia):** formas separadas em **RECEBIDO À VISTA** (Dinheiro, PIX,
  Cartão Débito, Cartão Crédito - sempre aparecem, mesmo zeradas) com **SUBTOTAL À VISTA**; depois o **CREDIÁRIO** e o
  **TOTAL GERAL (à vista + crediário)**. "TOTAL EM CAIXA" agora é abertura + à vista (o crediário não entra no
  dinheiro do caixa); a linha "TOTAL GERAL + ABERTURA" mostra a soma antiga. O resumo de recebimentos da aba
  Produtos Vendidos segue a mesma ordem (à vista → subtotal → crediário → total geral).

## 1.9.10 — 18/11/2026

- **PDV - pesquisa de produtos em tela menor:** a coluna **Descrição** usa o tamanho da maior descrição só quando
  cabe; em resolução menor ela encolhe para caber e as outras colunas (preço, estoque, controle...) continuam
  visíveis. A descrição completa aparece passando o mouse.
- **Barra de baixo:** em tela menor os textos (usuário, IP, banco, emitente) são cortados em vez de passar por cima
  do relógio.
- **Configuração Fiscal do Emitente:** atalhos **F11 = Salvar** e **F12 = Fechar**; as pastas (logs/PDFs, FISCAL no
  servidor e FISCAL local) têm botão **Escolher...**; a pasta FISCAL local já vem com C:/FISCAL; janela mais larga e
  sem passar da altura da tela.
- **Pasta FISCAL no servidor** agora é uma **lista com as unidades de rede mapeadas** neste computador (ex.:
  X:\FISCAL, com o nome do servidor) e o C:\FISCAL; botão "Atualizar lista". Se nada for escolhido, fica
  **C:\FISCAL**.

## 1.9.9 — 18/11/2026

- **Pasta FISCAL no servidor:** os XML de NF-e e NFC-e (e cancelamentos / CC-e) são gravados organizados em
  **FISCAL \ CNPJ \ ANO \ MÊS \ NF-E** ou **NFCE**. O caminho é informado em **Configuração Fiscal do Emitente >
  Parâmetros**: "Pasta FISCAL no servidor" (a unidade mapeada da estação, ex.: X:\FISCAL, ou o caminho de rede) e
  "Pasta FISCAL local" (padrão C:\FISCAL). Se a pasta do servidor estiver em branco ou o servidor fora (unidade não
  mapeada / rede caiu), grava na pasta local na mesma estrutura e **envia sozinho para o servidor quando ele voltar**.
  **Nada é apagado:** a cópia em C:\FISCAL continua depois de enviada, e a pasta de sempre (C:\nfce) não muda.
- **Utilitários > Pasta Fiscal:** mostra os caminhos e se o servidor está acessível, **organiza todas as notas já
  emitidas** na estrutura nova e **envia para o servidor** o que ficou no C:.
- **Consulta de clientes** (Tela de Vendas e Orçamento): **ESC fecha** a consulta, mesmo com o cursor na lista.
- **Selo Aplica Digital** agora no **painel do topo** da tela (não mais na linha do menu).

## 1.9.8 — 18/11/2026

- **Consulta de Produtos MSSQL - nova importação já traz o inativo:** coluna nova **status (9 = inativo)** na grade
  (só leitura: nunca volta para o MSSQL). No **Gravar no MySQL**, produto com **status 9 entra INATIVO** (não aparece
  para vender); a confirmação mostra quantos entram inativos e o resultado também.
- Voltou o número da loja na confirmação do Gravar no MySQL.
- **PDV - pesquisa de produtos:** a **Descrição do Material** fica com todo o espaço que sobra (as outras colunas
  ficam justas ao título), o **EAN** aparece em letra miúda só para constar, e **passando o mouse sobre a descrição**
  aparece o texto completo. A coluna da descrição se ajusta sozinha ao tamanho da **maior descrição**.
- **Excluir cliente e fornecedor** (botão **Excluir** no Cadastro de Clientes e em Cadastros > Fornecedores): só exclui
  quem **não tem nenhum registro** no sistema (vendas, pré-vendas, crediário, notas, orçamentos, PIX, equipamentos /
  notas de entrada, produtos, pedidos à fábrica...). Se tiver, mostra onde está sendo usado. O excluído fica guardado
  em **Clientes excluídos** / **Fornecedores excluídos** (com data e usuário), para consulta, e pode ser **restaurado**.
- **Ao abrir o sistema**, o cursor já fica no campo de **pesquisa de produtos** da Tela de Vendas / PDV.
- **Selo Aplica Digital** saiu da barra de baixo (ficava sobreposto) e foi para o **topo**, à direita do menu.

## 1.9.7 — 18/11/2026

- **Integração entre lojas leva o produto ATIVO / INATIVO** (precisa do servidor IntegraNuvem 1.2.1):
  - Inativou (ou reativou) um produto na matriz: o Agente envia a mudança.
  - Na filial, em **Receber atualizações de cadastro**, aparece "INATIVAR produto" / "REATIVAR produto"; ao aplicar,
    **só o status** muda na filial (estoque não muda).
  - Produto inativo que a filial ainda não tem não é cadastrado lá.
- **Estoque continua NÃO integrado:** cada loja tem o seu. A integração não copia saldo de uma loja para outra.

## 1.9.6 — 18/11/2026

- **Inativar no MySQL (status 9)** agora mostra uma **grade de conferência** antes de gravar: os produtos que estão
  **ativos no MySQL** e **inativos (status 9) no MSSQL**, com controle, código, descrição nos dois bancos, preço e
  estoque. Cada linha tem a caixa **Inativar** (desmarque os que não devem ser inativados; "Marcar todos" /
  "Desmarcar todos"). O botão **Confirmar inativação (N)** grava **só o status** dos marcados; se der erro, nada é
  gravado.

## 1.9.5 — 18/11/2026

- **Produto ATIVO / INATIVO** (novo): produto inativo **não aparece para vender** (PDV, orçamento e app do celular),
  mas continua no cadastro, no estoque e no histórico. Campo novo no banco, criado sozinho.
- **Cadastro de Produtos:** caixa **"Produto ATIVO"** na ficha (desmarque para inativar, marque para reativar; grava na
  hora, com confirmação). Na grade, o produto inativo aparece em cinza, riscado, com **(INATIVO)**.
- **Consulta de Produtos MSSQL:** botão **"Inativar no MySQL (status 9)"**: os produtos com **status = 9** na tabela de
  preços do MSSQL ficam **inativos** no MySQL (procura pelo código do produto). **Só muda o status**: não cadastra o
  produto de novo e não altera preço, custo nem estoque. Antes de gravar mostra quantos serão inativados.

## 1.9.4 — 18/11/2026

- **Monitor de Operações - Clientes Devedores:** cartões menores e legíveis, com o **nome do cliente em destaque**
  (negrito, azul-escuro), o **saldo em vermelho** e CPF/CNPJ e telefone embaixo. **Clicar no cartão abre a ficha do
  cliente no Crediário** (baixa, histórico, estorno); ao fechar, a lista de devedores se atualiza.
- **Monitor - Produtos Controlados:** nome do cliente / "NA EMPRESA" em **negrito e maior**; textos dos cartões não
  ficam mais ilegíveis.
- **Controle de Equipamentos - Devolução:** o estado do equipamento é escolhido numa **lista fixa** (Bom estado, Suja,
  Chopeira com defeito, Quebrada). Em **Outros (digitar)** o campo é liberado e a descrição é obrigatória.
- **Controle de Equipamentos - Placa de ativo fixo:** campo novo **Placa de ativo fixo (patrimônio)** ao cadastrar a
  unidade, coluna **Placa Ativo** na grade e botão **Placa de Ativo** para informar/alterar nas unidades que já
  existem. Aparece também na dica do cartão no Monitor. (Coluna nova criada sozinha no banco.)
- Monitor - Produtos Controlados: dados do cliente no cartão em **preto**.
- **Equipamentos na fábrica / fornecedor** (ex.: barril vazio indo para encher): no Controle de Equipamentos,
  **Enviar p/ Fábrica** (unidades verdes selecionadas; fábrica, documento e observação) e **Retorno da Fábrica**
  (unidades azuis). Ao enviar, a unidade sai do estoque (50 › 49) e volta no retorno (49 › 50). Tudo fica no
  **extrato da unidade** (Histórico F8: "Envio p/ fábrica" / "Retorno da fábrica"), junto com a placa de patrimônio.
  Situação nova **NA FÁBRICA** em **azul** no Controle, na Consulta e no Monitor (contador e filtro "Na fábrica").
- **Pedido à Fábrica** (menu Controle de Equipamentos), para a troca de barris:
  - Monte os **cheios pedidos** (ex.: 5 x BARRIL 50 L) e **leia o código de barras** (ou a placa) de cada **vazio**.
  - Conferência na hora: vazios a menos que o pedido = **"PEGANDO N EMPRESTADO(S)"**; barril **da fábrica** lido =
    **DEVOLUÇÃO de empréstimo** (fica "aguardando aceite"). Os avisos vão no **PDF do pedido** para a fábrica.
  - **Receber cheios**: leia o código de cada cheio que chega. Barril nosso volta ao estoque; código desconhecido é
    barril da fábrica e é cadastrado como **EMPRESTADO** (com o código dele, aparece "(da fábrica)").
  - **Fábrica aceitou a devolução**: os barris dela saem do controle (o histórico fica).
  - **Saldo com as fábricas**: barris da fábrica conosco, devoluções aguardando aceite e nossos que estão lá.
- **Mapa dos clientes com equipamentos** (menu Controle de Equipamentos): abre no navegador (OpenStreetMap, grátis),
  um marcador por cliente com a lista dos equipamentos e dias; vermelho = mais de 30 dias, laranja = barril da
  fábrica. O endereço vem do Cadastro de Clientes e a coordenada é buscada uma vez e guardada.
- Controle de Equipamentos: botões em duas linhas (não somem em tela menor).
- **Menu novo "Controle de Equipamentos"** (na barra, depois de Estoque): Monitor em Tempo Real, Cadastro de Ativos /
  Controle de Equipamentos, Consulta de Equipamentos, Marcar controlados em lote e **Relatório de Equipamentos**.
- **Relatório de Equipamentos** (tela, PDF e e-mail): *Sintético* = por equipamento (ex.: barril 5/10/20/30/50 L,
  chopeira, cilindro CO2 2 kg) as unidades, **na empresa**, **com cliente** e **na fábrica**; *Analítico* = unidade a unidade com placa de ativo, cliente, data de saída e dias fora (destaque para
  mais de 30 dias). Filtros: situação, cliente e, opcional, período das saídas.
- **Cadastros > Fornecedores (Receita / CEP)** (novo): lista à esquerda e ficha à direita; **Consultar CNPJ na
  Receita** preenche razão, fantasia, endereço, IBGE, telefone e e-mail; **Buscar CEP**. Os fornecedores cadastrados
  aparecem na lista de fábricas do **Pedido à Fábrica** e do **Enviar p/ Fábrica**.
- **Cadastro de Clientes** com o visual do VendasNFe: barra no topo (Novo F7, Salvar F8, Receita, IE SEFAZ, Sintegra,
  Buscar CEP, Inativar, Atualizar lista), **lista de clientes à esquerda** (um clique abre na ficha; "Mostrar
  inativos") e ficha à direita em seções (Identificação / Endereço obrigatório para NF-e). O cabeçalho avisa o que
  **falta para emitir NF-e**. F5/F10 continuam funcionando. A ficha de clientes das Vendas (F2) não mudou.

## 1.9.3 — 18/11/2026

- **Tela de Vendas sempre com os produtos atualizados.** Produto novo ou alterado (preço, descrição, estoque) no
  Cadastro de Produtos, na Entrada de NF-e, na Integração ou em **outro computador** aparece na grade da Tela de
  Vendas já aberta, sem fechar e abrir: neste computador na hora; vindo de outro, em até 30 segundos. O que estava
  digitado na pesquisa e o produto selecionado continuam.
- **Orçamentos:**
  - O produto recém-incluído aparece **no topo** da grade de itens (do mais novo para o mais antigo). A numeração
    "Item", a ordem gravada e a do PDF continuam na ordem em que os produtos entraram.
  - A consulta de cliente (F2 / botão) agora é a **mesma tela do F2 da Tela de Vendas**: grade com ID, nome,
    CPF/CNPJ, telefone e cidade, pesquisa enquanto digita, Enter / duplo clique escolhe e **ESC fecha**.
    Os pré-cadastros do orçamento também aparecem.
  - Janela **Incluir no orçamento** toda pelo teclado: abre com a **Quantidade** já selecionada (é só digitar por
    cima); **Enter** vai para o **Valor unitário** (também selecionado); **Enter** vai para o **OK**; **Enter** grava.
    **ESC** fecha sem incluir.
- **Tela de Vendas:** a janela **Ficha do Material - Confirmar Inclusão** funciona do mesmo jeito (Quantidade
  selecionada › Enter › Valor de Venda selecionado › Enter › OK › Enter grava; ESC fecha).
- **Tela de Vendas - pesquisa de produto:**
  - Depois de incluir um item, a **pesquisa continua** (ex.: "lixa"): dá para escolher outra lixa sem digitar de novo.
    O texto fica selecionado: digitar troca a pesquisa; Enter vai para a grade. Venda nova começa sem pesquisa.
  - O **mais parecido vem primeiro**: código/EAN igual, depois a descrição que começa com o texto ("LIXA D'AGUA"
    antes de "DISCO LIXA"), depois as que só contêm. A **1ª linha já fica selecionada**.
  - **Enter** ou **seta para baixo** na pesquisa vai para o 1º produto da lista; **ESC** na lista volta para a pesquisa.
  - Depois de incluir pela Ficha do Material, o cursor **volta para o mesmo produto na lista** (é só descer com a seta
    para pegar o próximo). Pelo leitor de código de barras continua na pesquisa.
  - Campo de pesquisa **maior**, com **fundo laranja claro e borda laranja** enquanto o cursor está nele.
- **Cadastro de Produtos:** alteração feita direto na grade da consulta é **gravada ao sair da célula ou da grade**
  (clicar na pesquisa, num botão, em outra aba...). Antes, sem dar Enter, o valor ficava só na tela. Se a gravação
  falhar, aparece um aviso.

## 1.9.2 — 17/11/2026

- **Ao sair do sistema, integração e backup automáticos.** Depois de confirmar "Sair", aparece a janela
  *Saindo do sistema*:
  - **Integração** (só nas lojas conectadas à nuvem): envia vendas, faturamento, produtos novos/alterados e os
    usuários (a matriz envia, a filial recebe).
  - **Backup** do banco de dados, compactado (.zip), na pasta **backup** ao lado do sistema. Guarda os **10 mais
    recentes** e apaga os mais antigos.
  - Tudo tem limite de tempo e o botão **Sair sem esperar**.
  - Configurável no arquivo **saida.properties** (pasta do sistema): ligar/desligar cada parte, outra pasta de
    backup (ex.: um HD externo) e quantos guardar.

## 1.9.1 — 17/11/2026

- **Entrada de NF-e pela chave da SEFAZ: dá para corrigir mesmo com tudo verde.** Antes, quando todos os itens ficavam
  vinculados (verdes), a nota era incluída sozinha e não dava para trocar um produto nem o preço. Agora o sistema
  **pergunta**: *Incluir agora* (como antes, sem mudar preços) ou *Conferir / alterar antes*.
- Em qualquer item, inclusive os verdes: **duplo clique** ou **botão direito › Trocar o produto (fazer novo vínculo)**,
  e **botão direito › Alterar o preço de venda** (ou digite direto na coluna PREÇO VENDA). Ao incluir a nota, o
  vínculo novo substitui o antigo para as próximas notas desse fornecedor.

## 1.9.0 — 17/11/2026

- **Integração entre Filiais mais simples: a matriz gera a chave de cada filial.**
  - Na aba 5, dois botões: **Sou a MATRIZ** (ativação, como antes) e **Sou uma FILIAL**.
  - Aba nova **6. Gerar chaves das filiais** (só na matriz): mostra o CNPJ da matriz; escolha o **número da filial**,
    o nome e, se tiver, o **CNPJ da filial** (depósito sem CNPJ: deixe em branco) e clique em **GERAR CHAVE**.
    A chave sai no formato **ABCD-EFGH-JKLM-NPQR/2** (o número depois da barra é a filial). Lista as lojas com a
    situação da chave e o último uso.
  - Na filial, **Sou uma FILIAL**: digite o **CNPJ da matriz** (ou o da filial, se foi cadastrado) e a chave.
- **Usuários do sistema na sincronização:** a matriz envia a tabela de usuários no **ENVIAR TUDO**; a filial recebe ao
  conectar, no ENVIAR TUDO e no RECEBER ATUALIZAÇÕES, e já pode entrar no sistema com eles. A matriz manda: usuário
  novo ou alterado (senha, perfil, ativo) na matriz chega na filial; usuário que só existe na filial continua lá.
  As senhas vão sempre protegidas (hash).
- Configurar a integração (matriz, filial, chaves, opções avançadas) agora **exige administrador**.
- Ajuda (Dema) da integração reescrita, passo a passo.
- Precisa do servidor da nuvem **IntegraNuvem 1.2.0**.

## 1.8.1 — 17/11/2026

- **Correção: nota com pagamento em PIX rejeitada pela SEFAZ.** O PIX (tPag 17) agora vai no XML com o grupo de
  pagamento eletrônico no padrão "não integrado" (como o cartão). Funciona mesmo sem a chave da API do banco
  cadastrada. Vale para NFC-e, NF-e do caixa e NF-e do Faturamento ("À VISTA - PIX").

## 1.8.0 — 12/11/2026

- **Integração entre Filiais: tela de sincronização nova, bem mais simples** (aba 5). Mostra se esta loja é a
  **MATRIZ** ou a **FILIAL** e só os botões que fazem sentido:
  - **Ativar a MATRIZ:** o **CNPJ vem do cadastro da empresa**; digite o código de ativação enviado pela Aplica Digital
    e crie a senha do usuário **admin** do aplicativo de consulta. Não precisa mais de chave copiada à mão.
  - Na matriz, **Gerar código para conectar a filial**; na filial, **Conectar esta FILIAL** com esse código: ela recebe
    sozinha o CNPJ da matriz, o número (filial 2) e a chave.
  - **ENVIAR TUDO:** cadastro e estoque desta loja, **vendas** (com itens, preço de tabela × preço vendido, nota e
    chave) e faturamento.
  - **RECEBER ATUALIZAÇÕES:** mostra o que a outra loja mudou no cadastro (**preço, unidade, descrição**) e os produtos
    que esta loja ainda não tem; você confere, desmarca o que não quiser e aplica. **O estoque desta loja nunca muda.**
  - Opções técnicas (loja, chave do produto, dias) ficaram em **Opções avançadas**.
- O cadastro da **matriz manda**: a filial envia o estoque e as vendas dela, mas não troca o preço/descrição de um
  produto que veio da matriz.
- O **Agente de Integração** também envia as vendas com itens e nota.
- Aplicativo de consulta (nuvem): menus **Vendas** (pedido, cliente, nota e chave; em **vermelho** as vendas com item
  abaixo do preço de tabela, nas duas lojas) e **Movimento**, com atalhos **Hoje, Este mês, Mês anterior e Este ano**.

## 1.7.0 — 11/11/2026

- **Integração entre Filiais pela nuvem Aplica Digital.** O módulo deixa de gravar direto no SQL Server: produtos,
  estoque, transferências, ficha de movimento e faturamento vão por **HTTPS** para o servidor da Aplica Digital
  (MariaDB), que só aceita o certificado verdadeiro da nuvem.
  - Aba **Sincronização**: no lugar de IP, banco, usuário e senha do SQL Server, informe o **CNPJ do cliente**
    (o da matriz) e a **Chave desta loja**, gerada no aplicativo de consulta (menu Filiais). Depois
    **Salvar configuração**, **Testar conexão** e **SINCRONIZAR TUDO**.
  - Vários clientes usam o mesmo servidor, separados pelo CNPJ; uma loja só grava os dados dela.
  - O aplicativo de consulta pelo celular (que era o app_inovar no IIS) agora fica na própria nuvem,
    com entrada por CNPJ + usuário + senha.

## 1.6.1 — 11/11/2026

- **Selo "Aplica Digital"** (ícone pequeno + nome) no rodapé do login e na barra de status do Menu Principal,
  ao lado do relógio. Clicando, abre o site aplicadigital.app.br.

## 1.6.0 — 11/11/2026

- **NFC-e: escolha da impressão depois da autorização.** Quando o cupom é autorizado (F9 no Recebimento ou
  Transmitir em Pedidos Finalizados), o sistema pergunta **Térmica (80mm)**, **A4** ou **Não imprimir**.
  - Térmica: como antes (ESC/POS direto na impressora, ou o PDF de 80 mm conforme IMPRESSAO_NFCE).
  - A4: gera o DANFCE em folha A4 (`DANFE_NFCE_<chave>_A4.pdf`, na mesma pasta do cupom) e abre ou imprime
    conforme a configuração da NF-e A4 (IMPRESSAO_NFE).
  - Depois continua oferecendo o envio por e-mail. O cupom pode ser reimpresso em Vendas > Reimprimir NFC-e.
- **Tela de login arredondada**, igual à do VendasNFe: sem a barra do Windows, cantos arredondados com borda fina,
  fonte 12 e a janela se arrasta pelo cabeçalho azul. ENTER entra e ESC sai, como antes.

## 1.5.3 — 09/11/2026

- **Ícone na Área de Trabalho com a versão** ("NewSystem 1.5.3"): o sistema cria sozinho ao entrar (uma vez por
  versão) e troca o ícone quando atualiza, ficando sempre um só. Aponta para o jar em uso com o "Iniciar em" certo
  (pasta do sistema). Imagem: logo da empresa (o do DANFE) ou o ícone padrão "NS". Também em
  Ajuda > Criar ícone na Área de Trabalho. Não mexe nos atalhos que já existiam. Sem PowerShell (VBScript fixo).

## 1.5.2 — 09/11/2026

- **fiscal.properties e integracao.properties** passam a ser lidos da pasta do NewSystemV1.jar (como os outros
  arquivos de configuração). Antes eram procurados na pasta de onde o sistema foi aberto: com um atalho com outra
  pasta em "Iniciar em", o sistema não achava a configuração e criava uma nova em branco. Se o arquivo não estiver
  ao lado do jar, continua valendo o da pasta de onde foi aberto (como antes).
- **Liberar-e-Atualizar-NewSystem.bat** (na pasta do projeto): libera a pasta do sistema para os usuários
  (resolve "Acesso negado à pasta de destino") e, se quiser, baixa e instala a última versão do GitHub.
  Roda de qualquer lugar como administrador; grava NewSystem-liberar-log.txt na Área de Trabalho.

## 1.5.1 — 09/11/2026

- **Voz do Dema sem PowerShell (correção do bloqueio do AVG):** a voz rodava o PowerShell escondido com comando
  codificado, e o AVG de um cliente colocou o powershell.exe do Windows em quarentena (IDP.HELU.PSE).
  Agora a voz usa a síntese do Windows (SAPI) por um VBScript fixo (pasta ajuda_voz) e vem **desligada por padrão**
  (liga no alto-falante do Dema ou em Ajuda > Voz do Dema).
- **Atualização automática sem PowerShell:** o antivírus AVG (num cliente) colocou o powershell.exe do Windows em
  quarentena por causa do script escondido que trocava o jar. Agora a troca é feita por uma classe Java
  (pasta "atualizador" ao lado do sistema): espera o sistema fechar, guarda o .bak, troca e abre de novo.
  Nada roda escondido nem na pasta temporária.
- Computadores ainda na 1.4.0 / 1.5.0 atualizam para a 1.5.1 pelo método antigo; onde houver AVG,
  instale a 1.5.1 à mão uma vez (copiar o jar).

## 1.5.0 — 09/11/2026

- **Faturamento — Devolução de compra (NF-e ao fornecedor):** botão laranja em "Outras opções".
  Escolhe a nota de compra (Entrada de NF-e), marca os itens e as quantidades, informa o motivo e emite.
  - Nota de compra **referenciada** (NFref), finalidade **devolução**, destinatário = fornecedor.
  - **CFOP** 5202 / 6202; mercadoria com ICMS-ST: 5411 / 6411 (pode ser trocado por item).
  - **CSOSN 900** destacando o **ICMS** e o **ICMS-ST** da compra, proporcionais à quantidade devolvida;
    **IPI devolvido** (impostoDevol); PIS/COFINS CST 49; pagamento 90 (sem pagamento).
  - Impostos lidos do **XML da nota de compra** (pasta xmls_baixados; se faltar, "Localizar XML da compra").
  - Pré-visualização do DANFE; ao autorizar: **baixa o estoque** (Kardex "devolução ao fornecedor"),
    abre o DANFE e oferece o **e-mail** ao fornecedor (PDF + XML). Lista "Devoluções emitidas".
  - Não deixa devolver mais do que foi comprado (desconta as devoluções anteriores).
- **DANFE:** quadro do imposto com "Valor do IPI" e "IPI devolvido".
- Ajuda do Dema e Manual em PDF com o capítulo da devolução de compra.

## 1.4.0 — 09/11/2026

- **Atualização automática pelo GitHub:** ao entrar no sistema, procura versão nova (release) no GitHub.
  Se houver, mostra as principais mudanças e pergunta: Atualizar agora / Depois / Pular esta versão.
  Com a permissão, baixa com barra de progresso, confere o arquivo, guarda o jar atual (NewSystemV1.jar.bak),
  troca, e abre o sistema de novo. Registro em atualizacao.log.
- **Janela "O que mudou"** na primeira vez que o sistema abre depois de atualizado.
- **Ajuda > Procurar atualização**: consulta na hora.
- Configuração em atualizacao.properties (ao lado do jar): repositorio=usuario/nome. Como publicar: COMO-PUBLICAR-VERSAO.md.

## 1.3.1 — 09/11/2026

- **Manual do sistema em PDF:** botão **Manual (PDF)** na janela do Dema e item **Ajuda > Manual do sistema (PDF)**.
  Capa com o Dema, a empresa e a versão; sumário por seção; um capítulo por módulo, com dicas (azul) e cuidados (laranja).
  O manual é montado com os MESMOS textos do Dema (ajuda.txt): para detalhar um módulo, escreva mais no ajuda.txt.
  O PDF fica na pasta "manual", ao lado do NewSystemV1.jar.

## 1.3.0 — 09/11/2026

- **Dema, o assistente de ajuda** (o mesmo do VendasNFe): aparece animado, fala em voz alta (voz do Windows)
  e explica a tela aberta.
  - Botão **?** no topo, ao lado do nome do usuário, ou **Ctrl+F1**.
  - Menu **Ajuda**: "Dema: ajuda desta tela", "Dema: conheça os módulos" (explica todos os módulos),
    "Dema: apresentação" e "Voz do Dema" (liga / desliga a voz).
  - Na primeira vez que cada usuário do Windows entra, o Dema se apresenta.
- Textos em `src/main/resources/ajuda/ajuda.txt`. Para corrigir sem gerar o jar, copie o arquivo para a
  pasta do NewSystemV1.jar com o nome ajuda.txt e edite: ele tem prioridade.
- Obs.: no NewSystem o F1 continua sendo a Tela de Vendas / Nova Venda; por isso o Dema usa Ctrl+F1.

## 1.2.2 — 09/11/2026

- **Topo do sistema:** mostra a empresa configurada (emitente): razão social na 1ª linha, com o logo do tamanho de
  um ícone; CNPJ, IE e cidade/UF na 2ª linha, junto com o nome e a versão do sistema.
- **Ao entrar no sistema** já abre a Tela de Vendas / PDV (a aba Início continua ao lado).

## 1.2.1 — 09/11/2026

- **Pedidos Finalizados — coluna "Documento":** mostra o cupom ou a nota ligada ao pedido ("NFC-e 182", "NF-e 1661").
  Clique sobre ele: NF-e abre o DANFE; NFC-e abre o cupom (PDF) e oferece imprimir na térmica ou enviar por e-mail.
  Sem PDF neste computador, oferece a 2ª via na térmica.
- O duplo clique no pedido continua abrindo a tela Emitir Documento (ou o documento, se já existir).

## 1.2.0 — 09/11/2026

Tela **Emitir Documento** (duplo clique no pedido em Pedidos Finalizados e depois da venda):
- **Pedido que já tem cupom / nota autorizado:** abre direto o documento em vez de perguntar.
  Cupom NFC-e → Térmica (2ª via), A4 (PDF) ou e-mail. NF-e → abre o DANFE e oferece o e-mail (PDF + XML).
  A nota é encontrada esteja ela ligada pelo painel de Pedidos Finalizados, pelo módulo de Nota Fiscal ou pelo caixa.
- **F10 Nota Fiscal:** abre o módulo de Nota Fiscal já com o pedido (igual ao F10 do fechamento da venda).
- **F9 Cupom Fiscal:** ao abrir, confere o NCM dos produtos (pede e grava no cadastro o que faltar) e pergunta se
  quer informar o CPF / CNPJ do consumidor.
- **F11 Pedido:** pergunta Térmica (80mm), A4 (PDF) ou e-mail (PDF do Pedido A4 anexado).

## 1.1.2 — 09/11/2026

- **Vendas / PDV — Pedidos Finalizados:** retirados os botões NFC-e, NF-e, Pedido e Crediário.
  A emissão do documento continua pelo duplo clique / Enter no pedido.

## 1.1.1 — 09/11/2026

- **Voltar p/ Orçamento em conversão parcial (orçamento filho):** depois de voltar, pergunta se devolve os itens
  para o orçamento pai (ficam LIBERADOS) e encerra o filho; abre o pai em seguida.
- No filho já ABERTO, o "Voltar p/ Orçamento" faz direto a devolução ao pai.
- O filho encerrado fica em Cancelados (histórico), não é apagado: o Kardex cita o número dele.

## 1.1.0 — 09/11/2026

- **Orçamentos — botão "Voltar p/ Orçamento"** (no orçamento e na Consulta): desfaz a conversão em venda
  enquanto a venda NÃO foi finalizada no PDV. Os itens saem do PDV, o estoque volta (Kardex: "Estorno — venda voltou
  para o orçamento") e o orçamento fica ABERTO com os itens LIBERADOS. Funciona também no orçamento de origem de uma
  conversão parcial. Se a venda já virou pedido / nota, avisa que é preciso cancelar a venda.
- **Tela de Vendas aberta** recarrega sozinha depois do "Voltar p/ Orçamento" (sem mexer de novo no estoque).
- **Pré-venda:** a gravação agora ATUALIZA as linhas existentes (mesmo produto) em vez de apagar e incluir de novo.
  O número da linha não muda, e o orçamento convertido continua achando a venda e a nota.
- **Orçamento:** item cuja venda saiu do PDV (F1 / Delete) mostra "SAIU DO PDV (use Voltar p/ Orçamento)"
  em vez de ficar "NO PDV (aguardando fechamento)" para sempre.
- Pasta oficial passou a ser a do OneDrive (trazido de C:\ProjetoJintellige o orçamento com conversão parcial).

## 1.0.1 — 09/11/2026

- **Vendas / PDV — itens dobrando:** a pré-venda era gravada de novo a cada alteração sem apagar a cópia anterior
  (1 item virava 2 linhas iguais). Agora cada gravação substitui a anterior do terminal.
- **"Pré-Venda Pendente" voltando:** "Cancelar e Estornar Estoque" estorna a última gravação e apaga todas as
  gravações em digitação do terminal. Fechar a pergunta no X agora continua a pré-venda (antes ela ficava esquecida
  no banco com o estoque baixado).

## 1.0.0 — 09/11/2026

Primeira versão numerada.

- **Tela de login** no mesmo visual do VendasNFe: faixa no topo com o nome do sistema, botões Sair / Entrar,
  rodapé com o banco conectado e a versão. ESC sai.
- **Versão do sistema** no título do login, no rodapé do login e no título do Menu Principal.
- **Vendas / PDV — F1 (Nova Venda)** agora devolve ao estoque os itens da venda cancelada
  (registro no Kardex como Retorno PDV) e apaga a pré-venda deste terminal.
- **Vendas / PDV — botão "Nova Venda (F1)"** ao lado do "Remover Item".
- **Orçamentos — Converter em Venda (F9)** deixa de acusar "PDV ocupado" depois que a venda foi cancelada com F1;
  a mensagem explica como liberar o PDV.
