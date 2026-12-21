# 冒烟测试统一配置：所有地址与数据库连接优先读取环境变量，默认值仅用于本地开发
$smokeApiBase = if ($env:SMOKE_API_BASE_URL) { $env:SMOKE_API_BASE_URL }
    elseif ($env:SERVER_PORT) { "http://localhost:$($env:SERVER_PORT)/api" }
    else { "http://localhost:8080/api" }
$base = $smokeApiBase.TrimEnd('/')

$mysql = if ($env:SMOKE_MYSQL_EXE) { $env:SMOKE_MYSQL_EXE } else { "D:\DevelopmentEnvironment\MySQL\MySQLServer8.0\bin\mysql.exe" }
$mysqlHost = if ($env:SMOKE_DB_HOST) { $env:SMOKE_DB_HOST } else { "localhost" }
$mysqlPort = if ($env:SMOKE_DB_PORT) { $env:SMOKE_DB_PORT } else { "3306" }
$mysqlUser = if ($env:SMOKE_DB_USER) { $env:SMOKE_DB_USER } else { "root" }
$mysqlPassword = if ($env:SMOKE_DB_PASSWORD) { $env:SMOKE_DB_PASSWORD } else { "123456" }
$mysqlDb = if ($env:SMOKE_DB_NAME) { $env:SMOKE_DB_NAME } else { "miaomiao" }
$smokeMysqlArgs = @("-h$mysqlHost", "-P$mysqlPort", "-u$mysqlUser", "-p$mysqlPassword", "--default-character-set=utf8mb4", $mysqlDb)

function Invoke-SmokeSql([string]$sql) {
    $prevErr = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $mysql @smokeMysqlArgs -e $sql 2>$null | Out-Null
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prevErr
    return $code
}