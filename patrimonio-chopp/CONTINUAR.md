# Como continuar este projeto (em qualquer computador)

Última atualização: 13/11/2026 — parado no **começo da Fase 0**.

Documentos desta pasta, nesta ordem:
1. [REVISAO-ESPECIFICACAO.md](REVISAO-ESPECIFICACAO.md) — revisão da especificação, decisões tomadas e modelo de dados.
2. [PLANO-FASES.md](PLANO-FASES.md) — plano em fases (0 a 10) e premissas P1–P9.
3. Este arquivo — onde parou e o que fazer a seguir.

---

## 1. Preparar o computador (uma vez só)

1. **Esperar o OneDrive terminar de sincronizar** a pasta `patrimonio-chopp` (ícone verde nos arquivos).
2. **Java 17 ou mais novo** — instalar o Eclipse Temurin 17 (adoptium.net) ou usar o JDK do IntelliJ.
   Conferir num terminal: `java -version` (precisa mostrar 17 ou mais).
3. **MariaDB 11.4 LTS** (mariadb.org/download, instalador .msi para Windows):
   - porta **3307** se o computador já tiver MySQL na 3306; senão pode ser 3306 (aí ajuste a URL no passo 5);
   - anotar a senha do `root` definida na instalação.
4. **Criar o banco e o usuário** (no "MySQL Client (MariaDB)" ou HeidiSQL, que vem junto com o MariaDB):
   ```sql
   CREATE DATABASE patrimonio_chopp CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'patrimonio'@'localhost' IDENTIFIED BY 'escolha-uma-senha';
   GRANT ALL PRIVILEGES ON patrimonio_chopp.* TO 'patrimonio'@'localhost';
   ```
5. **Configuração local:** copiar `config-local.properties.exemplo` para `config-local.properties` e colocar a senha
   escolhida. (Cada computador tem o seu; o banco **não** vai pelo OneDrive.)

## 2. Continuar com o Claude

O Claude **não leva a conversa** de um computador para o outro; o que leva o contexto são estes arquivos.
No computador de casa:

1. Abrir o Claude (aba Code) com a pasta `...\ProjetoJintellige\br.com.newsystemSefaz\patrimonio-chopp`.
2. Pedir: **"Leia CONTINUAR.md, REVISAO-ESPECIFICACAO.md e PLANO-FASES.md e continue a Fase 0."**

Cuidado: **não editar nos dois computadores ao mesmo tempo** (o OneDrive cria cópias em conflito).
Feche o trabalho num antes de abrir no outro.

---

## 3. Onde parou (estado do código)

Já existe:
- `pom.xml` — Spring Boot 3.5.7, Java 17, web, Thymeleaf (+ extras Spring Security 6), JPA, Security, Validation,
  Flyway (core + mysql), driver MariaDB. **Ainda não foi compilado.**
- `src/main/java/br/com/patrimonio/PatrimonioApplication.java`
- `src/main/resources/application.properties` — porta 8085, MariaDB em `localhost:3307/patrimonio_chopp`,
  `ddl-auto=none` (estrutura só pelo Flyway), lê `config-local.properties` opcional.
- `config-local.properties.exemplo`, `.gitignore`.

## 4. O que falta na Fase 0 (desenho já decidido)

**Pacote:** `br.com.patrimonio` → `dominio`, `repositorio`, `web`, `config`.

**Banco (Flyway):**
- `db/migration/V1__cadastros.sql`: tabelas `unidades`, `clientes`, `locais` (endereço completo + latitude/longitude +
  `geo_origem`), `produtos` (com `controla_unidades`, capacidade), `estoque_saldos`, `usuarios`
  (com `nome`, `unidade_id` **NULL = acesso a todas as unidades**, `atualizado_em`). DDL conforme a seção 4 da revisão;
  InnoDB, utf8mb4, ids `CHAR(36)` UUID, ENUMs só em ASCII.
- `V2__produtos_iniciais.sql`: Barril 5/10/15/20/30/50 L (categoria BARRIL, controla_unidades = 1, capacidade em L),
  Chopeira (UN, controlada). NCM `00000000` = a preencher com o contador.

**Entidades:** classe base `EntidadeBase` (`id` String UUID gerado no `@PrePersist`, `atualizadoEm` no
`@PrePersist/@PreUpdate`). Enums como classes internas: `Unidade.Tipo`, `Local.Tipo`, `Local.GeoOrigem`,
`Cliente.Situacao`, `Produto.Categoria`, `Produto.Medida`, `Produto.CategoriaRecipiente`, `Usuario.Perfil`.
Na edição, **carregar do banco e copiar os campos** do formulário (não fazer merge direto do objeto do formulário).

**Segurança:** login por formulário (`/login`), BCrypt, usuários do banco, perfil vira `ROLE_<PERFIL>`.
`/unidades/**`, `/produtos/**`, `/usuarios/**` só ADMIN. Na 1ª subida, se não houver usuário, criar `admin` com
**senha aleatória mostrada só no log** (trocar depois na tela de usuários).

**Telas (Thymeleaf + Bootstrap 5 via CDN):**
- `fragmentos.html` (cabeçalho e menu), `login`, `index` (contadores).
- Unidades: lista e formulário (`UnidadeForm` = unidade + local com o endereço).
- Clientes: lista com busca; formulário (novo = cliente + 1ª choperia); na edição, tabela das choperias com
  "editar" e "nova choperia" (`/clientes/{id}/choperias/nova`, `/locais/{id}/editar`).
- Produtos: lista e formulário (categoria, unidade, "Controlar por unidade", capacidade, recipiente, NCM).
- Usuários: lista e formulário (login, nome, perfil, unidade, ativo, nova senha).
- Mapa: `/mapa` com Leaflet + OpenStreetMap, dados de `/api/mapa/locais` (JSON).
- Fragmento de endereço reutilizado nos formulários + `static/js/endereco.js`: ao sair do CEP busca no **ViaCEP**;
  botão "Localizar no mapa" chama o **Nominatim** (`geo_origem = GEOCODIFICADO`); mini-mapa com pino arrastável
  (`AJUSTADO_MANUAL`); sem coordenada = `PENDENTE`. Campos marcados com `data-end="cep"` etc. para o JS achar.

**Para rodar:** Maven Wrapper (`mvnw`) a gerar no projeto; `mvnw spring-boot:run` com Java 17 e abrir
http://localhost:8085.

**Pronto quando:** entra no sistema, cadastra fábrica, lojas, clientes com choperias (aparecendo no mapa), produtos
e usuários.
