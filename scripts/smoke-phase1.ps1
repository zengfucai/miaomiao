$ErrorActionPreference = "Stop"
$base = "http://localhost:8080/api"
$suffix = Get-Random -Minimum 1000 -Maximum 9999

function Post($url, $body, $session) {
    $json = $body | ConvertTo-Json -Depth 5
    $args = @{ Uri = "$base$url"; Method = "Post"; ContentType = "application/json; charset=utf-8"; Body = [System.Text.Encoding]::UTF8.GetBytes($json); UseBasicParsing = $true }
    if ($session) { $args.WebSession = $session }
    return Invoke-RestMethod @args
}
function GetApi($url, $session) {
    return Invoke-RestMethod -Uri "$base$url" -WebSession $session -UseBasicParsing
}
function PutApi($url, $body, $session) {
    $json = $body | ConvertTo-Json -Depth 5
    return Invoke-RestMethod -Uri "$base$url" -Method Put -ContentType "application/json; charset=utf-8" -Body ([System.Text.Encoding]::UTF8.GetBytes($json)) -WebSession $session -UseBasicParsing
}
function TryGet($url, $session) {
    try {
        $r = GetApi $url $session
        return "200"
    } catch {
        return [string]$_.Exception.Response.StatusCode.value__
    }
}

Write-Output "1) 未登录访问 /auth/me => $(TryGet '/auth/me' $null)"
Write-Output "2) 未登录访问 /admin/overview => $(TryGet '/admin/overview' $null)"

$admin = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$r = Post "/auth/login" @{ username = "admin"; password = "Admin@123456" } $admin
Write-Output "3) 管理员登录 => success=$($r.success) roles=$($r.data.roles -join ',')"
$ov = GetApi "/admin/overview" $admin
Write-Output "4) 管理员总览 => users=$($ov.data.totalUsers) merchants=$($ov.data.totalMerchants) shops=$($ov.data.totalShops)"

$buyerName = "smoke_buyer_$suffix"
$r = Post "/auth/register" @{ username = $buyerName; password = "Passw0rd123"; nickname = "冒烟买家"; roleType = "BUYER" } $null
Write-Output "5) 注册买家 $buyerName => success=$($r.success)"

$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$r = Post "/auth/login" @{ username = $buyerName; password = "Passw0rd123" } $buyer
Write-Output "6) 买家登录 => roles=$($r.data.roles -join ',')"
Write-Output "7) 买家访问平台总览 => $(TryGet '/admin/overview' $buyer)"

$mName = "smoke_shop_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "冒烟商家"; roleType = "MERCHANT" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
$r = Post "/merchant/apply" @{ merchantName = "冒烟便利店$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000"; licenseNo = "TEST123456" } $merchant
$appId = $r.data.id
Write-Output "8) 提交商家入驻申请 => applicationId=$appId status=$($r.data.status)"
$r = Post "/admin/merchant-applications/$appId/approve" @{} $admin
Write-Output "9) 平台审核通过 => success=$($r.success)"
try {
    $r = Post "/admin/merchant-applications/$appId/approve" @{} $admin
    Write-Output "10) 重复审核（应被拒绝） => success=$($r.success)"
} catch {
    Write-Output "10) 重复审核（应被拒绝） => HTTP $($_.Exception.Response.StatusCode.value__) ✅ 已拦截"
}

$r = GetApi "/auth/me" $merchant
Write-Output "11) 商家重新获取身份 => roles=$($r.data.roles -join ',')"
$r = Post "/merchant/shops" @{ shopName = "冒烟一号店$suffix"; announcement = "真实后端数据" } $merchant
$shopId = $r.data.id
Write-Output "12) 创建店铺 => shopId=$shopId status=$($r.data.status)"
$r = Post "/admin/shops/$shopId/approve" @{} $admin
Write-Output "13) 平台审核通过店铺 => success=$($r.success)"

$staffName = "smoke_staff_$suffix"
Post "/auth/register" @{ username = $staffName; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$staff = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $staffName; password = "Passw0rd123" } $staff | Out-Null
Write-Output "14) 员工未授权访问店铺 => $(TryGet "/shops/$shopId" $staff)"
$r = Post "/shops/$shopId/staff" @{ username = $staffName; roleCode = "SHOP_SERVICE"; title = "客服专员" } $merchant
Write-Output "15) 负责人邀请员工(客服) => success=$($r.success)"
$r = GetApi "/shops/$shopId" $staff
Write-Output "16) 员工查看店铺 => shopName=$($r.data.shopName) identity=$($r.data.identity)"
try {
    PutApi "/shops/$shopId" @{ shopName = "越权改名" } $staff | Out-Null
    Write-Output "17) 员工修改店铺资料 => 未拦截 ❌"
} catch {
    Write-Output "17) 员工修改店铺资料（无权限应 403） => HTTP $($_.Exception.Response.StatusCode.value__) ✅ 已拦截"
}

$r = GetApi "/merchant/shops" $merchant
Write-Output "18) 商家店铺列表 => count=$($r.data.Count) first=$($r.data[0].shopName)"

# 清理冒烟数据：禁用冒烟账号
$users = GetApi "/admin/users?keyword=smoke_&size=50" $admin
foreach ($u in $users.data.list) {
    PutApi "/admin/users/$($u.id)/status" @{ status = "DISABLED" } $admin | Out-Null
}
Write-Output "19) 已禁用 $($users.data.list.Count) 个冒烟测试账号"
$logs = GetApi "/admin/audit-logs?size=5" $admin
Write-Output "20) 最近审计日志条数(总) => $($logs.data.total)"