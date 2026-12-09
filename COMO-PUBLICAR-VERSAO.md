# Como publicar uma versão nova do NewSystem (atualização automática)

Os computadores da loja procuram a versão nova no **GitHub**, em "Releases".
Quando você publica um release, na próxima vez que alguém entrar no sistema ele pergunta se quer atualizar.

## 1. Uma vez só: criar o repositório

1. Entre em https://github.com e faça login (ou crie uma conta).
2. Clique em **New repository** (botão verde, ou o **+** no canto de cima).
3. Nome: `newsystem` (ou outro). Marque **Public**. Clique em **Create repository**.
   - O repositório pode ficar vazio: os computadores só precisam dos *releases*. O código não precisa ser enviado.
4. Em cada computador da loja, abra o arquivo `atualizacao.properties`, na pasta do `NewSystemV1.jar`
   (o sistema cria esse arquivo sozinho ao abrir, já com o repositório abaixo). Confira:

   ```
   repositorio=ademar1969/newsystem
   verificar=true
   ```

## 2. A cada versão nova

1. No código, suba o número em `src/main/java/util/Versao.java` (ex.: `1.4.0` → `1.4.1`),
   no `<version>` do projeto no `pom.xml` (a primeira, perto da linha 16) e escreva o que mudou no `HISTORICO-VERSOES.md`.
2. Gere o jar (`target\NewSystemV1.jar`).
3. No GitHub, no repositório: **Releases** → **Draft a new release** (ou *Create a new release*).
   - **Choose a tag**: digite `v1.4.1` (letra **v** + o número da versão) → *Create new tag*.
   - **Release title**: `NewSystem 1.4.1`.
   - **Describe this release**: cole a parte da versão do `HISTORICO-VERSOES.md`
     (é esse texto que aparece para o usuário na pergunta e na janela "O que mudou").
     Pode usar `- item`, `**negrito**` e `## título`.
   - **Attach binaries**: arraste o arquivo `target\NewSystemV1.jar` (o nome tem que ser exatamente esse).
   - Clique em **Publish release**.
4. Pronto. Para conferir: abra o sistema num computador com a versão anterior → **Ajuda > Procurar atualização**.

## O que acontece no computador da loja

- Ao entrar, o sistema consulta o último release (em segundo plano, não atrasa a abertura).
- Versão mais nova → mostra as mudanças e pergunta: **Atualizar agora / Depois / Pular esta versão**.
- Atualizar: baixa (barra de progresso), confere o arquivo, fecha, guarda o jar atual como
  `NewSystemV1.jar.bak`, troca e abre de novo. Tudo fica registrado em `atualizacao.log`.
- Na primeira abertura da versão nova aparece a janela **"O que mudou"**.

## Se precisar voltar a versão anterior

Feche o sistema, apague `NewSystemV1.jar` e renomeie `NewSystemV1.jar.bak` para `NewSystemV1.jar`.
Para ele não oferecer de novo a mesma versão, escolha **Pular esta versão** quando perguntar.
