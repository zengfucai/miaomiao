$ErrorActionPreference = "Stop"
$base = "http://localhost:8080/api"
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$pass = 0
$fail = 0
$spuId = 0; $vSpuId = 0; $tplId = 0; $shopId = 0; $shop2Id = 0

function Check($name, $cond) {
    if ($cond) { $script:pass++; Write-Output "✅ $name" }
    else { $script:fail++; Write-Output "❌ $name" }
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
function PutApi($url, $body, $session) { return Invoke-Json "Put" $url $body $session }
function DeleteApi($url, $session) { return Invoke-Json "Delete" $url $null $session }
function GetApi($url, $session) { return Invoke-Json "Get" $url $null $session }
function StatusOf($url, $session, $method = "GET", $body = $null) {
    try { Invoke-Json $method $url $body $session | Out-Null; return 200 }
    catch {
        try { return [int]$_.Exception.Response.StatusCode.value__ } catch { return 0 }
    }
}
function Money($v) { return [decimal]([math]::Round([decimal]$v, 2)) }

$admin = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = "admin"; password = "Admin@123456" } $admin | Out-Null

# ---------- 准备：商家 / 两家店铺 / 运费模板 / 实体商品 + 卡密商品 ----------
$mName = "smoke_s4_m_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "阶段4商家"; roleType = "BUYER" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
$app = Post "/merchant/apply" @{ merchantName = "阶段4店铺主体$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000" } $merchant
Post "/admin/merchant-applications/$($app.data.id)/approve" @{} $admin | Out-Null
$shop = Post "/merchant/shops" @{ shopName = "阶段4冒烟店A$suffix" } $merchant
$shopId = $shop.data.id
Post "/admin/shops/$shopId/approve" @{} $admin | Out-Null
$shop2 = Post "/merchant/shops" @{ shopName = "阶段4冒烟店B$suffix" } $merchant
$shop2Id = $shop2.data.id
Post "/admin/shops/$shop2Id/approve" @{} $admin | Out-Null
Check "准备两家营业店铺 A=$shopId / B=$shop2Id" ($shopId -gt 0 -and $shop2Id -gt 0)

$tpl = Post "/shops/$shopId/freight-templates" @{
    name = "阶段4按件运费"; chargeType = "PIECE"; freeEnabled = $false
    rules = @(@{ regionCodes = "ALL"; firstUnit = 1; firstPrice = 5; additionalUnit = 1; additionalPrice = 2; freeEnabled = $false })
} $merchant
$tplId = $tpl.data.id

$pName = "阶段四冒烟实体$suffix"
$p = Post "/shops/$shopId/products" @{
    categoryId = 101; name = $pName; subtitle = "阶段四测试"; description = "实体商品描述"
    productType = "PHYSICAL"; freightTemplateId = $tplId; weightGrams = 500
    specDefs = @(@{ name = "颜色"; values = @("红", "蓝") })
    skus = @(
        @{ skuCode = "RED-$suffix"; spec = @{ "颜色" = "红" }; price = 19.9; originalPrice = 29.9; initialStock = 10 },
        @{ skuCode = "BLUE-$suffix"; spec = @{ "颜色" = "蓝" }; price = 29.9; initialStock = 5 }
    )
} $merchant
$spuId = $p.data.spu.id
$redSku = ($p.data.skus | Where-Object { $_.skuCode -eq "RED-$suffix" }).id
$blueSku = ($p.data.skus | Where-Object { $_.skuCode -eq "BLUE-$suffix" }).id
Post "/shops/$shopId/products/$spuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$spuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shopId/products/$spuId/publish" @{} $merchant | Out-Null

$vName = "阶段四冒烟卡密$suffix"
$v = Post "/shops/$shop2Id/products" @{
    categoryId = 502; name = $vName; productType = "VIRTUAL"; virtualDeliveryType = "CARD_KEY"; autoDelivery = $true
    skus = @(@{ skuCode = "VIP-$suffix"; price = 12; initialStock = 5 })
} $merchant
$vSpuId = $v.data.spu.id
$vSkuId = $v.data.skus[0].id
Post "/shops/$shop2Id/products/$vSpuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$vSpuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shop2Id/products/$vSpuId/skus/$vSkuId/cards/import" @{ cards = "S4A-$suffix`nS4B-$suffix`nS4C-$suffix" } $merchant | Out-Null
Post "/shops/$shop2Id/products/$vSpuId/publish" @{} $merchant | Out-Null
Check "实体与卡密商品上架完成 spu=$spuId/$vSpuId" ($spuId -gt 0 -and $vSpuId -gt 0)

# ---------- 买家账号 ----------
$bName = "smoke_s4_b_$suffix"
Post "/auth/register" @{ username = $bName; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $bName; password = "Passw0rd123" } $buyer | Out-Null
$b2Name = "smoke_s4_c_$suffix"
Post "/auth/register" @{ username = $b2Name; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer2 = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $b2Name; password = "Passw0rd123" } $buyer2 | Out-Null

# ---------- 收货地址 ----------
Check "未登录访问地址返回 401" ((StatusOf "/addresses" $null) -eq 401)
$addrA = Post "/addresses" @{ receiverName = "王五"; phone = "13800138000"; provinceCode = "GUANGDONG"; province = "广东省"; city = "惠州市"; district = "惠城区"; detail = "江北街道测试路 88 号"; isDefault = $false } $buyer
$addrAId = $addrA.data.id
Check "首条地址自动设为默认 id=$addrAId default=$($addrA.data.isDefault)" ($addrA.data.isDefault -eq $true)
$addrB = Post "/addresses" @{ receiverName = "李四"; phone = "13900139000"; provinceCode = "ZHEJIANG"; province = "浙江省"; city = "杭州市"; district = "西湖区"; detail = "文三路 100 号 2 栋"; isDefault = $true } $buyer
Check "第二条地址设为默认后唯一默认（列表首条=李四）" ((GetApi "/addresses" $buyer).data[0].receiverName -eq "李四")
Post "/addresses/$addrAId/default" @{} $buyer | Out-Null
$addrList = GetApi "/addresses" $buyer
Check "切换默认地址后首条=王五 default=$($addrList.data[0].isDefault)" ($addrList.data[0].receiverName -eq "王五" -and $addrList.data[0].isDefault -eq $true)
$addrUpd = PutApi "/addresses/$addrAId" @{ receiverName = "王五"; phone = "13800138000"; provinceCode = "GUANGDONG"; province = "广东省"; city = "惠州市"; district = "惠城区"; detail = "江北街道测试路 99 号 3 单元"; isDefault = $true } $buyer
Check "编辑地址成功，详细地址已更新" ($addrUpd.data.detail -like "*99 号 3 单元*")
Check "越权修改他人地址返回 404" ((StatusOf "/addresses/$addrAId" $buyer2 "PUT" @{ receiverName = "黑客"; phone = "13800138001"; province = "广东省"; city = "惠州市"; detail = "测试测试测试" }) -eq 404)
Check "越权删除他人地址返回 404" ((StatusOf "/addresses/$addrAId" $buyer2 "Delete") -eq 404)
Check "非法手机号地址返回 400" ((StatusOf "/addresses" $buyer "POST" @{ receiverName = "测试"; phone = "12345"; province = "广东省"; city = "惠州市"; detail = "测试地址 123 号" }) -eq 400)
DeleteApi "/addresses/$($addrB.data.id)" $buyer | Out-Null
Check "删除非默认地址后剩 1 条且默认仍为王五" ((GetApi "/addresses" $buyer).data.Count -eq 1)

# ---------- 结算预览 + 拆单创建 + 取消释放 ----------
Post "/cart/items" @{ skuId = $redSku; quantity = 2 } $buyer | Out-Null
Post "/cart/items" @{ skuId = $vSkuId; quantity = 1 } $buyer | Out-Null
$pv = Post "/orders/preview" @{ addressId = $addrAId } $buyer
Check "预览按地址计算：2 店铺 货款 51.80 运费 7.00 应付 58.80" ($pv.data.shopCount -eq 2 -and (Money $pv.data.totalGoodsAmount) -eq 51.8 -and (Money $pv.data.totalFreightAmount) -eq 7 -and (Money $pv.data.payableAmount) -eq 58.8)
Check "预览含地区码 GUANGDONG 与支付超时分钟数" ($pv.data.regionCode -eq "GUANGDONG" -and $pv.data.payTimeoutMinutes -ge 1)

$o1 = Post "/orders" @{ addressId = $addrAId; buyerRemark = "阶段4冒烟留言" } $buyer
$o1Id = $o1.data.id
Check "创建订单成功 orderNo=$($o1.data.orderNo) 状态=$($o1.data.status)" ($o1Id -gt 0 -and $o1.data.status -eq "PENDING_PAYMENT")
Check "多店铺拆成 2 个子订单且子订单号带序号" (@($o1.data.subOrders).Count -eq 2 -and $o1.data.subOrders[0].subOrderNo -like "*-01" -and $o1.data.subOrders[1].subOrderNo -like "*-02")
Check "订单金额 58.80、留言与收货人快照正确" ((Money $o1.data.payableAmount) -eq 58.8 -and $o1.data.buyerRemark -eq "阶段4冒烟留言" -and $o1.data.receiver.name -eq "王五")
$invRed = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
$invCard = (GetApi "/shops/$shop2Id/skus/$vSkuId/inventory" $merchant).data
Check "下单后库存预占：红 avail=$($invRed.available)/reserved=$($invRed.reserved)，卡密 avail=$($invCard.available)/reserved=$($invCard.reserved)" ($invRed.available -eq 8 -and $invRed.reserved -eq 2 -and $invCard.available -eq 4 -and $invCard.reserved -eq 1)
Check "下单后购物车已清空" ((GetApi "/cart" $buyer).data.itemCount -eq 0)
Check "越权查看他人订单返回 404" ((StatusOf "/orders/$o1Id" $buyer2) -eq 404)
Check "越权取消他人订单返回 404" ((StatusOf "/orders/$o1Id/cancel" $buyer2 "POST" @{}) -eq 404)

$o1c = Post "/orders/$o1Id/cancel" @{ reason = "冒烟测试取消" } $buyer
$invRed = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
$invCard = (GetApi "/shops/$shop2Id/skus/$vSkuId/inventory" $merchant).data
Check "取消订单后状态=$($o1c.data.status)，库存全部释放" ($o1c.data.status -eq "CANCELLED" -and $invRed.available -eq 10 -and $invRed.reserved -eq 0 -and $invCard.available -eq 5 -and $invCard.reserved -eq 0)
Check "已取消订单不可支付/不可重复取消" ((StatusOf "/orders/$o1Id/pay/mock" $buyer "POST" @{}) -eq 400 -and (StatusOf "/orders/$o1Id/cancel" $buyer "POST" @{}) -eq 400)

# ---------- 模拟支付 + 卡密发放 ----------
Post "/cart/items" @{ skuId = $redSku; quantity = 1 } $buyer | Out-Null
Post "/cart/items" @{ skuId = $vSkuId; quantity = 2 } $buyer | Out-Null
$o2 = Post "/orders" @{ addressId = $addrAId } $buyer
$o2Id = $o2.data.id
$paid = Post "/orders/$o2Id/pay/mock" @{} $buyer
$invRed = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
$invCard = (GetApi "/shops/$shop2Id/skus/$vSkuId/inventory" $merchant).data
Check "模拟支付成功：状态=$($paid.data.status) 方式=$($paid.data.paymentMethod) 实付=$($paid.data.paidAmount)" ($paid.data.status -eq "PAID" -and $paid.data.paymentMethod -eq "MOCK" -and (Money $paid.data.paidAmount) -eq 48.9)
$cardItems = @($paid.data.subOrders | ForEach-Object { $_.items } | Where-Object { $_.productType -eq "VIRTUAL" })
Check "支付后卡密发放 2 张：$($cardItems[0].cards.cardContent -join ',')" ($cardItems[0].cards.Count -eq 2 -and $cardItems[0].cards[0].cardContent -like "S4*")
Check "支付后库存转已售：红 avail=$($invRed.available)/sold=$($invRed.sold)，卡密 avail=$($invCard.available)/sold=$($invCard.sold)" ($invRed.available -eq 9 -and $invRed.sold -eq 1 -and $invCard.available -eq 3 -and $invCard.sold -eq 2)
Check "所有子订单状态均为 PAID" (@($paid.data.subOrders | Where-Object { $_.status -ne "PAID" }).Count -eq 0)
Check "重复模拟支付返回 400" ((StatusOf "/orders/$o2Id/pay/mock" $buyer "POST" @{}) -eq 400)
Check "已支付订单不可取消 400" ((StatusOf "/orders/$o2Id/cancel" $buyer "POST" @{}) -eq 400)

# ---------- 线下转账：提交 / 驳回 / 重提 / 通过 ----------
Post "/cart/items" @{ skuId = $blueSku; quantity = 1 } $buyer | Out-Null
$o3 = Post "/orders" @{ addressId = $addrAId } $buyer
$o3Id = $o3.data.id
Check "线下转账订单应付 34.90（29.90 + 5.00 运费）" ((Money $o3.data.payableAmount) -eq 34.9)
$offInfo = GetApi "/payments/offline-info" $buyer
Check "线下转账收款信息可读取（户名/账号/银行/提示齐全）" ([bool]$offInfo.data.accountName -and [bool]$offInfo.data.accountNo -and [bool]$offInfo.data.bankName -and [bool]$offInfo.data.tip)
Check "转账金额不一致返回 400" ((StatusOf "/orders/$o3Id/pay/offline" $buyer "POST" @{ payerName = "王五"; transferNo = "TXN-$suffix-BAD"; amount = 30 }) -eq 400)
$sub1 = Post "/orders/$o3Id/pay/offline" @{ payerName = "王五"; transferNo = "TXN-$suffix-001"; remark = "手机银行转账"; amount = 34.9 } $buyer
$payId1 = $sub1.data.payments[0].id
Check "提交线下转账凭证：订单=$($sub1.data.status) 支付单=$($sub1.data.payments[0].status)" ($sub1.data.status -eq "PAYMENT_REVIEW" -and $sub1.data.payments[0].status -eq "PENDING")
Check "审核中不可重复提交/取消/模拟支付" ((StatusOf "/orders/$o3Id/pay/offline" $buyer "POST" @{ payerName = "王五"; transferNo = "TXN-X-2"; amount = 34.9 }) -eq 400 -and (StatusOf "/orders/$o3Id/cancel" $buyer "POST" @{}) -eq 400 -and (StatusOf "/orders/$o3Id/pay/mock" $buyer "POST" @{}) -eq 400)
Check "普通买家访问平台审核列表返回 403" ((StatusOf "/admin/payments/offline" $buyer) -eq 403)
$pendingList = GetApi "/admin/payments/offline?status=PENDING&size=100" $admin
$hitPay = @($pendingList.data.list | Where-Object { $_.id -eq $payId1 }).Count
Check "平台待审核列表包含该支付单（$hitPay）" ($hitPay -eq 1)

$rej = Post "/admin/payments/offline/$payId1/reject" @{ reason = "未查询到对应金额到账" } $admin
Check "平台驳回后订单回到待支付：$($rej.data.status) 支付记录=$($rej.data.payments[0].status)" ($rej.data.status -eq "PENDING_PAYMENT" -and $rej.data.payments[0].status -eq "FAILED")
$sub2 = Post "/orders/$o3Id/pay/offline" @{ payerName = "王五"; transferNo = "TXN-$suffix-002"; amount = 34.9 } $buyer
$payId2 = $sub2.data.payments[0].id
Check "重新提交转账凭证成功 paymentId=$payId2 状态=$($sub2.data.status)" ($sub2.data.status -eq "PAYMENT_REVIEW" -and $payId2 -ne $payId1)
$appr = Post "/admin/payments/offline/$payId2/approve" @{} $admin
$invBlue = (GetApi "/shops/$shopId/skus/$blueSku/inventory" $merchant).data
Check "平台确认到账后订单已支付，子订单全 PAID，蓝色库存转已售（avail=$($invBlue.available)/sold=$($invBlue.sold)）" ($appr.data.status -eq "PAID" -and @($appr.data.subOrders | Where-Object { $_.status -ne "PAID" }).Count -eq 0 -and $invBlue.available -eq 4 -and $invBlue.sold -eq 1)
Check "重复审核返回 400" ((StatusOf "/admin/payments/offline/$payId2/approve" $admin "POST" @{}) -eq 400)

# ---------- 订单列表/搜索/过滤 ----------
$allOrders = GetApi "/orders?page=1&size=10" $buyer
Check "我的订单共 3 笔（$($allOrders.data.total)）" ($allOrders.data.total -eq 3)
$paidOrders = GetApi "/orders?status=PAID&page=1&size=10" $buyer
Check "状态过滤 PAID 共 2 笔" ($paidOrders.data.total -eq 2)
$kwHit = GetApi "/orders?keyword=$($o2.data.orderNo)" $buyer
Check "订单号搜索精确命中 1 笔" ($kwHit.data.total -eq 1 -and $kwHit.data.list[0].id -eq $o2Id)

# ---------- 库存占用与取消释放（HTTP） ----------
Post "/cart/items" @{ skuId = $redSku; quantity = 9 } $buyer | Out-Null
$o4 = Post "/orders" @{ addressId = $addrAId } $buyer
$o4Id = $o4.data.id
Check "红库存 9 件全部被新订单预占，其他买家加购 1 件被拦截 400" ((StatusOf "/cart/items" $buyer2 "POST" @{ skuId = $redSku; quantity = 1 }) -eq 400)
Post "/orders/$o4Id/cancel" @{} $buyer | Out-Null
Check "取消占单后其他买家可加购红 1 件" ((StatusOf "/cart/items" $buyer2 "POST" @{ skuId = $redSku; quantity = 1 }) -eq 200)

# ---------- 清理冒烟数据 ----------
$mysql = "D:\DevelopmentEnvironment\MySQL\MySQLServer8.0\bin\mysql.exe"
$sql = @"
SET FOREIGN_KEY_CHECKS=0;
DELETE FROM order_card WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM payment_record WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM order_status_log WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM order_item WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM order_sub WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name'));
DELETE FROM user_address WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name'));
DELETE FROM cart_item WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name'));
DELETE FROM inventory_flow WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM inventory_reservation WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM card_key WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM sku_inventory WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM product_review_record WHERE spu_id IN ($spuId,$vSpuId);
DELETE FROM product_sku WHERE spu_id IN ($spuId,$vSpuId);
DELETE FROM product_spu WHERE id IN ($spuId,$vSpuId);
DELETE FROM freight_rule WHERE template_id = $tplId;
DELETE FROM freight_template WHERE id = $tplId;
DELETE FROM shop WHERE id IN ($shopId,$shop2Id);
DELETE FROM merchant WHERE merchant_name = '阶段4店铺主体$suffix';
DELETE FROM sys_user WHERE username IN ('$mName','$bName','$b2Name');
SET FOREIGN_KEY_CHECKS=1;
"@
$prevErr = $ErrorActionPreference; $ErrorActionPreference = "Continue"; & $mysql -uroot -p123456 miaomiao -e $sql 2>$null; $ErrorActionPreference = $prevErr
Write-Output "清理脚本执行完成（退出码 $LASTEXITCODE）"
Write-Output "==== 阶段4冒烟结果：通过 $pass 项，失败 $fail 项 ===="
if ($fail -gt 0) { exit 1 }