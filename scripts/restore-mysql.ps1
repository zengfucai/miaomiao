# MiniStock / MiniMiao 数据库恢复脚本
# 恢复演练建议先恢复到临时库，验证无误后再切换：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\restore-mysql.ps1 -BackupFile backup\miaomiao-backup-xxx.sql -TargetDb miaomiao_restore_test
# 覆盖恢复原库需显式加 -AllowOverwrite：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\restore-mysql.ps1 -BackupFile <sql> -AllowOverwrite
param(
    [Parameter(Mandatory = $true)][string]$BackupFile,
    [string]$TargetDb,
    [string]$MysqlExe,
    [switch]$AllowOverwrite
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\smoke-config.ps1"

if (-not (Test-Path $BackupFile)) { throw "备份文件不存在：$BackupFile" }
if ($MysqlExe) { $mysql = $MysqlExe }
if (-not $TargetDb) { $TargetDb = $mysqlDb }
if ($TargetDb -eq $mysqlDb -and -not $AllowOverwrite) {
    throw "目标库 $TargetDb 与原库相同，为防止误覆盖已中止；如确认覆盖请加 -AllowOverwrite"
}

if ($TargetDb -ne $mysqlDb) {
    Write-Host "[restore] 创建临时库 $TargetDb（如不存在）"
    $prevErr = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $mysql "-h$mysqlHost" "-P$mysqlPort" "-u$mysqlUser" "-p$mysqlPassword" "--default-character-set=utf8mb4" `
        -e "CREATE DATABASE IF NOT EXISTS ``$TargetDb`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci" 2>$null | Out-Null
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prevErr
    if ($code -ne 0) { throw "创建目标库失败，退出码 $code" }
}

Write-Host "[restore] 正在恢复 $BackupFile -> $TargetDb"
$args = @(
    "-h$mysqlHost", "-P$mysqlPort", "-u$mysqlUser", "-p$mysqlPassword",
    "--default-character-set=utf8mb4",
    $TargetDb
)
$proc = Start-Process -FilePath $mysql -ArgumentList $args -RedirectStandardInput $BackupFile -PassThru -NoNewWindow -Wait
if ($proc.ExitCode -ne 0) { throw "mysql 恢复失败，退出码 $($proc.ExitCode)" }
Write-Host "[restore] 恢复完成：$TargetDb"