# MiniStock / MiniMiao 数据库逻辑备份脚本
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\backup-mysql.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\backup-mysql.ps1 -OutDir D:\backup
# 连接信息沿用 scripts\smoke-config.ps1（可通过环境变量 SMOKE_DB_* / SMOKE_MYSQL_EXE 覆盖）
param(
    [string]$DbName,
    [string]$OutDir,
    [string]$MysqlExe,
    [string]$DumpExe
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\smoke-config.ps1"

if (-not $DbName) { $DbName = $mysqlDb }
if ($MysqlExe) { $mysql = $MysqlExe }
if (-not $DumpExe) { $DumpExe = Join-Path (Split-Path $mysql -Parent) "mysqldump.exe" }
if (-not (Test-Path $DumpExe)) { throw "未找到 mysqldump：$DumpExe，请通过 -DumpExe 或 PATH 指定" }
if (-not $OutDir) {
    $root = Split-Path $PSScriptRoot -Parent
    $OutDir = Join-Path $root "backup"
}
if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Path $OutDir -Force | Out-Null }

$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outFile = Join-Path $OutDir "$DbName-backup-$stamp.sql"

Write-Host "[backup] 正在备份数据库 $DbName -> $outFile"
$dumpArgs = @(
    "-h$mysqlHost", "-P$mysqlPort", "-u$mysqlUser", "-p$mysqlPassword",
    "--default-character-set=utf8mb4",
    "--single-transaction", "--routines", "--triggers", "--events",
    "--set-gtid-purged=OFF", "--no-tablespaces",
    "--result-file=$outFile",
    $DbName
)
$proc = Start-Process -FilePath $DumpExe -ArgumentList $dumpArgs -PassThru -NoNewWindow -Wait
if ($proc.ExitCode -ne 0) { throw "mysqldump 失败，退出码 $($proc.ExitCode)" }
if (-not (Test-Path $outFile) -or (Get-Item $outFile).Length -le 0) { throw "备份文件为空：$outFile" }

$file = Get-Item $outFile
$hash = (Get-FileHash -Algorithm SHA256 -Path $outFile).Hash
[PSCustomObject]@{
    DbName = $DbName
    BackupFile = $file.FullName
    SizeBytes = $file.Length
    Sha256 = $hash
    CreatedAt = $file.CreationTime.ToString("yyyy-MM-dd HH:mm:ss")
} | Format-List

# 本地默认保留最近 14 份，避免磁盘被占满
Get-ChildItem $OutDir -Filter "$DbName-backup-*.sql" |
    Sort-Object LastWriteTime -Descending |
    Select-Object -Skip 14 |
    Remove-Item -Force -ErrorAction SilentlyContinue