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

# 通过真实钱包链路支付订单：创建充值单 -> 提交转账凭证（北京时间） -> 管理员审核 -> 钱包支付
function Pay-WithWallet($session, $admin, $orderId) {
    $amount = [decimal](GetApi "/orders/$orderId" $session).data.payableAmount
    $rc = Post "/wallet/recharge-orders" @{ amount = $amount } $session
    $rcId = $rc.data.id
    if (-not $rcId) { throw "创建充值单失败" }
    $now = [DateTime]::UtcNow.AddHours(8).ToString("yyyy-MM-dd HH:mm:ss")
    Post "/wallet/recharge-orders/$rcId/confirm-transfer" @{ transferAmount = $amount; transferTime = $now } $session | Out-Null
    Post "/admin/wallet/recharge-orders/$rcId/approve" @{} $admin | Out-Null
    return Post "/orders/$orderId/pay" @{ method = "WALLET" } $session
}

function Invoke-SmokeSql([string]$sql) {
    $prevErr = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $mysql @smokeMysqlArgs -e $sql 2>$null | Out-Null
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prevErr
    return $code
}