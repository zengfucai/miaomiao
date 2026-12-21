$ErrorActionPreference = "Stop"
. "$PSScriptRoot\smoke-config.ps1"
$suffix = Get-Random -Minimum 10000 -Maximum 99999
$pass = 0
$fail = 0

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
    try { $resp = Invoke-WebRequest @args } catch {
        $r = $_.Exception.Response
        if ($r) { $sr = New-Object System.IO.StreamReader($r.GetResponseStream()); $eb = $sr.ReadToEnd(); throw "[$method $url] $([int]$r.StatusCode): $eb" }
        throw
    }
    $stream = $resp.RawContentStream
    if ($stream.CanSeek) { $stream.Position = 0 }
    $text = [System.Text.Encoding]::UTF8.GetString($stream.ToArray())
    return $text | ConvertFrom-Json
}
function Post($url, $body, $session) { return Invoke-Json "Post" $url $body $session }
function Put($url, $body, $session) { return Invoke-Json "Put" $url $body $session }
function GetApi($url, $session) { return Invoke-Json "Get" $url $null $session }
function StatusOf($url, $session, $method = "GET", $body = $null) {
    $a = @{ Uri = "$base$url"; Method = $method; UseBasicParsing = $true; TimeoutSec = 30 }
    if ($session) { $a.WebSession = $session }
    if ($null -ne $body) {
        $a.ContentType = "application/json; charset=utf-8"
        $a.Body = [System.Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Depth 8))
    }
    try { Invoke-WebRequest @a | Out-Null; return 200 }
    catch { try { return [int]$_.Exception.Response.StatusCode.value__ } catch { return 0 } }
}
function Num($v) { return [decimal]([math]::Round([decimal]$v, 2)) }
function NowStr($offsetMinutes) { return [DateTime]::UtcNow.AddHours(8).AddMinutes($offsetMinutes).ToString("yyyy-MM-dd HH:mm:ss") }

# ---------- 准备店铺与商品 ----------
$admin = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = "admin"; password = "Admin@123456" } $admin | Out-Null

$mName = "s7m_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "阶段7商家"; roleType = "BUYER" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
Post "/merchant/apply" @{ merchantName = "阶段7运营主体$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000" } $merchant | Out-Null
$appId = ((GetApi "/admin/merchant-applications?status=PENDING&size=100" $admin).data.list | Where-Object { $_.applicantUsername -eq $mName } | Select-Object -First 1).id
Post "/admin/merchant-applications/$appId/approve" @{} $admin | Out-Null
$shopId = (Post "/merchant/shops" @{ shopName = "阶段7运营店$suffix" } $merchant).data.id
Post "/admin/shops/$shopId/approve" @{} $admin | Out-Null
$tpl = Post "/shops/$shopId/freight-templates" @{ name = "阶段7包邮模板"; chargeType = "PIECE"; freeEnabled = $false; rules = @(@{ regionCodes = "ALL"; firstUnit = 1; firstPrice = 5; additionalUnit = 1; additionalPrice = 2; freeEnabled = $false }) } $merchant
$p = Post "/shops/$shopId/products" @{ categoryId = 101; name = "阶段7运营商品$suffix"; subtitle = "运营测试"; description = "描述"; productType = "PHYSICAL"; freightTemplateId = $tpl.data.id; weightGrams = 500; skus = @(@{ skuCode = "OPS-$suffix"; price = 100; initialStock = 20 }) } $merchant
$spuId = $p.data.spu.id; $skuId = $p.data.skus[0].id
Post "/shops/$shopId/products/$spuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$spuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shopId/products/$spuId/publish" @{} $merchant | Out-Null

# ---------- 平台优惠券 ----------
$couponName = "阶段7满50减20-$suffix"
$coupon = Post "/admin/operation/coupons" @{ name = $couponName; amount = 20; minAmount = 50; totalCount = 5; perUserLimit = 1; startAt = (NowStr -1440); endAt = (NowStr 4320); description = "冒烟测试平台券" } $admin
$tplId = $coupon.data.id
Check "创建平台优惠券成功（type=PLATFORM）" ($tplId -gt 0 -and $coupon.data.type -eq "PLATFORM")
$pubCoupons = (GetApi "/mall/coupons" $null).data
Check "公开领券列表包含新券" ([bool]($pubCoupons | Where-Object { $_.id -eq $tplId }))
Check "未登录领取优惠券返回 401" ((StatusOf "/coupons/$tplId/claim" $null "Post" @{}) -eq 401)

# ---------- 买家领取 ----------
$bName = "s7b_$suffix"
Post "/auth/register" @{ username = $bName; password = "Passw0rd123"; nickname = "阶段7买家"; roleType = "BUYER" } $null | Out-Null
$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $bName; password = "Passw0rd123" } $buyer | Out-Null
$claimed = Post "/coupons/$tplId/claim" @{} $buyer
$ucId = $claimed.data.id
Check "买家领取优惠券成功（UNUSED）" ($ucId -gt 0 -and $claimed.data.status -eq "UNUSED")
Check "重复领取被限领规则拒绝（400）" ((StatusOf "/coupons/$tplId/claim" $buyer "Post" @{}) -eq 400)
$mine = (GetApi "/coupons/mine" $buyer).data
Check "我的优惠券包含已领券" ([bool]($mine | Where-Object { $_.id -eq $ucId -and $_.displayStatus -eq "UNUSED" }))

# ---------- 下单抵扣 ----------
$addr = Post "/addresses" @{ receiverName = "王五"; phone = "13800138000"; provinceCode = "GUANGDONG"; province = "广东省"; city = "惠州市"; district = "惠城区"; detail = "江北街道测试路 88 号"; isDefault = $true } $buyer
Post "/cart/items" @{ skuId = $skuId; quantity = 2 } $buyer | Out-Null
$o = Post "/orders" @{ addressId = $addr.data.id; userCouponId = $ucId; buyerRemark = "阶段7优惠券冒烟" } $buyer
$orderId = $o.data.id
Check "订单商品金额 200.00、运费 7.00、优惠 20.00、应付 187.00" ((Num $o.data.goodsAmount) -eq 200 -and [bool]$o.data.coupon -and (Num $o.data.coupon.discountAmount) -eq 20 -and (Num $o.data.payableAmount) -eq 187)
$mineAfter = (GetApi "/coupons/mine?status=USED" $buyer).data | Where-Object { $_.id -eq $ucId }
Check "下单后优惠券状态变为 USED 且关联订单" ([bool]$mineAfter -and $mineAfter.orderId -eq $orderId)

# ---------- 取消退券 ----------
Post "/orders/$orderId/cancel" @{ reason = "阶段7冒烟取消" } $buyer | Out-Null
$mineBack = (GetApi "/coupons/mine?status=UNUSED" $buyer).data | Where-Object { $_.id -eq $ucId }
Check "取消订单后优惠券退回为 UNUSED" ([bool]$mineBack)
$noti = (GetApi "/notifications?page=1&size=10" $buyer).data.list
Check "站内通知生成提交/取消消息" ([bool]($noti | Where-Object { $_.title -eq "订单提交成功" }) -and [bool]($noti | Where-Object { $_.title -eq "订单已取消" }))
Check "未读通知数 > 0" ((GetApi "/notifications/unread-count" $buyer).data.count -gt 0)
Post "/notifications/read-all" @{} $buyer | Out-Null
Check "全部已读后未读数为 0" ((GetApi "/notifications/unread-count" $buyer).data.count -eq 0)

# ---------- 再次下单 -> 支付 -> 发货 -> 收货 -> 评价 ----------
Post "/cart/items" @{ skuId = $skuId; quantity = 2 } $buyer | Out-Null
$o2 = Post "/orders" @{ addressId = $addr.data.id; userCouponId = $ucId; buyerRemark = "阶段7评价冒烟" } $buyer
$orderId2 = $o2.data.id
Check "退回的券可再次下单抵扣（应付 187.00）" ((Num $o2.data.payableAmount) -eq 187)
Pay-WithWallet $buyer $admin $orderId2 | Out-Null
$detail = (GetApi "/orders/$orderId2" $buyer).data
$sub = $detail.subOrders | Where-Object { $_.shopId -eq $shopId }
$itemId = $sub.items[0].id
Post "/shops/$shopId/sub-orders/$($sub.id)/deliveries" @{ carrier = "顺丰速运"; trackingNo = "SF7$suffix"; items = @(@{ orderItemId = $itemId; quantity = 2 }) } $merchant | Out-Null
Check "未确认收货时评价被拒（400）" ((StatusOf "/orders/$orderId2/reviews" $buyer "Post" @{ items = @(@{ orderItemId = $itemId; rating = 5; content = "太早了" }) }) -eq 400)
Post "/orders/$orderId2/confirm-receipt" @{} $buyer | Out-Null
$rev = Post "/orders/$orderId2/reviews" @{ items = @(@{ orderItemId = $itemId; rating = 5; content = "质量很好，物流很快"; anonymous = $false }) } $buyer
$revId = $rev.data[0].id
Check "确认收货后评价成功（5 星）" ($revId -gt 0 -and $rev.data[0].rating -eq 5)
Check "重复评价被拒（400）" ((StatusOf "/orders/$orderId2/reviews" $buyer "Post" @{ items = @(@{ orderItemId = $itemId; rating = 4; content = "再评" }) }) -eq 400)
$pubRev = (GetApi "/mall/products/$spuId/reviews?page=1&size=10" $null).data
Check "商品公开评价列表包含评价且均分 5" ($pubRev.total -ge 1 -and (Num $pubRev.avgRating) -eq 5)
$reply = Post "/shops/$shopId/reviews/$revId/reply" @{ reply = "感谢支持，欢迎再次光临" } $merchant
Check "商家回复评价成功" ($reply.data.reply -like "感谢支持*")
Check "买家访问店铺评价管理返回 403" ((StatusOf "/shops/$shopId/reviews?page=1&size=10" $buyer) -eq 403)

# ---------- 营销活动 / 首页装修 / 统计 ----------
$actTitle = "阶段7满减活动-$suffix"
$act = Post "/admin/operation/activities" @{ title = $actTitle; type = "FULL_REDUCTION"; rule = @{ threshold = 100; reduce = 15 }; startAt = (NowStr -60); endAt = (NowStr 1440) } $admin
Check "创建营销活动成功" ($act.data.id -gt 0)
Check "公开活动列表包含新活动" ([bool]((GetApi "/mall/activities" $null).data | Where-Object { $_.id -eq $act.data.id }))
Post "/admin/operation/activities/$($act.data.id)/status" @{ status = "PAUSED" } $admin | Out-Null
Check "暂停活动后公开列表不再展示" (-not [bool]((GetApi "/mall/activities" $null).data | Where-Object { $_.id -eq $act.data.id }))

$homeTitle = "阶段7首页-$suffix"
Put "/admin/operation/home-config" @{ "home.banner_title" = $homeTitle; "home.notice" = "阶段7公告"; "home.banners" = '[{"title":"新人券","subtitle":"先领券再下单","link":"/coupons","color":"#ff7a45"}]' } $admin | Out-Null
$hc = (GetApi "/mall/home-content" $null).data
Check "首页装修保存后公开接口生效" ($hc.config."home.banner_title" -eq $homeTitle)
Check "非法 Banner JSON 被拒（400）" ((StatusOf "/admin/operation/home-config" $admin "Put" @{ "home.banners" = "not-json" }) -eq 400)
$stats = (GetApi "/admin/operation/stats" $admin).data
Check "运营统计返回 GMV/评价/券核销等指标" ($stats.gmv -ge 187 -and $stats.reviewCount -ge 1 -and $stats.couponUsed -ge 1 -and $null -ne $stats.topSpu)
Check "买家访问运营统计返回 403" ((StatusOf "/admin/operation/stats" $buyer) -eq 403)
Check "买家访问平台优惠券管理返回 403" ((StatusOf "/admin/operation/coupons" $buyer) -eq 403)

Write-Output ""
Write-Output "PHASE7 SMOKE RESULT: PASS=$pass FAIL=$fail"
if ($fail -gt 0) { exit 1 }