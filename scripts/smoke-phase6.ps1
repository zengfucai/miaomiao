$ErrorActionPreference = "Stop"
. "$PSScriptRoot\smoke-config.ps1"
$suffix = Get-Random -Minimum 10000 -Maximum 99999
$pass = 0
$fail = 0
$shopId = 0; $spuId = 0; $skuId = 0; $orderId = 0

function Check($name, $cond) {
    if ($cond) { $script:pass++; Write-Output "OK  $name" }
    else { $script:fail++; Write-Output "FAIL $name" }
}
function Invoke-Json($method, $url, $body, $session) {
    $args = @{ Uri = "$base$url"; Method = $method; UseBasicParsing = $true; TimeoutSec = 30 }
    if ($session) { $args.WebSession = $session }
    if ($null -ne $body) {
        $json = $body | ConvertTo-Json -Depth 8
        $args.ContentType = "application/json; charset=utf-8"
        $args.Body = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    $resp = Invoke-WebRequest @args
    $stream = $resp.RawContentStream
    if ($stream.CanSeek) { $stream.Position = 0 }
    $text = [System.Text.Encoding]::UTF8.GetString($stream.ToArray())
    return $text | ConvertFrom-Json
}
function Post($url, $body, $session) { return Invoke-Json "Post" $url $body $session }
function Put($url, $body, $session) { return Invoke-Json "Put" $url $body $session }
function GetApi($url, $session) { return Invoke-Json "Get" $url $null $session }
function StatusOf($url, $session, $method = "GET", $body = $null) {
    try { Invoke-Json $method $url $body $session | Out-Null; return 200 }
    catch {
        try { return [int]$_.Exception.Response.StatusCode.value__ } catch { return 0 }
    }
}
function Num($v) { return [decimal]([math]::Round([decimal]$v, 2)) }

$admin = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = "admin"; password = "Admin@123456" } $admin | Out-Null
# 对账是全库累计数据：先取北京时间当天的基线，结束时用增量断言，避免受历史数据影响
$today = [DateTime]::UtcNow.AddHours(8).ToString("yyyy-MM-dd")
$reconBase = (Post "/admin/finance/reconciliations/generate" @{ startDate = $today; endDate = $today } $admin).data

# ---------- 准备店铺与商品 ----------
$mName = "s6m_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "阶段6商家"; roleType = "BUYER" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
$app = Post "/merchant/apply" @{ merchantName = "阶段6结算主体$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000" } $merchant
Post "/admin/merchant-applications/$($app.data.id)/approve" @{} $admin | Out-Null
$shop = Post "/merchant/shops" @{ shopName = "阶段6财务店$suffix" } $merchant
$shopId = $shop.data.id
Post "/admin/shops/$shopId/approve" @{} $admin | Out-Null

$rule = Post "/admin/finance/commission-rules" @{ name = "阶段6店铺费率$suffix"; scopeType = "SHOP"; scopeId = $shopId; rate = 0.05; priority = 10; enabled = $true; remark = "冒烟测试" } $admin
Check "新增店铺专属佣金规则 5%（id=$($rule.data.id)）" ($rule.data.id -gt 0 -and (Num $rule.data.rate) -eq 0.05)
Check "非法费率 1.5 被拒绝（400）" ((StatusOf "/admin/finance/commission-rules" $admin "Post" @{ name = "非法"; scopeType = "GLOBAL"; rate = 1.5 }) -eq 400)

$tpl = Post "/shops/$shopId/freight-templates" @{ name = "阶段6按件运费"; chargeType = "PIECE"; freeEnabled = $false; rules = @(@{ regionCodes = "ALL"; firstUnit = 1; firstPrice = 5; additionalUnit = 1; additionalPrice = 2; freeEnabled = $false }) } $merchant
$p = Post "/shops/$shopId/products" @{ categoryId = 101; name = "阶段6财务商品$suffix"; subtitle = "财务测试"; description = "描述"; productType = "PHYSICAL"; freightTemplateId = $tpl.data.id; weightGrams = 500; skus = @(@{ skuCode = "FIN-$suffix"; price = 20; initialStock = 10 }) } $merchant
$spuId = $p.data.spu.id; $skuId = $p.data.skus[0].id
Post "/shops/$shopId/products/$spuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$spuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shopId/products/$spuId/publish" @{} $merchant | Out-Null

$bName = "s6b_$suffix"
Post "/auth/register" @{ username = $bName; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $bName; password = "Passw0rd123" } $buyer | Out-Null
$addr = Post "/addresses" @{ receiverName = "王五"; phone = "13800138000"; provinceCode = "GUANGDONG"; province = "广东省"; city = "惠州市"; district = "惠城区"; detail = "江北街道测试路 88 号"; isDefault = $true } $buyer

Post "/cart/items" @{ skuId = $skuId; quantity = 2 } $buyer | Out-Null
$o = Post "/orders" @{ addressId = $addr.data.id; buyerRemark = "阶段6财务冒烟" } $buyer
$orderId = $o.data.id
Pay-WithWallet $buyer $admin $orderId | Out-Null
$detail = (GetApi "/orders/$orderId" $buyer).data
$sub = $detail.subOrders | Where-Object { $_.shopId -eq $shopId }
$subId = $sub.id
$itemId = $sub.items[0].id

# ---------- 佣金快照 ----------
$commList = GetApi "/admin/finance/commissions?shopId=$shopId&page=1&size=10" $admin
$comm = $commList.data.list | Where-Object { $_.orderId -eq $orderId }
Check "支付成功生成佣金快照（基数 40.00，佣金 2.00，PENDING）" ([bool]$comm -and (Num $comm.baseAmount) -eq 40 -and (Num $comm.commissionAmount) -eq 2 -and $comm.status -eq "PENDING")

# ---------- 发货确认 -> 生成结算单 ----------
Post "/shops/$shopId/sub-orders/$subId/deliveries" @{ carrier = "顺丰速运"; trackingNo = "SF6$suffix"; items = @(@{ orderItemId = $itemId; quantity = 2 }) } $merchant | Out-Null
Post "/orders/$orderId/confirm-receipt" @{} $buyer | Out-Null
$settleList = GetApi "/admin/finance/settlements?shopId=$shopId&page=1&size=10" $admin
$settle = $settleList.data.list | Where-Object { $_.orderId -eq $orderId }
Check "确认收货生成待结算单（应结 45.00 = 40+7-2）" ([bool]$settle -and $settle.status -eq "PENDING" -and (Num $settle.settleAmount) -eq 45)
Check "待结算金额展示（45.00）" ((Num (GetApi "/shops/$shopId/finance/account" $merchant).data.pendingSettlementAmount) -eq 45)
Check "买家访问商家财务接口返回 403" ((StatusOf "/shops/$shopId/finance/account" $buyer) -eq 403)

# ---------- 平台结算入账 ----------
Post "/admin/finance/settlements/$($settle.id)/settle" @{} $admin | Out-Null
$acc = (GetApi "/shops/$shopId/finance/account" $merchant).data
Check "平台结算后商家可用余额 45.00、累计收入 45.00" ((Num $acc.availableBalance) -eq 45 -and (Num $acc.totalIncome) -eq 45)
Check "结算单重复结算被拒绝（400）" ((StatusOf "/admin/finance/settlements/$($settle.id)/settle" $admin "Post" @{}) -eq 400)
$commAfter = (GetApi "/admin/finance/commissions?shopId=$shopId&page=1&size=10" $admin).data.list | Where-Object { $_.orderId -eq $orderId }
Check "结算后佣金快照状态变为 SETTLED" ($commAfter.status -eq "SETTLED")

# ---------- 提现：申请 -> 驳回 -> 再申请 -> 打款 ----------
$w1 = Post "/shops/$shopId/finance/withdrawals" @{ amount = 20; accountName = "曾测试"; bankName = "招商银行深圳分行"; accountNo = "6225880000001234" } $merchant
Check "提现申请成功（PENDING，冻结 20.00，可用 25.00）" ($w1.data.status -eq "PENDING" -and (Num (GetApi "/shops/$shopId/finance/account" $merchant).data.availableBalance) -eq 25 -and (Num (GetApi "/shops/$shopId/finance/account" $merchant).data.frozenBalance) -eq 20)
Post "/admin/finance/withdrawals/$($w1.data.id)/reject" @{ reason = "收款信息有误" } $admin | Out-Null
$accR = (GetApi "/shops/$shopId/finance/account" $merchant).data
Check "驳回提现后解冻（可用 45.00，冻结 0）" ((Num $accR.availableBalance) -eq 45 -and (Num $accR.frozenBalance) -eq 0)
$w2 = Post "/shops/$shopId/finance/withdrawals" @{ amount = 20; accountName = "曾测试"; bankName = "招商银行深圳分行"; accountNo = "6225880000001234" } $merchant
Post "/admin/finance/withdrawals/$($w2.data.id)/approve" @{} $admin | Out-Null
$accP = (GetApi "/shops/$shopId/finance/account" $merchant).data
Check "打款后可用 25.00、冻结 0、累计提现 20.00" ((Num $accP.availableBalance) -eq 25 -and (Num $accP.frozenBalance) -eq 0 -and (Num $accP.totalWithdrawn) -eq 20)
Check "超额提现金额被拒绝（400）" ((StatusOf "/shops/$shopId/finance/withdrawals" $merchant "Post" @{ amount = 999; accountName = "曾测试"; bankName = "招商银行"; accountNo = "6225880000001234" }) -eq 400)

# ---------- 售后退款联动已结算金额 ----------
$as = Post "/orders/$orderId/aftersales" @{ orderItemId = $itemId; type = "REFUND_ONLY"; quantity = 1; reason = "不想要了"; description = "阶段6冒烟退款" } $buyer
Post "/shops/$shopId/aftersales/$($as.data.id)/approve" @{ remark = "同意退款" } $merchant | Out-Null
$settleAfter = (GetApi "/admin/finance/settlements?shopId=$shopId&page=1&size=10" $admin).data.list | Where-Object { $_.orderId -eq $orderId }
Check "退款 1 件后结算金额调整为 26.00（40-20+7-1）" ((Num $settleAfter.settleAmount) -eq 26 -and (Num $settleAfter.commissionAmount) -eq 1)
$accAfter = (GetApi "/shops/$shopId/finance/account" $merchant).data
Check "已结算账户同步扣减 19.00（可用 25.00 -> 6.00）" ((Num $accAfter.availableBalance) -eq 6)
$ledger = GetApi "/shops/$shopId/finance/ledger?page=1&size=20" $merchant
Check "资金流水包含结算、提现、退款调整共 6 条" ($ledger.data.total -eq 6 -and @($ledger.data.list | Where-Object { $_.type -eq "REFUND_ADJUSTMENT" }).Count -eq 1)

# ---------- 平台对账与总览 ----------
$recon = Post "/admin/finance/reconciliations/generate" @{ startDate = $today; endDate = $today } $admin
$dPaid = (Num $recon.data.paidAmount) - (Num $reconBase.paidAmount)
$dRefund = (Num $recon.data.refundedAmount) - (Num $reconBase.refundedAmount)
$dNet = (Num $recon.data.netCollected) - (Num $reconBase.netCollected)
$dComm = (Num $recon.data.commissionAmount) - (Num $reconBase.commissionAmount)
$dSettle = (Num $recon.data.settlementTotal) - (Num $reconBase.settlementTotal)
$dUnsettled = (Num $recon.data.unsettledAmount) - (Num $reconBase.unsettledAmount)
Check "平台对账账平（差异 0，本单收款 47.00，退款 20.00，净收款 27.00）" ($recon.data.status -eq "BALANCED" -and (Num $recon.data.checkDiff) -eq 0 -and $dPaid -eq 47 -and $dRefund -eq 20 -and $dNet -eq 27)
Check "对账本单佣金 1.00 + 结算总额 26.00 = 净收款 27.00，未结算 0" ($dComm -eq 1 -and $dSettle -eq 26 -and $dUnsettled -eq 0)
$overview = GetApi "/admin/finance/overview" $admin
Check "财务总览累计佣金 >= 1.00 且累计提现 >= 20.00" ((Num $overview.data.totalCommission) -ge 1 -and (Num $overview.data.totalWithdrawn) -ge 20)
Check "对账记录列表可查询" ((GetApi "/admin/finance/reconciliations?page=1&size=10" $admin).data.total -ge 1)
Check "规则列表可查询" (@((GetApi "/admin/finance/commission-rules" $admin).data | Where-Object { $_.id -eq $rule.data.id }).Count -eq 1)

Write-Output "=============================="
Write-Output "PASS=$pass FAIL=$fail TOTAL=$($pass + $fail)"
if ($fail -gt 0) { exit 1 }