# Revisão da especificação — Controle de Patrimônio e Logística (Chopp Kremer)

Data: 13/11/2026 · Situação: revisão, nenhum código escrito ainda.

## 1. Resumo

A especificação descreve bem o caminho "feliz" (pedido → portaria → esteira → faturamento → saída → loja → cliente), mas
deixa de fora três coisas que mudam o modelo de dados inteiro:

1. **O chopp (produto) e o barril (patrimônio) estão misturados.** O pedido diz "1 barril 50L Pilsen", mas a tabela
   `equipamentos` não tem sabor/produto, nem se o barril está cheio ou vazio. A NF-e vende o chopp e manda o barril em
   comodato; são duas coisas diferentes e precisam de tabelas diferentes.
2. **O ciclo do barril só tem ida.** Não existe o caminho de volta (cliente → loja → fábrica vazio → lavagem → envase).
   Sem isso o estoque da fábrica nunca "recebe" barril de volta e o comodato nunca encerra.
3. **A sincronização nuvem ↔ MariaDB local** não está definida, e é a parte mais difícil e arriscada do sistema.

**Foco do sistema (decidido em 13/11): o controle do barril** — saber onde está cada barril, com quem, cheio ou
vazio, e em que comodato. Cilindro e chopeira seguem o mesmo mecanismo; marketing, PDV e mapa são complementares e
não devem atrasar o núcleo do barril.

Abaixo: problemas encontrados, modelo de dados revisado e as perguntas que você precisa responder antes de implementar.

---

## 2. Problemas no fluxo

| # | Ponto da especificação | Problema | Sugestão |
|---|---|---|---|
| F1 | Esteira: "quantidade maior → devolução ou empréstimo?" | Na **saída** da fábrica, barril a mais não pode ser devolução (devolução é algo que **entra**). Parece que o caminhão chega com vazios e sai com cheios, mas isso não está escrito. | Separar a esteira em dois sentidos: **ENTRADA** (vazios voltando = devolução) e **SAÍDA** (cheios indo = pedido; excedente = comodato extra ou erro). |
| F2 | Pedido em material × controle por recipiente | **Decidido (13/11):** o cliente pede **material** (ex.: 50 litros de chopp Pilsen, 2,5 de gás); o patrimônio controlado é o **recipiente** (1 barril de 50 L guarda os 50 L; 1 cilindro guarda os 2,5 de gás). **Chopeira** é controlada por unidade e o pedido também é por unidade. | Pedido tem **produto + quantidade + unidade** (L, kg, UN). Na esteira cada recipiente lido soma a **capacidade** dele no item do produto: 1 barril de 50 L lido = 50 L atendidos. A comparação é **material pedido × material lido por produto**; o extrato e o comodato continuam por **recipiente** (cada etiqueta). Ver regras abaixo da tabela. |
| F3 | Leitura na esteira | Não trata: etiqueta lida duas vezes, etiqueta desconhecida, barril que consta em comodato com outro cliente, barril em manutenção/baixado. | Cada leitura passa por validação e gera alerta próprio; leitura duplicada é ignorada com aviso. |
| F4 | "Quantidade menor → alerta de divergência" | Não diz o que acontece depois: fatura parcial? espera completar? cancela item? | Definir: o operador escolhe **faturar parcial** (reduz o pedido, com motivo) ou **aguardar**. |
| F5 | Portaria ↔ pedido | **Decidido (13/11):** a portaria **não tem acesso a pedido**. Ela só registra que o cliente/loja chegou à fábrica (veículo, motorista) e controla o fluxo. O texto original ("cruza com os pedidos da nuvem") não vale mais. | A portaria abre um **movimento** (quem está na fábrica). Quem liga esse movimento ao(s) pedido(s) é a **esteira/faturamento**, que vê os clientes presentes e escolhe o pedido. Um caminhão pode levar vários pedidos: tabela `movimento_pedidos` (N:N), preenchida pela esteira. |
| F6 | Portaria: quem é o veículo | "Identifica o veículo (cliente/loja)" — pode ser caminhão próprio da fábrica, da loja, do cliente ou terceirizado. | Cadastro de **veículos** e **motoristas**, com o "dono" do veículo, e o movimento grava **qual cliente/loja** está sendo atendido. |
| F7 | Saída liberada pelo faturamento | **Decidido (13/11):** o veículo **só sai quando o faturamento liberar**. A portaria vê apenas AGUARDANDO (vermelho/amarelo) ou LIBERADO (verde) e clica SAÍDA. Em aberto: se a NF-e for rejeitada pela SEFAZ, o faturamento não libera. | A liberação é um ato do **faturamento** (usuário e hora registrados), só possível com NF-e **autorizada** (ou em contingência). O botão SAÍDA fica bloqueado até lá. |
| F8 | Loja "associa a etiqueta ao local físico" | Não diz se é lida de novo na loja (conferência de recebimento) ou se basta a saída da fábrica. | Recomendo **conferência de recebimento** na loja (leitura); divergência gera alerta para a fábrica. |
| F9 | Android: "dá baixa na ficha do cliente" | "Baixa" é ambíguo: é a **entrega** do barril ao cliente ou o **recolhimento** do vazio? | Duas ações no app: **ENTREGAR** e **RECOLHER**; ambas gravam GPS. |
| F10 | Android "sincroniza em tempo real" | Choperia muitas vezes não tem sinal. | App grava localmente e envia quando houver rede (fila); a hora registrada é a da leitura, não a do envio. |
| F11 | Comodato automático | Não diz como encerra, nem se há prazo, multa por perda ou caução. | Comodato tem `data_fim` prevista, encerra na devolução do último item; barril não devolvido no prazo gera alerta. |
| F12 | Chopeira e cilindro | O pedido só fala de barris. Chopeira e cilindro também saem em comodato? Pelo mesmo fluxo? | Pedido aceita os três: chopp (L), gás (kg) e chopeira (UN); cilindro de CO₂ pode ser de **terceiro** (fornecedor de gás). |

### Regras do pedido em material (decidido em 13/11)

| Pedido do cliente | O que a esteira lê | O que vai para a NF-e | O que vai para o patrimônio/comodato |
|---|---|---|---|
| 50 L de chopp Pilsen | 1 barril de 50 L (ou, se permitido, 1×30 L + 1×20 L) | **venda** de 50 L de chopp Pilsen | **remessa em comodato** do(s) barril(is) lido(s), por etiqueta |
| 2,5 de gás CO₂ | 1 cilindro de 2,5 | **venda** de 2,5 de gás | **remessa em comodato** do cilindro (ou troca do vazio) |
| 1 chopeira | 1 chopeira | — (se não for vendida) | **remessa em comodato** da chopeira |
| 20 camisetas, 100 copos, 10 bonés, chaveiros (marketing) | **nada** (hoje não controlado): o operador confere a quantidade | **decidido (13/11):** pode ser **venda** ou **brinde**, escolhido no item do pedido (CFOP/tributação do brinde a confirmar com o contador) | não vira patrimônio; só baixa o **saldo** do estoque |
| o mesmo item de marketing **depois de marcado como controlado** | cada unidade pela etiqueta | idem | cada unidade vira patrimônio, com extrato e comodato |

- **Itens de marketing (decidido em 13/11):** entram no cadastro e no pedido desde já, mas **sem controle por unidade**.
  No cadastro de produto existe a mesma opção do NewSystem, **"Controlar por unidade"**; se um dia algum desses itens
  passar a ser controlado, basta ligar a opção e etiquetar as unidades existentes. Nada no banco precisa mudar.

- Cada recipiente (que também é um produto, com "Controlar por unidade" ligado) tem uma **capacidade** (barril 5/10/15/20/30/50 L; cilindro em kg). A capacidade lida é somada no item.
- **Sobra** = material lido maior que o pedido (ex.: pediu 50 L e leu 2 barris de 50 L). **Falta** = menor. É aqui que entram os pop-ups de devolução/comodato extra/faturar parcial.
- Barril precisa estar **cheio com o mesmo produto** do item (barril de Escuro lido num pedido só de Pilsen = divergência "produto errado").
- Equipamento é **um recipiente só**: o barril não sabe que "é um pedido de 50 L"; ele só tem tipo (capacidade), conteúdo atual (produto + lote) e local.

---

## 3. Problemas no modelo de dados

| # | Tabela / campo | Problema |
|---|---|---|
| D1 | `pedido_itens.tipo_equipamento` | É VARCHAR, enquanto `equipamentos.tipo` é ENUM — pode gravar valor inválido. E, pela regra decidida em 13/11, o item do pedido nem é um equipamento: é **produto + quantidade** (L/kg/UN). Recipientes, chopeiras e itens de marketing ficam todos no **mesmo cadastro de produtos**, com a flag "Controlar por unidade" (como no NewSystem) e a capacidade quando for recipiente; o item do pedido pode indicar só um tamanho **preferido**. |
| D2 | Todas | **Faltam chaves estrangeiras** (FK). Sem elas o banco aceita pedido de loja inexistente, comodato de equipamento inexistente etc. |
| D3 | `equipamentos.local_atual_id` | Não diz se o id é de loja, cliente, fábrica ou caminhão. Mesmo problema em `extrato.origem_id` / `destino_id`. Solução: tabela única **`locais`** (fábrica, loja, cliente, veículo, manutenção). |
| D4 | Faltam tabelas | **lojas/unidades**, **veículos**, **motoristas**, **produtos** (Pilsen, Escuro…), **documentos de devolução**, **leituras da esteira**, **usuários**, **notas fiscais**, **divergências**. |
| D5 | `'RETORNO_FÁBRICA'` | ENUM com acento — causa problema de encoding entre Java, MariaDB, Android e JSON. Usar só ASCII: `RETORNO_FABRICA`. |
| D6 | `comodatos.status` | Só tem `'ATIVO'`. Faltam `ENCERRADO`, `CANCELADO`, `INADIMPLENTE` (não devolvido no prazo). |
| D7 | `comodatos` | Um registro por equipamento: um cliente com 10 barris terá 10 "contratos". Melhor **contrato** (cabeçalho, número, documento assinado) + **itens**. |
| D8 | `equipamentos.status` | Falta cheio/vazio e as etapas de volta: `EM_CLIENTE`, `VAZIO_RETORNANDO`, `LAVAGEM`, `EXTRAVIADO`. Sugiro separar **onde está** (`local_id`) de **situação** (`status`) e de **conteúdo** (cheio/vazio + produto + lote). |
| D9 | `equipamentos.propriedade` | `COMPRADO_LOJA` não cobre barril **alugado** pela loja (citado na tela do PDV) nem cilindro de **terceiro**. |
| D10 | `extrato_equipamentos.tipo_movimento` | Faltam: `RECEBIMENTO_LOJA`, `RECOLHA_CLIENTE`, `TRANSFERENCIA_LOJAS`, `ENVIO_MANUTENCAO`, `ENVASE`, `BAIXA`, `AJUSTE_INVENTARIO`. Falta também **quem** fez (usuário), **de qual dispositivo** e o **documento** de origem (pedido, NF-e, comodato). |
| D11 | `clientes_choperias` | Falta vínculo com a **loja** que atende o cliente, telefone, IE, status (ativo/bloqueado) — e o cliente pode ter várias choperias/endereços. |
| D12 | IDs | Com MariaDB em cada unidade + nuvem, `AUTO_INCREMENT` gera ids repetidos entre unidades. Precisa de **UUID** (ou id composto unidade+sequência). |
| D13 | Datas | Sem campo `atualizado_em` não dá para sincronizar ("o que mudou desde a última vez?"). |

---

## 4. Modelo de dados revisado (proposta)

MariaDB 10.6+, `utf8mb4`, InnoDB. IDs `CHAR(36)` UUID para tudo que sincroniza. Só ASCII em ENUMs.
(É a estrutura proposta; nomes e colunas podem ser ajustados depois das suas respostas na seção 7.)

```sql
-- ===== Cadastros =====
CREATE TABLE unidades (               -- fábrica e lojas (quem tem MariaDB local)
  id CHAR(36) PRIMARY KEY,
  tipo ENUM('FABRICA','LOJA') NOT NULL,
  nome VARCHAR(100) NOT NULL,
  cnpj VARCHAR(14) NOT NULL UNIQUE,
  cidade VARCHAR(60), estado CHAR(2),
  ativo BOOLEAN NOT NULL DEFAULT TRUE,
  atualizado_em DATETIME(3) NOT NULL
);

CREATE TABLE clientes (
  id CHAR(36) PRIMARY KEY,
  unidade_id CHAR(36) NOT NULL,       -- loja que atende o cliente
  nome VARCHAR(120) NOT NULL,
  cnpj_cpf VARCHAR(14) NOT NULL,
  ie VARCHAR(20), telefone VARCHAR(20),
  situacao ENUM('ATIVO','BLOQUEADO','INATIVO') NOT NULL DEFAULT 'ATIVO',
  atualizado_em DATETIME(3) NOT NULL,
  UNIQUE (cnpj_cpf),
  FOREIGN KEY (unidade_id) REFERENCES unidades(id)
);

CREATE TABLE locais (                 -- resolve o "local_atual_id" ambíguo
  id CHAR(36) PRIMARY KEY,
  tipo ENUM('UNIDADE','CLIENTE','VEICULO','MANUTENCAO','TERCEIRO') NOT NULL,
  unidade_id CHAR(36) NULL,
  cliente_id CHAR(36) NULL,           -- uma choperia/endereço do cliente
  veiculo_id CHAR(36) NULL,
  descricao VARCHAR(120) NOT NULL,    -- "Fábrica Vinhedo", "Loja Centro", "Choperia do João - Rua X"
  -- Endereço completo (obrigatório p/ UNIDADE e CLIENTE): é o que vira pino no mapa
  cep CHAR(8), logradouro VARCHAR(120), numero VARCHAR(10), complemento VARCHAR(60),
  bairro VARCHAR(60), cidade VARCHAR(60), estado CHAR(2), codigo_ibge CHAR(7),
  latitude DECIMAL(10,8), longitude DECIMAL(11,8),
  geo_origem ENUM('PENDENTE','GEOCODIFICADO','AJUSTADO_MANUAL','GPS_APP') NOT NULL DEFAULT 'PENDENTE',
  geo_atualizado_em DATETIME NULL,
  atualizado_em DATETIME(3) NOT NULL,
  FOREIGN KEY (unidade_id) REFERENCES unidades(id),
  FOREIGN KEY (cliente_id) REFERENCES clientes(id)
  -- CHECK: exatamente um de unidade_id/cliente_id/veiculo_id preenchido conforme o tipo
);

-- Um cadastro só de produtos, igual ao NewSystem: tudo que pode entrar num pedido
-- (chopp, gás, barril, cilindro, chopeira, camiseta, chaveiro, copo, boné...).
-- A flag controla_unidades é o mesmo "Controlar por unidade" do cadastro de produto do NewSystem
-- (produto_complemento.controla_unidades): ligada, cada unidade física ganha etiqueta e vira
-- patrimônio em `equipamentos`; desligada, o produto só tem saldo por quantidade.
CREATE TABLE produtos (
  id CHAR(36) PRIMARY KEY,
  codigo VARCHAR(20) NOT NULL UNIQUE,
  nome VARCHAR(80) NOT NULL,          -- Chopp Pilsen, Gás CO2, Barril 50 L, Chopeira 1 via, Camiseta Kremer G...
  categoria ENUM('CHOPP','GAS','BARRIL','CILINDRO','CHOPEIRA','MARKETING','OUTRO') NOT NULL,
  unidade ENUM('L','KG','UN') NOT NULL,           -- chopp em L, gás em kg, o resto em UN
  controla_unidades BOOLEAN NOT NULL DEFAULT FALSE, -- barril/cilindro/chopeira: sim; marketing: não (pode ligar depois)
  capacidade DECIMAL(6,2) NULL,       -- só recipientes: Barril 50 L = 50.00 (L); Cilindro = 2.50 (kg)
  unidade_capacidade ENUM('L','KG') NULL,
  categoria_recipiente ENUM('BARRIL','CILINDRO') NULL, -- só CHOPP/GAS: em que recipiente o material sai
  ncm VARCHAR(8) NOT NULL,
  ativo BOOLEAN NOT NULL DEFAULT TRUE,
  atualizado_em DATETIME(3) NOT NULL
);

CREATE TABLE estoque_saldos (         -- produtos NÃO controlados (marketing, chopp a granel...): só quantidade
  unidade_id CHAR(36) NOT NULL,
  produto_id CHAR(36) NOT NULL,
  quantidade DECIMAL(10,2) NOT NULL DEFAULT 0,
  atualizado_em DATETIME(3) NOT NULL,
  PRIMARY KEY (unidade_id, produto_id),
  FOREIGN KEY (unidade_id) REFERENCES unidades(id),
  FOREIGN KEY (produto_id) REFERENCES produtos(id)
);
-- Produto controlado: o saldo é a contagem de `equipamentos` (como no NewSystem, o campo de saldo
-- fica só leitura). Ao ligar controla_unidades num produto que já tem saldo, o sistema pede o
-- cadastro/etiquetagem das unidades existentes (inventário inicial).

CREATE TABLE equipamentos (
  id CHAR(36) PRIMARY KEY,
  etiqueta_codigo VARCHAR(40) NOT NULL UNIQUE,   -- RFID ou código de barras
  produto_id CHAR(36) NOT NULL,                  -- o que ele É (Barril 50 L, Chopeira...): produto com controla_unidades = TRUE
  propriedade ENUM('FABRICA','LOJA_PROPRIO','LOJA_ALUGADO','TERCEIRO') NOT NULL,
  dono_unidade_id CHAR(36) NULL,                 -- quando é da loja
  local_id CHAR(36) NOT NULL,                    -- onde está agora
  status ENUM('DISPONIVEL','RESERVADO','EM_TRANSITO','EM_CLIENTE',
              'AGUARDANDO_LAVAGEM','MANUTENCAO','EXTRAVIADO','BAIXADO') NOT NULL,
  cheio BOOLEAN NOT NULL DEFAULT FALSE,
  conteudo_produto_id CHAR(36) NULL,             -- o que ele GUARDA (Chopp Pilsen, Gás CO2); só quando cheio
  lote VARCHAR(30) NULL,
  data_cadastro DATETIME NOT NULL,
  atualizado_em DATETIME(3) NOT NULL,
  FOREIGN KEY (produto_id) REFERENCES produtos(id),
  FOREIGN KEY (local_id) REFERENCES locais(id),
  FOREIGN KEY (conteudo_produto_id) REFERENCES produtos(id)
);

CREATE TABLE veiculos (
  id CHAR(36) PRIMARY KEY,
  placa VARCHAR(7) NOT NULL UNIQUE,
  dono ENUM('FABRICA','LOJA','CLIENTE','TERCEIRO') NOT NULL,
  unidade_id CHAR(36) NULL, cliente_id CHAR(36) NULL,
  atualizado_em DATETIME(3) NOT NULL
);

CREATE TABLE motoristas (
  id CHAR(36) PRIMARY KEY,
  nome VARCHAR(100) NOT NULL,
  documento VARCHAR(20) NOT NULL,     -- RG/CNH (dado pessoal: ver LGPD na seção 6)
  atualizado_em DATETIME(3) NOT NULL
);

-- ===== Pedido =====
CREATE TABLE pedidos (
  id CHAR(36) PRIMARY KEY,
  numero INT NOT NULL,                -- número amigável por unidade
  unidade_origem_id CHAR(36) NOT NULL,
  cliente_destino_id CHAR(36) NULL,   -- NULL = reposição de estoque da loja
  status ENUM('CRIADO','ENVIADO','EM_ESTEIRA','DIVERGENTE',   -- sem NA_PORTARIA: a portaria não mexe em pedido
              'AGUARDANDO_SEFAZ','FATURADO','SAIU_FABRICA','RECEBIDO_LOJA',
              'ENTREGUE','CANCELADO') NOT NULL,
  data_pedido DATETIME NOT NULL,
  atualizado_em DATETIME(3) NOT NULL,
  UNIQUE (unidade_origem_id, numero),
  FOREIGN KEY (unidade_origem_id) REFERENCES unidades(id),
  FOREIGN KEY (cliente_destino_id) REFERENCES clientes(id)
);

CREATE TABLE pedido_itens (           -- 50 L de Pilsen, 2,5 kg de gás, 1 chopeira, 20 camisetas, 100 copos
  id CHAR(36) PRIMARY KEY,
  pedido_id CHAR(36) NOT NULL,
  produto_id CHAR(36) NOT NULL,
  quantidade_pedida DECIMAL(8,2) NOT NULL,        -- na unidade do produto (L, kg, UN)
  quantidade_atendida DECIMAL(8,2) NOT NULL DEFAULT 0,
     -- chopp/gás: soma da capacidade dos recipientes lidos na esteira
     -- controlado (chopeira, ou marketing depois de ativado): nº de etiquetas lidas
     -- não controlado (marketing hoje): quantidade digitada/conferida pelo operador, baixa em estoque_saldos
  recipiente_preferido_id CHAR(36) NULL,          -- opcional: ex. "Barril 50 L"
  natureza ENUM('VENDA','BRINDE','COMODATO') NOT NULL DEFAULT 'VENDA', -- marketing pode ser venda ou brinde
  FOREIGN KEY (pedido_id) REFERENCES pedidos(id),
  FOREIGN KEY (produto_id) REFERENCES produtos(id),
  FOREIGN KEY (recipiente_preferido_id) REFERENCES produtos(id)
);

-- ===== Portaria e esteira =====
-- A portaria NÃO vê pedidos: só registra quem chegou e dá a saída depois que o faturamento liberar.
CREATE TABLE portaria_movimentos (
  id CHAR(36) PRIMARY KEY,
  unidade_id CHAR(36) NOT NULL,       -- normalmente a fábrica
  veiculo_id CHAR(36) NOT NULL,
  motorista_id CHAR(36) NOT NULL,
  cliente_id CHAR(36) NULL,           -- quem está na fábrica: um cliente...
  unidade_visitante_id CHAR(36) NULL, -- ...ou uma loja
  data_entrada DATETIME NOT NULL,
  status ENUM('NA_FABRICA','LIBERADO_SAIDA','SAIU','CANCELADO') NOT NULL,
  -- esteira/faturamento podem ter etapas internas; a portaria só enxerga NA_FABRICA x LIBERADO_SAIDA
  liberado_em DATETIME NULL,
  usuario_liberacao_id CHAR(36) NULL, -- usuário do FATURAMENTO que liberou
  data_saida DATETIME NULL,           -- só aceita se status = LIBERADO_SAIDA
  usuario_entrada_id CHAR(36) NOT NULL, usuario_saida_id CHAR(36) NULL,
  atualizado_em DATETIME(3) NOT NULL,
  FOREIGN KEY (veiculo_id) REFERENCES veiculos(id),
  FOREIGN KEY (motorista_id) REFERENCES motoristas(id),
  FOREIGN KEY (cliente_id) REFERENCES clientes(id),
  FOREIGN KEY (unidade_visitante_id) REFERENCES unidades(id)
);

CREATE TABLE movimento_pedidos (      -- um caminhão, vários pedidos; preenchida pela ESTEIRA/FATURAMENTO, nunca pela portaria
  movimento_id CHAR(36) NOT NULL,
  pedido_id CHAR(36) NOT NULL,
  PRIMARY KEY (movimento_id, pedido_id),
  FOREIGN KEY (movimento_id) REFERENCES portaria_movimentos(id),
  FOREIGN KEY (pedido_id) REFERENCES pedidos(id)
);

CREATE TABLE esteira_leituras (
  id CHAR(36) PRIMARY KEY,
  movimento_id CHAR(36) NOT NULL,
  sentido ENUM('ENTRADA','SAIDA') NOT NULL,     -- vazios chegando / cheios saindo
  equipamento_id CHAR(36) NULL,                  -- NULL se etiqueta desconhecida
  etiqueta_lida VARCHAR(40) NOT NULL,
  pedido_item_id CHAR(36) NULL,                  -- a qual linha do pedido foi casada
  resultado ENUM('OK','EXCEDENTE','DUPLICADA','DESCONHECIDA','BLOQUEADA') NOT NULL,
  lido_em DATETIME(3) NOT NULL,
  usuario_id CHAR(36) NOT NULL,
  FOREIGN KEY (movimento_id) REFERENCES portaria_movimentos(id),
  FOREIGN KEY (equipamento_id) REFERENCES equipamentos(id)
);

CREATE TABLE divergencias (           -- base do relatório de auditoria
  id CHAR(36) PRIMARY KEY,
  movimento_id CHAR(36) NOT NULL,
  pedido_id CHAR(36) NULL,
  tipo ENUM('SOBRA','FALTA','PRODUTO_ERRADO','RECIPIENTE_VAZIO','ETIQUETA_DESCONHECIDA','EQUIP_BLOQUEADO') NOT NULL,
  quantidade DECIMAL(8,2) NOT NULL,   -- em material (L/kg/UN), ex.: sobra de 50 L
  recipientes SMALLINT NOT NULL,      -- quantos recipientes isso representa, ex.: 1 barril
  decisao ENUM('PENDENTE','DEVOLUCAO','COMODATO','FATURAR_PARCIAL','RETIRADO','AGUARDAR') NOT NULL,
  documento_id CHAR(36) NULL,         -- devolução ou comodato gerado
  usuario_id CHAR(36) NULL, decidido_em DATETIME NULL,
  observacao VARCHAR(255)
);

-- ===== Documentos =====
CREATE TABLE comodatos (              -- contrato (cabeçalho)
  id CHAR(36) PRIMARY KEY,
  numero INT NOT NULL UNIQUE,
  cliente_id CHAR(36) NOT NULL,
  pedido_id CHAR(36) NULL,
  nfe_remessa_id CHAR(36) NULL,
  data_inicio DATE NOT NULL,
  data_fim_prevista DATE NULL,
  data_encerramento DATE NULL,
  status ENUM('ATIVO','ENCERRADO','CANCELADO','INADIMPLENTE') NOT NULL,
  FOREIGN KEY (cliente_id) REFERENCES clientes(id)
);

CREATE TABLE comodato_itens (
  comodato_id CHAR(36) NOT NULL,
  equipamento_id CHAR(36) NOT NULL,
  entregue_em DATETIME NULL,
  devolvido_em DATETIME NULL,
  PRIMARY KEY (comodato_id, equipamento_id),
  FOREIGN KEY (comodato_id) REFERENCES comodatos(id),
  FOREIGN KEY (equipamento_id) REFERENCES equipamentos(id)
);

CREATE TABLE devolucoes (             -- documento de devolução (faltava)
  id CHAR(36) PRIMARY KEY,
  numero INT NOT NULL UNIQUE,
  cliente_id CHAR(36) NULL, unidade_id CHAR(36) NULL,   -- quem devolveu
  movimento_id CHAR(36) NULL,
  nfe_retorno_id CHAR(36) NULL,
  data_devolucao DATETIME NOT NULL
);
CREATE TABLE devolucao_itens (
  devolucao_id CHAR(36) NOT NULL,
  equipamento_id CHAR(36) NOT NULL,
  comodato_id CHAR(36) NULL,          -- encerra o item do comodato
  avariado BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (devolucao_id, equipamento_id)
);

CREATE TABLE notas_fiscais (
  id CHAR(36) PRIMARY KEY,
  modelo ENUM('NFE','NFCE') NOT NULL,
  finalidade ENUM('VENDA','REMESSA_COMODATO','RETORNO_COMODATO','DEVOLUCAO') NOT NULL,
  unidade_id CHAR(36) NOT NULL,
  serie SMALLINT NOT NULL, numero INT NOT NULL,
  chave CHAR(44) NULL,
  status ENUM('DIGITADA','ENVIADA','AUTORIZADA','REJEITADA','CANCELADA','CONTINGENCIA') NOT NULL,
  pedido_id CHAR(36) NULL,
  xml MEDIUMTEXT NULL,
  UNIQUE (unidade_id, modelo, serie, numero)
);

-- ===== Extrato (histórico imutável: só INSERT, nunca UPDATE) =====
CREATE TABLE extrato_equipamentos (
  id CHAR(36) PRIMARY KEY,
  equipamento_id CHAR(36) NOT NULL,
  origem_local_id CHAR(36) NULL,
  destino_local_id CHAR(36) NOT NULL,
  tipo_movimento ENUM('ENVASE','SAIDA_FABRICA','RECEBIMENTO_LOJA','ENTREGA_CLIENTE',
                      'RECOLHA_CLIENTE','DEVOLUCAO_CLIENTE','TRANSFERENCIA_LOJAS',
                      'RETORNO_FABRICA','ENVIO_MANUTENCAO','BAIXA','AJUSTE_INVENTARIO') NOT NULL,
  documento_tipo ENUM('PEDIDO','COMODATO','DEVOLUCAO','NFE','AJUSTE') NULL,
  documento_id CHAR(36) NULL,
  ocorrido_em DATETIME(3) NOT NULL,   -- hora da leitura (pode ser offline)
  recebido_em DATETIME(3) NOT NULL,   -- hora que chegou na nuvem
  latitude DECIMAL(10,8), longitude DECIMAL(11,8), precisao_gps_m SMALLINT,
  usuario_id CHAR(36) NOT NULL,
  dispositivo_id VARCHAR(60) NOT NULL,
  FOREIGN KEY (equipamento_id) REFERENCES equipamentos(id),
  FOREIGN KEY (destino_local_id) REFERENCES locais(id)
);

-- ===== Segurança =====
CREATE TABLE usuarios (
  id CHAR(36) PRIMARY KEY,
  unidade_id CHAR(36) NOT NULL,
  login VARCHAR(40) NOT NULL UNIQUE,
  senha_hash VARCHAR(100) NOT NULL,
  perfil ENUM('ADMIN','PORTARIA','ESTEIRA','FATURAMENTO','LOJA','ENTREGADOR') NOT NULL,
  ativo BOOLEAN NOT NULL DEFAULT TRUE
);

-- ===== Sincronização =====
CREATE TABLE sync_saida (             -- "caixa de saída" de cada unidade/app
  seq BIGINT AUTO_INCREMENT PRIMARY KEY,
  entidade VARCHAR(40) NOT NULL,
  entidade_id CHAR(36) NOT NULL,
  operacao ENUM('INSERT','UPDATE') NOT NULL,
  payload JSON NOT NULL,
  criado_em DATETIME(3) NOT NULL,
  enviado_em DATETIME(3) NULL
);
```

**Regra principal:** `equipamentos.local_id/status` é só o "retrato atual"; a verdade é o `extrato_equipamentos`
(append-only). Se houver dúvida/conflito, o retrato é recalculado a partir do extrato.

---

## 4.1 Endereço e localização para o mapa (pedido em 13/11)

Tudo que aparece no mapa tem endereço completo **e** latitude/longitude:

| O quê | De onde vem a posição |
|---|---|
| Fábrica e lojas | endereço do cadastro da unidade (`locais` tipo UNIDADE) |
| Cliente / choperia | endereço de cada choperia do cliente (um cliente pode ter várias; cada uma é um `local`) |
| Barril, cilindro, chopeira no cliente | GPS da **última leitura** no app Android (extrato); se não houver, a posição da choperia onde ele está |
| Equipamento em trânsito | último ponto conhecido (saída da fábrica/loja); sem rastreio do caminhão nesta versão |

Como a latitude/longitude é preenchida:
1. **Ao salvar o endereço**, o sistema busca o CEP (preenche rua, bairro, cidade, código IBGE) e converte o endereço
   em latitude/longitude (geocodificação). Fica `GEOCODIFICADO`.
2. Na tela de cadastro, um **mini-mapa com o pino** permite arrastar para o ponto exato (`AJUSTADO_MANUAL`) — útil em
   zona rural ou endereço que a geocodificação erra.
3. Na **primeira entrega pelo app**, se o GPS do celular estiver a mais de ~200 m do pino cadastrado, o app pergunta se
   quer atualizar a posição da choperia (`GPS_APP`).
4. Endereço sem coordenada fica `PENDENTE` e aparece numa lista "clientes sem localização" para corrigir.

**Decidido (13/11): solução gratuita.** Mapa com Leaflet + OpenStreetMap; geocodificação com Nominatim (OpenStreetMap,
limite de ~1 consulta por segundo, suficiente para cadastro) e CEP pelo ViaCEP. Sem Google Maps.

## 5. Sincronização nuvem ↔ unidades (não estava definida)

Proposta para discutir:

- **Nuvem é a fonte da verdade.** Cada unidade e cada celular trabalham offline e enviam eventos para a nuvem pela
  tabela `sync_saida`; a nuvem devolve as mudanças das outras unidades ("o que mudou desde `atualizado_em` X").
- **Dono de cada registro** (evita conflito em vez de resolver depois):
  - pedido: a loja edita até `ENVIADO`; depois só a fábrica muda o status;
  - portaria, esteira, divergência, NF-e da fábrica: só a fábrica;
  - cadastro de cliente: a loja dona do cliente;
  - movimento de equipamento: qualquer um **insere** evento no extrato, ninguém altera.
- **Conflito real** (o mesmo barril lido em dois lugares ao mesmo tempo): os dois eventos ficam no extrato, a posição
  atual segue o `ocorrido_em` mais recente e gera-se um **alerta de inconsistência** para auditoria.
- **Envio idempotente:** todo evento tem UUID; reenviar o mesmo evento não duplica.
- **Pergunta em aberto:** as lojas precisam mesmo de MariaDB local? Se a loja tiver internet razoável, ela pode usar
  a nuvem direto e só o **PDV** (que já é o VendaNF) e a **fábrica** (portaria/esteira, que não podem parar) ficam com
  banco local. Isso reduz muito a complexidade.

## 6. Fiscal, legal e infraestrutura

- **NF-e de comodato:** a saída do barril em comodato é uma NF-e de **remessa** (CFOP 5.908/6.908) separada da venda do
  chopp (CFOP de venda), e a volta é **retorno** (5.909/6.909). Confirmar com o contador da Kremer — inclusive se o
  chopp é vendido pela fábrica direto ao cliente ou pela loja.
- **Provedor de NF-e:** definir se reaproveita o motor de NF-e/NFC-e que já existe no NewSystem/VendaNF (certificado
  A1 `.pfx` por CNPJ) ou se usa um serviço terceiro. Cada unidade (fábrica e cada loja) emite com o próprio CNPJ e
  certificado.
- **LGPD:** foto/OCR de RG e placa são dados pessoais. Definir finalidade, quem acessa e prazo de guarda; não guardar a
  imagem do documento se não for necessário.
- **OCR de placa e RG:** definir câmera e serviço (local, ex. OpenALPR/Tesseract, ou em nuvem). Recomendo começar com
  digitação + leitor de código de barras da CNH, e deixar OCR para uma fase posterior.
- **Leitor RFID na esteira:** definir hardware (leitor fixo UHF? portal?) e como ele entrega a leitura (teclado
  emulado, serial, rede). Isso muda a tela da esteira.
- **Mapa de ativos:** decidido usar o gratuito (Leaflet + OpenStreetMap), ver seção 4.1.
- **Front web:** recomendo **Thymeleaf** (mesma linguagem, sem segundo projeto de front), exceto se a tela da esteira
  precisar de atualização em tempo real muito fluida — aí só essa tela usa JavaScript/WebSocket.

## 7. Perguntas para você responder

1. O caminhão que busca o pedido também traz os barris **vazios** de volta? (define a esteira de ENTRADA)
2. Quem vende o chopp ao cliente final: a **fábrica** ou a **loja**? Quem emite a NF-e de comodato?
3. O PDV das lojas é o **VendaNF atual** (integrado por API) ou um módulo novo dentro deste sistema?
4. As lojas precisam funcionar **sem internet**? (decide se loja tem MariaDB local)
5. Chopeira e cilindro de CO₂ seguem o mesmo fluxo de pedido/esteira? Cilindro é da fábrica ou do fornecedor de gás?
6. Comodato tem prazo, caução ou multa por barril não devolvido/avariado?
7. Qual leitor de etiqueta vai ser usado: RFID UHF, código de barras, QR, ou mais de um?
8. Quantas lojas, quantos barris e quantos clientes, aproximadamente? (dimensiona servidor e sincronização)
9. Onde fica a "nuvem": na VM Oracle que você já usa ou em outro servidor?
10. O "2,5" do gás é em **kg**? Quais tamanhos de cilindro existem?
11. Pedido de 50 L pode ser atendido com **barris menores** (ex.: 30 L + 20 L), ou o tamanho do barril é fixo pelo pedido? E pedido "quebrado" (ex.: 40 L) é permitido?
12. O gás vai num cilindro **cheio trocado pelo vazio** do cliente (troca) ou o cilindro fica com o cliente e é recarregado?
13. A chopeira é sempre comodato ou pode ser **vendida** também?
14. ~~Marketing é venda ou brinde?~~ **Respondido:** os dois, escolhido no item do pedido.
15. ~~Mapa gratuito ou Google?~~ **Respondido:** gratuito (OpenStreetMap).

## 8. Próximo passo sugerido

> **Plano em fases montado em 13/11:** ver [PLANO-FASES.md](PLANO-FASES.md).

Com as respostas acima eu fecho o modelo de dados e monto o **plano em fases**, com o **ciclo do barril** primeiro
(cadastro e etiqueta → esteira → comodato → entrega/recolha no app → volta à fábrica). A ordem que parece natural:
cadastros + equipamentos + extrato → pedidos → portaria → esteira (com divergências) → faturamento/comodato →
recebimento na loja → app Android → relatórios e mapa → sincronização multiunidade.
