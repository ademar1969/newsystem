<#
  Backup do NewSystem (br.com.newsystemSefaz + banco MySQL "newsystem") para o pen drive.

  - Acha o pen drive pelo numero de serie do disco + rotulo do volume (a letra pode mudar).
  - Gera: <pen>\Backup-NewSystem\NewSystem_aaaa-MM-dd_HH-mm\
            banco_newsystem.zip            (mysqldump compactado)
            projeto_br.com.newsystemSefaz.zip (pasta inteira do projeto)
  - Mantem so os $Manter backups mais recentes (apaga apenas pastas NewSystem_* criadas por esta rotina).
  - Log: %USERPROFILE%\BackupNewSystem\backup.log
  Agendado no Agendador de Tarefas como "Backup NewSystem Pen Drive".
#>
param(
    [string]$SerialPenDrive = '277608032040',
    [string]$RotuloPenDrive = 'USB DISK',
    [int]$Manter = 7,
    [string]$Projeto = (Join-Path $env:USERPROFILE 'OneDrive - Secretaria da Educação do Estado de São Paulo\ProjetoJintellige\br.com.newsystemSefaz'),
    [string]$MysqlBin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin',
    [string]$Banco = 'newsystem'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$pastaLog = Join-Path $env:USERPROFILE 'BackupNewSystem'
New-Item -ItemType Directory -Force $pastaLog | Out-Null
$log = Join-Path $pastaLog 'backup.log'
function Write-Log([string]$msg) {
    $linha = '{0:yyyy-MM-dd HH:mm:ss}  {1}' -f (Get-Date), $msg
    Add-Content -Path $log -Value $linha -Encoding UTF8
    Write-Output $linha
}

$temp = Join-Path $env:TEMP ('BackupNewSystem_' + [guid]::NewGuid().ToString('N'))
$cnf = $null
try {
    Write-Log '=== Inicio do backup NewSystem ==='

    # 1) Localiza o pen drive
    $disco = Get-Disk | Where-Object { $_.BusType -eq 'USB' -and $_.SerialNumber.Trim() -eq $SerialPenDrive }
    if (-not $disco) { throw "Pen drive (serie $SerialPenDrive) nao esta conectado. Backup nao feito." }
    $letra = Get-Partition -DiskNumber $disco.Number | Where-Object DriveLetter |
             ForEach-Object { Get-Volume -DriveLetter $_.DriveLetter } |
             Where-Object { $_.FileSystemLabel -eq $RotuloPenDrive } |
             Select-Object -First 1 -ExpandProperty DriveLetter
    if (-not $letra) { throw "Pen drive encontrado, mas sem volume com rotulo '$RotuloPenDrive'." }
    $raiz = Join-Path "$($letra):\" 'Backup-NewSystem'
    New-Item -ItemType Directory -Force $raiz | Out-Null
    Write-Log "Pen drive em $($letra): -> $raiz"

    New-Item -ItemType Directory -Force $temp | Out-Null
    $carimbo = Get-Date -Format 'yyyy-MM-dd_HH-mm'

    # 2) Dump do banco (senha lida do configuracao.xml do projeto)
    [xml]$cfg = Get-Content (Join-Path $Projeto 'configuracao.xml') -Raw
    $b = $cfg.configuracao.banco
    $cnf = Join-Path $temp 'my.cnf'
    "[client]`nuser=$($b.usuario)`npassword=$($b.senha)`nhost=$($b.servidor)`nport=$($b.porta)" | Set-Content $cnf -Encoding ascii
    $sql = Join-Path $temp "newsystem_$carimbo.sql"
    & (Join-Path $MysqlBin 'mysqldump.exe') "--defaults-extra-file=$cnf" --single-transaction --routines --triggers --events `
        --default-character-set=utf8mb4 --databases $Banco "--result-file=$sql"
    if ($LASTEXITCODE -ne 0) { throw "mysqldump falhou (codigo $LASTEXITCODE)." }
    Remove-Item $cnf -Force; $cnf = $null
    if ((Get-Content $sql -Tail 1) -notmatch 'Dump completed') { throw 'Dump do banco incompleto.' }
    $zipBanco = Join-Path $temp 'banco_newsystem.zip'
    $z = [IO.Compression.ZipFile]::Open($zipBanco, 'Create')
    try { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, $sql, (Split-Path $sql -Leaf), 'Optimal') | Out-Null } finally { $z.Dispose() }
    Remove-Item $sql -Force
    Write-Log ('Banco: {0:N1} MB compactado' -f ((Get-Item $zipBanco).Length / 1MB))

    # 3) Pasta inteira do projeto
    $zipProj = Join-Path $temp 'projeto_br.com.newsystemSefaz.zip'
    [IO.Compression.ZipFile]::CreateFromDirectory($Projeto, $zipProj, 'Optimal', $true)
    Write-Log ('Projeto: {0:N1} MB compactado' -f ((Get-Item $zipProj).Length / 1MB))

    # 4) Copia para o pen drive (pasta temporaria, renomeada so no fim)
    $necessario = (Get-ChildItem $temp -File | Measure-Object Length -Sum).Sum
    $livre = (Get-Volume -DriveLetter $letra).SizeRemaining
    if ($livre -lt $necessario + 50MB) {
        throw ('Espaco insuficiente no pen drive: livre {0:N0} MB, precisa {1:N0} MB.' -f ($livre/1MB), ($necessario/1MB))
    }
    $destino = Join-Path $raiz "NewSystem_$carimbo"
    $parcial = "$destino._incompleto"
    if (Test-Path $parcial) { Remove-Item $parcial -Recurse -Force }
    New-Item -ItemType Directory -Force $parcial | Out-Null
    foreach ($f in Get-ChildItem $temp -File) {
        Copy-Item $f.FullName $parcial
        if ((Get-Item (Join-Path $parcial $f.Name)).Length -ne $f.Length) { throw "Copia de $($f.Name) ficou com tamanho diferente." }
    }
    if (Test-Path $destino) { $destino = "$destino-" + (Get-Date -Format 'ss') }
    Rename-Item $parcial (Split-Path $destino -Leaf)
    Write-Log "Backup gravado em $destino"

    # 5) Mantem so os N mais recentes (somente pastas NewSystem_aaaa-MM-dd_HH-mm desta rotina)
    $antigos = Get-ChildItem $raiz -Directory | Where-Object { $_.Name -match '^NewSystem_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}(-\d{2})?$' } |
               Sort-Object Name -Descending | Select-Object -Skip $Manter
    foreach ($a in $antigos) { Remove-Item $a.FullName -Recurse -Force; Write-Log "Removido backup antigo: $($a.Name)" }

    Write-Log '=== Backup concluido com sucesso ==='
    exit 0
}
catch {
    Write-Log "ERRO: $($_.Exception.Message)"
    exit 1
}
finally {
    if ($cnf -and (Test-Path $cnf)) { Remove-Item $cnf -Force }
    if (Test-Path $temp) { Remove-Item $temp -Recurse -Force -ErrorAction SilentlyContinue }
}
