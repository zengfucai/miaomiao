$ErrorActionPreference = "Stop"
$base = "http://localhost:8080/api"
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$pass = 0
$fail = 0
$mysql = "D:\DevelopmentEnvironment\MySQL\MySQLServer8.0\bin\mysql.exe"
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
function GetApi($url, $session) { return Invoke-Json "Get" $url $null $session }
function StatusOf($url, $session, $method = "GET", $body = $null) {
    try { Invoke-Json $method $url $body $session | Out-Null; return 200 }
    catch {
        try { return [int]$_.Exception.Response.StatusCode.value__ } catch { return 0 }
    }
}
function Money($v) { return [decimal]([math]::Round([decimal]$v, 2)) }
function ExecSql($sql) {
    $prev = $ErrorActionPreference; $ErrorActionPreference = "Continue"
    & $mysql -uroot -p123456 --default-character-set=utf8mb4 miaomiao -e $sql 2>$null | Out-Null
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prev
    return $code
}

$admin = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = "admin"; password = "Admin@123456" } $admin | Out-Null

# ---------- 准备：商家 / 两家店铺 / 运费模板 / 实体商品 + 卡密商品 ----------
$mName = "s5m_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "阶段5商家"; roleType = "BUYER" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
$app = Post "/merchant/apply" @{ merchantName = "阶段5店铺主体$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000" } $merchant
Post "/admin/merchant-applications/$($app.data.id)/approve" @{} $admin | Out-Null
$shop = Post "/merchant/shops" @{ shopName = "阶段5冒烟店A$suffix" } $merchant
$shopId = $shop.data.id
Post "/admin/shops/$shopId/approve" @{} $admin | Out-Null
$shop2 = Post "/merchant/shops" @{ shopName = "阶段5冒烟店B$suffix" } $merchant
$shop2Id = $shop2.data.id
Post "/admin/shops/$shop2Id/approve" @{} $admin | Out-Null
Check "准备两家营业店铺 A=$shopId / B=$shop2Id" ($shopId -gt 0 -and $shop2Id -gt 0)

$tpl = Post "/shops/$shopId/freight-templates" @{
    name = "阶段5按件运费"; chargeType = "PIECE"; freeEnabled = $false
    rules = @(@{ regionCodes = "ALL"; firstUnit = 1; firstPrice = 5; additionalUnit = 1; additionalPrice = 2; freeEnabled = $false })
} $merchant
$tplId = $tpl.data.id

$pName = "阶段五冒烟实体$suffix"
$p = Post "/shops/$shopId/products" @{
    categoryId = 101; name = $pName; subtitle = "阶段五测试"; description = "实体商品描述"
    productType = "PHYSICAL"; freightTemplateId = $tplId; weightGrams = 500
    specDefs = @(@{ name = "颜色"; values = @("红", "蓝") })
    skus = @(
        @{ skuCode = "RED-$suffix"; spec = @{ "颜色" = "红" }; price = 20; originalPrice = 30; initialStock = 10 },
        @{ skuCode = "BLUE-$suffix"; spec = @{ "颜色" = "蓝" }; price = 30; originalPrice = 40; initialStock = 5 }
    )
} $merchant
$spuId = $p.data.spu.id
$redSku = ($p.data.skus | Where-Object { $_.skuCode -eq "RED-$suffix" }).id
$blueSku = ($p.data.skus | Where-Object { $_.skuCode -eq "BLUE-$suffix" }).id
Post "/shops/$shopId/products/$spuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$spuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shopId/products/$spuId/publish" @{} $merchant | Out-Null

$vName = "阶段五冒烟卡密$suffix"
$v = Post "/shops/$shop2Id/products" @{
    categoryId = 502; name = $vName; productType = "VIRTUAL"; virtualDeliveryType = "CARD_KEY"; autoDelivery = $true
    skus = @(@{ skuCode = "VIP-$suffix"; price = 12; initialStock = 5 })
} $merchant
$vSpuId = $v.data.spu.id
$vSkuId = $v.data.skus[0].id
Post "/shops/$shop2Id/products/$vSpuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$vSpuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shop2Id/products/$vSpuId/skus/$vSkuId/cards/import" @{ cards = "S5A-$suffix`nS5B-$suffix`nS5C-$suffix" } $merchant | Out-Null
Post "/shops/$shop2Id/products/$vSpuId/publish" @{} $merchant | Out-Null
Check "实体与卡密商品上架完成 spu=$spuId/$vSpuId" ($spuId -gt 0 -and $vSpuId -gt 0)

# ---------- 买家账号与地址 ----------
$bName = "s5b_$suffix"
Post "/auth/register" @{ username = $bName; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $bName; password = "Passw0rd123" } $buyer | Out-Null
$b2Name = "s5c_$suffix"
Post "/auth/register" @{ username = $b2Name; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer2 = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $b2Name; password = "Passw0rd123" } $buyer2 | Out-Null
$addr = Post "/addresses" @{ receiverName = "王五"; phone = "13800138000"; provinceCode = "GUANGDONG"; province = "广东省"; city = "惠州市"; district = "惠城区"; detail = "江北街道测试路 88 号"; isDefault = $true } $buyer
$addrId = $addr.data.id

# ---------- 订单 A：多包裹发货 / 虚拟交付 / 确认收货 / 仅退款驳回→平台介入→支持 ----------
Post "/cart/items" @{ skuId = $redSku; quantity = 2 } $buyer | Out-Null
Post "/cart/items" @{ skuId = $vSkuId; quantity = 1 } $buyer | Out-Null
$oA = Post "/orders" @{ addressId = $addrId; buyerRemark = "阶段5冒烟A" } $buyer
$oAId = $oA.data.id
$payA = Post "/orders/$oAId/pay/mock" @{} $buyer
$dA = (GetApi "/orders/$oAId" $buyer).data
$subPhysA = $dA.subOrders | Where-Object { $_.shopId -eq $shopId }
$subCardA = $dA.subOrders | Where-Object { $_.shopId -eq $shop2Id }
$itemPhysA = $subPhysA.items[0]
$itemCardA = $subCardA.items[0]
Check "订单A支付成功（状态=$($dA.status)），实体子单 PAID、卡密子单 PAID" ($payA.data.status -eq "PAID" -and $subPhysA.status -eq "PAID" -and $subCardA.status -eq "PAID")
Check "虚拟商品支付后生成交付记录：$($itemCardA.virtualDelivery.deliveryContent)" ([bool]$itemCardA.virtualDelivery -and $itemCardA.virtualDelivery.status -eq "DELIVERED" -and $itemCardA.virtualDelivery.deliveryContent -like "*卡密已发放*")
Check "卡密商品仍发放卡密 1 张且不可申请售后（canApplyAftersale=false）" (@($itemCardA.cards).Count -eq 1 -and $itemCardA.canApplyAftersale -eq $false)
Check "实体商品可申请售后（canApplyAftersale=true）" ($itemPhysA.canApplyAftersale -eq $true)

$subList = GetApi "/shops/$shopId/sub-orders?status=PAID&page=1&size=20" $merchant
$hitSub = @($subList.data.list | Where-Object { $_.id -eq $subPhysA.id }).Count
Check "商家子订单列表含待发货子单（status=PAID 命中 $hitSub）" ($hitSub -eq 1)
Check "买家访问商家履约接口返回 403" ((StatusOf "/shops/$shopId/sub-orders" $buyer) -eq 403)

# 第一批：发 1 件（顺丰）
$ship1 = Post "/shops/$shopId/sub-orders/$($subPhysA.id)/deliveries" @{
    carrier = "顺丰速运"; trackingNo = "SF$suffix-1"; remark = "第一批包裹"
    items = @(@{ orderItemId = $itemPhysA.id; quantity = 1 })
} $merchant
$dA1 = (GetApi "/orders/$oAId" $buyer).data
$subPhysA1 = $dA1.subOrders | Where-Object { $_.id -eq $subPhysA.id }
$itemPhysA1 = $subPhysA1.items[0]
Check "第一次发货 1 件：生成包裹 $($ship1.data.deliveries[0].deliveryNo) 与轨迹，子单仍待发货（已发 $($itemPhysA1.shippedQuantity)/2）" (@($subPhysA1.deliveries).Count -eq 1 -and $subPhysA1.deliveries[0].deliveryNo -like "DL*" -and @($subPhysA1.deliveries[0].traces).Count -ge 1 -and $subPhysA1.status -eq "PAID" -and $itemPhysA1.shippedQuantity -eq 1)
Check "超发 2 件被拦截返回 400" ((StatusOf "/shops/$shopId/sub-orders/$($subPhysA.id)/deliveries" $merchant "POST" @{ carrier = "顺丰速运"; trackingNo = "SF-BAD"; items = @(@{ orderItemId = $itemPhysA.id; quantity = 2 }) }) -eq 400)
Check "其他买家/非商家越权发货返回 403" ((StatusOf "/shops/$shopId/sub-orders/$($subPhysA.id)/deliveries" $buyer2 "POST" @{ carrier = "顺丰速运"; trackingNo = "SF-X"; items = @(@{ orderItemId = $itemPhysA.id; quantity = 1 }) }) -eq 403)

# 第二批：发剩余 1 件（圆通）
$ship2 = Post "/shops/$shopId/sub-orders/$($subPhysA.id)/deliveries" @{
    carrier = "圆通速递"; trackingNo = "YT$suffix-2"; remark = "第二批包裹"
    items = @(@{ orderItemId = $itemPhysA.id; quantity = 1 })
} $merchant
$dA2 = (GetApi "/orders/$oAId" $buyer).data
$subPhysA2 = $dA2.subOrders | Where-Object { $_.id -eq $subPhysA.id }
Check "分批发货完成：共 2 个不同物流包裹，子单变为 SHIPPED，可确认收货" (@($subPhysA2.deliveries).Count -eq 2 -and $subPhysA2.deliveries[0].carrier -ne $subPhysA2.deliveries[1].carrier -and $subPhysA2.status -eq "SHIPPED" -and $subPhysA2.canConfirmReceipt -eq $true)
Check "包裹轨迹含发货节点「商家已发货，包裹等待顺丰速运揽收」" (@($subPhysA2.deliveries | Where-Object { $_.carrier -eq "顺丰速运" })[0].traces[0].description -like "*商家已发货*")

# 确认收货
$cfm = Post "/orders/$oAId/confirm-receipt" @{ subOrderId = $subPhysA.id } $buyer
$dA3 = (GetApi "/orders/$oAId" $buyer).data
$subPhysA3 = $dA3.subOrders | Where-Object { $_.id -eq $subPhysA.id }
Check "买家确认收货：子单 COMPLETED，包裹已签收并追加轨迹" ($subPhysA3.status -eq "COMPLETED" -and @($subPhysA3.deliveries | Where-Object { $_.status -ne "DELIVERED" }).Count -eq 0 -and @($subPhysA3.deliveries[0].traces).Count -ge 2)
Check "重复确认收货返回 400" ((StatusOf "/orders/$oAId/confirm-receipt" $buyer "POST" @{ subOrderId = $subPhysA.id }) -eq 400)

# 卡密售后拦截
Check "卡密商品申请售后被拒绝 400" ((StatusOf "/orders/$oAId/aftersales" $buyer "POST" @{ orderItemId = $itemCardA.id; type = "REFUND_ONLY"; quantity = 1; reason = "卡密不想要了" }) -eq 400)

# 实体仅退款 → 商家驳回 → 平台介入 → 平台支持
$asA1 = Post "/orders/$oAId/aftersales" @{ orderItemId = $itemPhysA.id; type = "REFUND_ONLY"; quantity = 1; reason = "商品有瑕疵"; description = "收到后发现划痕"; evidence = "已拍照留存" } $buyer
$asA1Id = $asA1.data.id
Check "申请仅退款成功：$($asA1.data.afterSaleNo) 状态=$($asA1.data.status) 退款=¥$($asA1.data.refundAmount)" ($asA1Id -gt 0 -and $asA1.data.status -eq "PENDING" -and (Money $asA1.data.refundAmount) -eq 20)
Check "同一商品活跃售后占用数量，超出剩余可申请数量被拒绝 400" ((StatusOf "/orders/$oAId/aftersales" $buyer "POST" @{ orderItemId = $itemPhysA.id; type = "REFUND_ONLY"; quantity = 2; reason = "重复申请" }) -eq 400)
$asA1List = GetApi "/shops/$shopId/aftersales?status=PENDING&page=1&size=20" $merchant
Check "商家售后列表含该待处理售后" (@($asA1List.data.list | Where-Object { $_.id -eq $asA1Id }).Count -eq 1)
$asA1Rej = Post "/shops/$shopId/aftersales/$asA1Id/reject" @{ reason = "商品已使用影响二次销售" } $merchant
Check "商家驳回售后：状态=$($asA1Rej.data.status)，原因=$($asA1Rej.data.rejectReason)" ($asA1Rej.data.status -eq "REJECTED" -and $asA1Rej.data.rejectReason -eq "商品已使用影响二次销售")
$asA1Plat = Post "/aftersales/$asA1Id/platform-intervene" @{ reason = "商品收到即破损，商家拒绝不合理" } $buyer
Check "买家申请平台介入：状态=$($asA1Plat.data.status)" ($asA1Plat.data.status -eq "PLATFORM")
Check "普通买家访问平台售后列表返回 403" ((StatusOf "/admin/aftersales" $buyer) -eq 403)
$admList = GetApi "/admin/aftersales?status=PLATFORM&page=1&size=20" $admin
Check "平台介入列表含该售后单" (@($admList.data.list | Where-Object { $_.id -eq $asA1Id }).Count -eq 1)
$admDetail = GetApi "/admin/aftersales/$asA1Id" $admin
Check "平台售后详情含状态流转日志（$($admDetail.data.logs.Count) 条）" (@($admDetail.data.logs).Count -ge 3)
$admResolve = Post "/admin/aftersales/$asA1Id/resolve" @{ result = "APPROVE"; remark = "核实买家凭证有效，支持退款" } $admin
Check "平台支持买家：售后单 REFUNDED，生成退款记录" ($admResolve.data.status -eq "REFUNDED" -and @($admResolve.data.refunds).Count -eq 1 -and $admResolve.data.refunds[0].refundNo -like "RF*" -and (Money $admResolve.data.refunds[0].amount) -eq 20)
$dA4 = (GetApi "/orders/$oAId" $buyer).data
$itemPhysA4 = ($dA4.subOrders | Where-Object { $_.id -eq $subPhysA.id }).items[0]
Check "订单详情同步：商品已退 1 件/¥20，订单退款记录 1 条，包裹已签收不额外回补库存" ($itemPhysA4.refundedQuantity -eq 1 -and (Money $itemPhysA4.refundedAmount) -eq 20 -and @($dA4.refunds).Count -eq 1)
$invRedA = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
Check "已发货仅退款不回补库存：红 avail=$($invRedA.available)/sold=$($invRedA.sold)" ($invRedA.available -eq 8 -and $invRedA.sold -eq 2)
$myAsA = GetApi "/aftersales?status=REFUNDED&page=1&size=20" $buyer
Check "买家售后列表按 REFUNDED 过滤命中该单" (@($myAsA.data.list | Where-Object { $_.id -eq $asA1Id }).Count -eq 1)
Check "已退款售后单不可撤销 400" ((StatusOf "/aftersales/$asA1Id/cancel" $buyer "POST" @{}) -eq 400)

# ---------- 订单 B：撤销售后后重新申请仅退款，商家同意立即退款，全额退款订单变 REFUNDED 且回补库存 ----------
Post "/cart/items" @{ skuId = $redSku; quantity = 1 } $buyer | Out-Null
$oB = Post "/orders" @{ addressId = $addrId; buyerRemark = "阶段5冒烟B" } $buyer
$oBId = $oB.data.id
Post "/orders/$oBId/pay/mock" @{} $buyer | Out-Null
$dB = (GetApi "/orders/$oBId" $buyer).data
$subB = $dB.subOrders | Where-Object { $_.shopId -eq $shopId }
$itemB = $subB.items[0]
$asB1 = Post "/orders/$oBId/aftersales" @{ orderItemId = $itemB.id; type = "REFUND_ONLY"; quantity = 1; reason = "不想要了" } $buyer
$asB1Cancel = Post "/aftersales/$($asB1.data.id)/cancel" @{} $buyer
Check "买家撤销售后：状态=$($asB1Cancel.data.status)" ($asB1Cancel.data.status -eq "CANCELLED")
$asB2 = Post "/orders/$oBId/aftersales" @{ orderItemId = $itemB.id; type = "REFUND_ONLY"; quantity = 1; reason = "不想要了，重新申请" } $buyer
$asB2Id = $asB2.data.id
$asB2Appr = Post "/shops/$shopId/aftersales/$asB2Id/approve" @{ remark = "同意退款" } $merchant
Check "商家同意仅退款：售后单立即 REFUNDED，退款=¥$($asB2Appr.data.refundAmount)" ($asB2Appr.data.status -eq "REFUNDED" -and (Money $asB2Appr.data.refundAmount) -eq 20 -and @($asB2Appr.data.refunds).Count -eq 1)
$dB2 = (GetApi "/orders/$oBId" $buyer).data
$subB2 = $dB2.subOrders | Where-Object { $_.id -eq $subB.id }
Check "子单全部退款→子单/总订单均为 REFUNDED，订单已退款金额 ¥20" ($subB2.status -eq "REFUNDED" -and $dB2.status -eq "REFUNDED" -and (Money $dB2.refundedAmount) -eq 20 -and @($dB2.refunds).Count -eq 1)
$invRedB = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
Check "未发货仅退款回补可售库存：红 avail=$($invRedB.available)/sold=$($invRedB.sold)" ($invRedB.available -eq 8 -and $invRedB.sold -eq 2)

# ---------- 订单 C：退货退款 + 换货（含平台介入支持换货） ----------
Post "/cart/items" @{ skuId = $redSku; quantity = 2 } $buyer | Out-Null
$oC = Post "/orders" @{ addressId = $addrId; buyerRemark = "阶段5冒烟C" } $buyer
$oCId = $oC.data.id
Post "/orders/$oCId/pay/mock" @{} $buyer | Out-Null
$dC = (GetApi "/orders/$oCId" $buyer).data
$subC = $dC.subOrders | Where-Object { $_.shopId -eq $shopId }
$itemC = $subC.items[0]
$invRedC0 = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
Check "订单C支付后库存净减 2：红 avail=$($invRedC0.available)/sold=$($invRedC0.sold)" ($invRedC0.available -eq 6 -and $invRedC0.sold -eq 4)

# 退货退款
$asC1 = Post "/orders/$oCId/aftersales" @{ orderItemId = $itemC.id; type = "RETURN_REFUND"; quantity = 1; reason = "尺寸不合适"; description = "未拆封" } $buyer
$asC1Id = $asC1.data.id
$c1Appr = Post "/shops/$shopId/aftersales/$asC1Id/approve" @{} $merchant
Check "商家同意退货退款：状态=$($c1Appr.data.status)（待买家退货）" ($c1Appr.data.status -eq "WAIT_RETURN")
Check "待买家退货阶段商家确认收货被拒绝 400" ((StatusOf "/shops/$shopId/aftersales/$asC1Id/confirm-return" $merchant "POST" @{}) -eq 400)
$c1Ship = Post "/aftersales/$asC1Id/return-shipment" @{ returnCarrier = "顺丰速运"; returnTrackingNo = "RT$suffix-1" } $buyer
Check "买家填写退货物流：状态=$($c1Ship.data.status)，单号=$($c1Ship.data.returnTrackingNo)" ($c1Ship.data.status -eq "RETURNED" -and $c1Ship.data.returnTrackingNo -eq "RT$suffix-1")
$c1Confirm = Post "/shops/$shopId/aftersales/$asC1Id/confirm-return" @{ remark = "已收到退货并验货" } $merchant
Check "商家确认收货：退货退款完成，售后单 REFUNDED，退款=¥$($c1Confirm.data.refundAmount)" ($c1Confirm.data.status -eq "REFUNDED" -and (Money $c1Confirm.data.refundAmount) -eq 20 -and @($c1Confirm.data.refunds).Count -eq 1)
$invRedC1 = (GetApi "/shops/$shopId/skus/$redSku/inventory" $merchant).data
Check "退货退款回补库存 1 件：红 avail=$($invRedC1.available)/sold=$($invRedC1.sold)" ($invRedC1.available -eq 7 -and $invRedC1.sold -eq 3)

# 换货：商家驳回→平台介入→平台支持换货→买家退货→商家确认并登记换货物流
$asC2 = Post "/orders/$oCId/aftersales" @{ orderItemId = $itemC.id; type = "EXCHANGE"; quantity = 1; reason = "想换个颜色"; description = "换成蓝色" } $buyer
$asC2Id = $asC2.data.id
Check "申请换货成功：退款金额为 0，状态 PENDING" ($asC2Id -gt 0 -and (Money $asC2.data.refundAmount) -eq 0 -and $asC2.data.status -eq "PENDING")
$c2Rej = Post "/shops/$shopId/aftersales/$asC2Id/reject" @{ reason = "换货需先联系客服登记" } $merchant
Check "商家驳回换货：状态=$($c2Rej.data.status)" ($c2Rej.data.status -eq "REJECTED")
Post "/aftersales/$asC2Id/platform-intervene" @{ reason = "商家未提前告知换货流程" } $buyer | Out-Null
$c2Resolve = Post "/admin/aftersales/$asC2Id/resolve" @{ result = "APPROVE"; remark = "支持买家换货申请" } $admin
Check "平台支持换货：状态=$($c2Resolve.data.status)（待买家退货）" ($c2Resolve.data.status -eq "WAIT_RETURN")
Post "/aftersales/$asC2Id/return-shipment" @{ returnCarrier = "圆通速递"; returnTrackingNo = "RT$suffix-2" } $buyer | Out-Null
Check "换货未填新物流单号时商家确认被拒绝 400" ((StatusOf "/shops/$shopId/aftersales/$asC2Id/confirm-return" $merchant "POST" @{ remark = "缺物流" }) -eq 400)
$c2Confirm = Post "/shops/$shopId/aftersales/$asC2Id/confirm-return" @{ remark = "已重新寄出"; exchangeCarrier = "顺丰速运"; exchangeTrackingNo = "EX$suffix-1" } $merchant
Check "商家确认换货并登记新物流：状态=$($c2Confirm.data.status)，换货单号=$($c2Confirm.data.exchangeTrackingNo)" ($c2Confirm.data.status -eq "EXCHANGED" -and $c2Confirm.data.exchangeCarrier -eq "顺丰速运" -and $c2Confirm.data.exchangeTrackingNo -eq "EX$suffix-1")
$dC2 = (GetApi "/orders/$oCId" $buyer).data
$itemC2 = ($dC2.subOrders | Where-Object { $_.id -eq $subC.id }).items[0]
Check "订单C详情：商品关联 2 条售后（退货退款/换货），退款记录 1 条（换货不产生退款）" (@($itemC2.aftersales).Count -eq 2 -and @($dC2.refunds).Count -eq 1 -and $itemC2.refundedQuantity -eq 1)
$allMyAs = GetApi "/aftersales?page=1&size=50" $buyer
Check "买家售后列表累计 5 条（含已撤销 1 条）" ($allMyAs.data.total -eq 5)

# ---------- 订单 D：支付→发货→超期后自动确认收货任务 ----------
Post "/cart/items" @{ skuId = $blueSku; quantity = 1 } $buyer | Out-Null
$oD = Post "/orders" @{ addressId = $addrId; buyerRemark = "阶段5冒烟D自动确认" } $buyer
$oDId = $oD.data.id
Post "/orders/$oDId/pay/mock" @{} $buyer | Out-Null
$dD = (GetApi "/orders/$oDId" $buyer).data
$subD = $dD.subOrders | Where-Object { $_.shopId -eq $shopId }
$itemD = $subD.items[0]
Post "/shops/$shopId/sub-orders/$($subD.id)/deliveries" @{ carrier = "中通快递"; trackingNo = "ZT$suffix-1"; items = @(@{ orderItemId = $itemD.id; quantity = 1 }) } $merchant | Out-Null
$dD1 = (GetApi "/orders/$oDId" $buyer).data
$subD1 = $dD1.subOrders | Where-Object { $_.id -eq $subD.id }
Check "订单D发货后子单 SHIPPED，主订单 SHIPPED" ($subD1.status -eq "SHIPPED" -and $dD1.status -eq "SHIPPED")
$sqlCode = ExecSql "UPDATE order_sub SET shipped_at = DATE_SUB(NOW(), INTERVAL 10 DAY) WHERE id = $($subD.id);"
Check "将订单D发货时间回拨 10 天（SQL 退出码 $sqlCode）" ($sqlCode -eq 0)
$autoOk = $false
$subD2 = $null
for ($i = 0; $i -lt 34; $i++) {
    Start-Sleep -Seconds 3
    $dD2 = (GetApi "/orders/$oDId" $buyer).data
    $subD2 = $dD2.subOrders | Where-Object { $_.id -eq $subD.id }
    if ($subD2.status -eq "COMPLETED") { $autoOk = $true; break }
}
$dD2 = (GetApi "/orders/$oDId" $buyer).data
$subD2 = $dD2.subOrders | Where-Object { $_.id -eq $subD.id }
Check "超期自动确认收货任务生效：子单 COMPLETED，主订单 $($dD2.status)" ($autoOk -and $subD2.status -eq "COMPLETED" -and $dD2.status -eq "COMPLETED")
Check "自动确认后包裹状态 DELIVERED 并写入自动确认轨迹" ($subD2.deliveries[0].status -eq "DELIVERED" -and @($subD2.deliveries[0].traces | Where-Object { $_.description -like "*自动确认*" }).Count -ge 1)

# ---------- 清理冒烟数据 ----------
$sql = @"
SET FOREIGN_KEY_CHECKS=0;
DELETE FROM aftersale_log WHERE after_sale_id IN (SELECT id FROM aftersale WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name'))));
DELETE FROM refund_record WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM aftersale WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM order_virtual_delivery WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
DELETE FROM order_logistics_trace WHERE delivery_id IN (SELECT id FROM order_delivery WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name'))));
DELETE FROM order_delivery_item WHERE delivery_id IN (SELECT id FROM order_delivery WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name'))));
DELETE FROM order_delivery WHERE order_id IN (SELECT id FROM order_main WHERE user_id IN (SELECT id FROM sys_user WHERE username IN ('$bName','$b2Name')));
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
DELETE FROM merchant WHERE merchant_name = '阶段5店铺主体$suffix';
DELETE FROM sys_user WHERE username IN ('$mName','$bName','$b2Name');
SET FOREIGN_KEY_CHECKS=1;
"@
$cleanCode = ExecSql $sql
Write-Output "清理脚本执行完成（退出码 $cleanCode）"
Write-Output "==== 阶段5冒烟结果：通过 $pass 项，失败 $fail 项 ===="
if ($fail -gt 0) { exit 1 }