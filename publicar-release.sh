#!/usr/bin/env bash
# Publica a versão atual do NewSystem no GitHub (atualização automática das lojas).
# Executado pelo Publicar-Release-GitHub.bat. Usa o login do GitHub que o Git já tem guardado.
#  1) cria o release vX.Y.Z (versão de src/main/java/util/Versao.java) com o texto de target/release-vX.Y.Z.md;
#  2) anexa o target/NewSystemV1.jar.
set -u
cd "$(dirname "$0")"

DONO="ademar1969"
REPO="newsystem"
JAR="target/NewSystemV1.jar"

VERSAO=$(sed -n 's/.*String VERSAO = "\([0-9.]*\)".*/\1/p' src/main/java/util/Versao.java)
TAG="v$VERSAO"
NOTAS="target/release-$TAG.md"

echo "NewSystem $VERSAO -> github.com/$DONO/$REPO"
[ -n "$VERSAO" ] || { echo "ERRO: versão não encontrada em Versao.java"; exit 1; }
[ -f "$JAR" ] || { echo "ERRO: $JAR não existe. Gere o jar antes."; exit 1; }
[ -f "$NOTAS" ] || { echo "ERRO: falta o texto do release em $NOTAS"; exit 1; }

TOK=$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')
[ -n "$TOK" ] || { echo "ERRO: o Git não tem login do GitHub guardado (faça um git push antes)."; exit 1; }

API="https://api.github.com"
H=(-H "Authorization: Bearer $TOK" -H "Accept: application/vnd.github+json" -H "User-Agent: NewSystem-Publicador")

json() {  # texto -> string JSON
  printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' -e 's/\r//g' | awk 'BEGIN{ORS=""} NR>1{print "\\n"} {print}'
}

# ---- 1) release
st=$(curl -s -o /tmp/ns_rel.json -w "%{http_code}" "${H[@]}" "$API/repos/$DONO/$REPO/releases/tags/$TAG")
if [ "$st" = "200" ]; then
  echo "Release $TAG já existe; só confere o anexo."
else
  echo "Criando o release $TAG..."
  CORPO=$(json "$(cat "$NOTAS")")
  # JSON gravado em arquivo e enviado em bytes: acentos na linha de comando chegam errados ao curl no Windows
  printf '%s' '{"tag_name":"'"$TAG"'","name":"NewSystem '"$VERSAO"'","body":"'"$CORPO"'","draft":false,"prerelease":false}' > /tmp/ns_envio.json
  st=$(curl -s -o /tmp/ns_rel.json -w "%{http_code}" -X POST "${H[@]}" -H "Content-Type: application/json; charset=utf-8" \
    --data-binary @/tmp/ns_envio.json "$API/repos/$DONO/$REPO/releases")
  [ "$st" = "201" ] || { echo "ERRO ao criar o release ($st):"; cat /tmp/ns_rel.json; exit 1; }
fi
# 1º "id" da resposta = id do release
ID=$(grep -o '"id": *[0-9]*' /tmp/ns_rel.json | head -1 | sed 's/[^0-9]//g')
[ -n "$ID" ] || { echo "ERRO: id do release não encontrado"; exit 1; }

# ---- 2) anexo
if grep -q '"name": *"NewSystemV1.jar"' /tmp/ns_rel.json; then
  echo "O NewSystemV1.jar já está anexado."
else
  echo "Enviando o NewSystemV1.jar ($(( $(stat -c %s "$JAR") / 1048576 )) MB)..."
  st=$(curl -s -o /tmp/ns_asset.json -w "%{http_code}" -X POST "${H[@]}" -H "Content-Type: application/java-archive" \
    --data-binary @"$JAR" "https://uploads.github.com/repos/$DONO/$REPO/releases/$ID/assets?name=NewSystemV1.jar")
  [ "$st" = "201" ] || { echo "ERRO ao enviar o jar ($st):"; cat /tmp/ns_asset.json; exit 1; }
fi

rm -f /tmp/ns_rel.json /tmp/ns_asset.json /tmp/ns_envio.json
echo
echo "PRONTO: https://github.com/$DONO/$REPO/releases/tag/$TAG"
