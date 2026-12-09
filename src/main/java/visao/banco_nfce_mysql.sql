-- =====================================================================
-- NFC-e - ajustes no banco MySQL (rodar UMA vez)
-- =====================================================================

-- 1. Liga cada item da pre-venda ao pedido finalizado
ALTER TABLE pre_vendas
  ADD COLUMN ID_PEDIDO INT NULL,
  ADD INDEX idx_prevenda_pedido (ID_PEDIDO),
  ADD INDEX idx_prevenda_aberta (COD_CLIENTE, IP_TERMINAL, STATUS);

-- 2. Notas emitidas
CREATE TABLE notas_fiscais (
  ID_NOTA        INT AUTO_INCREMENT PRIMARY KEY,
  ID_PEDIDO      INT NULL,                         -- preenchido quando autorizada
  MODELO         CHAR(2)      NOT NULL DEFAULT '65',
  SERIE          INT          NOT NULL DEFAULT 1,
  NUMERO         INT          NOT NULL,
  STATUS         VARCHAR(20)  NOT NULL DEFAULT 'PENDENTE',
                 -- PENDENTE, AUTORIZADA, REJEITADA, SEM_RESPOSTA, VERIFICAR, DESCARTADA, CANCELADA, INUTILIZADA
  CHAVE          CHAR(44)     NULL,
  PROTOCOLO      VARCHAR(20)  NULL,
  CPF_CNPJ_DEST  VARCHAR(14)  NULL,
  MOTIVO         VARCHAR(500) NULL,
  CAMINHO_PDF    VARCHAR(300) NULL,
  DATA_EMISSAO   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_numeracao (MODELO, SERIE, NUMERO),
  INDEX idx_nota_pedido (ID_PEDIDO),
  INDEX idx_nota_status (STATUS)
);

-- 3. Controle da numeracao (trava com SELECT ... FOR UPDATE, seguro para varios caixas)
CREATE TABLE controle_numeracao (
  MODELO        CHAR(2) NOT NULL,
  SERIE         INT     NOT NULL,
  ULTIMO_NUMERO INT     NOT NULL,
  PRIMARY KEY (MODELO, SERIE)
);

-- ATENCAO: troque o 0 pelo ULTIMO numero de NFC-e ja emitido por este CNPJ nesta serie
-- (se o CNPJ ja emitia pelo sistema antigo, e o maior numero usado la).
INSERT INTO controle_numeracao (MODELO, SERIE, ULTIMO_NUMERO) VALUES ('65', 1, 0);

-- =====================================================================
-- CONSULTAS UTEIS
-- =====================================================================

-- Numeros que precisam ser INUTILIZADOS (reservados e nunca autorizados)
-- SELECT NUMERO, STATUS, MOTIVO, DATA_EMISSAO FROM notas_fiscais
--  WHERE MODELO='65' AND STATUS IN ('REJEITADA','DESCARTADA','PENDENTE') ORDER BY NUMERO;

-- Notas a conferir no painel da BrasilNFe (ficaram sem resposta)
-- SELECT * FROM notas_fiscais WHERE STATUS IN ('SEM_RESPOSTA','VERIFICAR');

-- Itens de um pedido com a nota
-- SELECT pv.*, nf.NUMERO, nf.CHAVE FROM pre_vendas pv
--   JOIN notas_fiscais nf ON nf.ID_PEDIDO = pv.ID_PEDIDO WHERE pv.ID_PEDIDO = ?;
