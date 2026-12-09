# Publica a versao atual do NewSystem no GitHub (atualizacao automatica das lojas) - versao PowerShell
# do publicar-release.sh (neste computador o curl do Git Bash e bloqueado).
#  1) cria o release vX.Y.Z (versao de src/main/java/util/Versao.java) com o texto de target/release-vX.Y.Z.md;
#  2) anexa o target/NewSystemV1.jar.
# Usa o login do GitHub que o Git ja tem guardado (git credential). O token nunca e mostrado.
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
Set-Location -LiteralPath $PSScriptRoot

$dono = 'ademar1969'; $repo = 'newsystem'; $jar = Join-Path $PSScriptRoot 'target\NewSystemV1.jar'
$m = Select-String -LiteralPath 'src\main\java\util\Versao.java' -Pattern 'String VERSAO = "([0-9.]+)"'
if (-not $m) { throw 'Versao nao encontrada em Versao.java' }
$versao = $m.Matches[0].Groups[1].Value
$tag = "v$versao"
$notas = Join-Path $PSScriptRoot "target\release-$tag.md"
Write-Host "NewSystem $versao -> github.com/$dono/$repo"
if (-not (Test-Path -LiteralPath $jar)) { throw "target\NewSystemV1.jar nao existe. Gere o jar antes." }
if (-not (Test-Path -LiteralPath $notas)) { throw "Falta o texto do release em target\release-$tag.md" }

$OutputEncoding = New-Object Text.UTF8Encoding $false   # sem BOM: o git recusa a primeira linha com BOM
$ErrorActionPreference = 'Continue'
# entrada do git credential por arquivo (LF, sem BOM): o pipe do PowerShell 5 manda CRLF/BOM e o git recusa
$pedido = [IO.Path]::GetTempFileName()
[IO.File]::WriteAllText($pedido, "protocol=https`nhost=github.com`n`n", (New-Object Text.UTF8Encoding $false))
$cred = cmd /c "git credential fill < `"$pedido`" 2>nul"
Remove-Item -LiteralPath $pedido -Force
$ErrorActionPreference = 'Stop'
$tok = ($cred | Where-Object { $_ -like 'password=*' } | Select-Object -First 1) -replace '^password=', ''
if (-not $tok) { throw 'O Git nao tem login do GitHub guardado.' }
$h = @{ Authorization = "Bearer $tok"; Accept = 'application/vnd.github+json'; 'User-Agent' = 'NewSystem-Publicador' }
$api = "https://api.github.com/repos/$dono/$repo"

$rel = $null
try { $rel = Invoke-RestMethod -Headers $h -Uri "$api/releases/tags/$tag" } catch { $rel = $null }
if ($rel) {
    Write-Host "Release $tag ja existe; so confere o anexo."
} else {
    Write-Host "Criando o release $tag..."
    $corpo = [IO.File]::ReadAllText($notas, [Text.Encoding]::UTF8)
    $json = @{ tag_name = $tag; name = "NewSystem $versao"; body = $corpo; draft = $false; prerelease = $false } | ConvertTo-Json
    $rel = Invoke-RestMethod -Method Post -Headers $h -Uri "$api/releases" -ContentType 'application/json; charset=utf-8' `
        -Body ([Text.Encoding]::UTF8.GetBytes($json))
}

if ($rel.assets | Where-Object { $_.name -eq 'NewSystemV1.jar' }) {
    Write-Host 'O NewSystemV1.jar ja esta anexado.'
} else {
    Write-Host ("Enviando o NewSystemV1.jar ({0:N0} MB)..." -f ((Get-Item -LiteralPath $jar).Length / 1MB))
    Invoke-RestMethod -Method Post -Headers $h -ContentType 'application/java-archive' -InFile $jar -TimeoutSec 1800 `
        -Uri "https://uploads.github.com/repos/$dono/$repo/releases/$($rel.id)/assets?name=NewSystemV1.jar" | Out-Null
}
Remove-Variable tok, h, cred -ErrorAction SilentlyContinue
Write-Host ''
Write-Host "PRONTO: https://github.com/$dono/$repo/releases/tag/$tag"
