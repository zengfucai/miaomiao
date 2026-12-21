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

# ---------- 准备：商家 / 两家店铺 / 运费模板 / 商品 ----------
$mName = "smoke_s3_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "阶段3商家"; roleType = "BUYER" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
$app = Post "/merchant/apply" @{ merchantName = "阶段3店铺主体$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000" } $merchant
Post "/admin/merchant-applications/$($app.data.id)/approve" @{} $admin | Out-Null
$shop = Post "/merchant/shops" @{ shopName = "阶段3冒烟店A$suffix" } $merchant
$shopId = $shop.data.id
Post "/admin/shops/$shopId/approve" @{} $admin | Out-Null
$shop2 = Post "/merchant/shops" @{ shopName = "阶段3冒烟店B$suffix" } $merchant
$shop2Id = $shop2.data.id
Post "/admin/shops/$shop2Id/approve" @{} $admin | Out-Null
Check "准备两家营业店铺 A=$shopId / B=$shop2Id" ($shopId -gt 0 -and $shop2Id -gt 0)

$tpl = Post "/shops/$shopId/freight-templates" @{
    name = "阶段3按件运费"; chargeType = "PIECE"; freeEnabled = $true; freeAmount = 99
    rules = @(
        @{ regionCodes = "ALL"; firstUnit = 1; firstPrice = 5; additionalUnit = 1; additionalPrice = 2; freeEnabled = $false },
        @{ regionCodes = "GUANGDONG"; firstUnit = 1; firstPrice = 8; additionalUnit = 1; additionalPrice = 3; freeEnabled = $true }
    )
} $merchant
$tplId = $tpl.data.id

$pName = "阶段三冒烟实体$suffix"
$pBody = @{
    categoryId = 101; name = $pName; subtitle = "阶段三测试"; description = "实体商品描述"
    productType = "PHYSICAL"; freightTemplateId = $tplId; weightGrams = 500
    specDefs = @(@{ name = "颜色"; values = @("红", "蓝") })
    skus = @(
        @{ skuCode = "RED-$suffix"; spec = @{ "颜色" = "红" }; price = 19.9; originalPrice = 29.9; initialStock = 10 },
        @{ skuCode = "BLUE-$suffix"; spec = @{ "颜色" = "蓝" }; price = 29.9; initialStock = 5 }
    )
}
$p = Post "/shops/$shopId/products" $pBody $merchant
$spuId = $p.data.spu.id
$redSku = ($p.data.skus | Where-Object { $_.skuCode -eq "RED-$suffix" }).id
$blueSku = ($p.data.skus | Where-Object { $_.skuCode -eq "BLUE-$suffix" }).id
Post "/shops/$shopId/products/$spuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$spuId/review" @{ approve = $true } $admin | Out-Null
$pub = Post "/shops/$shopId/products/$spuId/publish" @{} $merchant
Check "实体商品创建并上架 id=$spuId status=$($pub.data.spu.status)" ($pub.data.spu.status -eq "ON_SALE")

# 第二家店铺的虚拟卡密商品
$vName = "阶段三冒烟卡密$suffix"
$v = Post "/shops/$shop2Id/products" @{
    categoryId = 502; name = $vName; productType = "VIRTUAL"; virtualDeliveryType = "CARD_KEY"; autoDelivery = $true
    skus = @(@{ skuCode = "VIP-$suffix"; price = 12; initialStock = 5 })
} $merchant
$vSpuId = $v.data.spu.id
$vSkuId = $v.data.skus[0].id
Post "/shops/$shop2Id/products/$vSpuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$vSpuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shop2Id/products/$vSpuId/skus/$vSkuId/cards/import" @{ cards = "S3-A-$suffix`nS3-B-$suffix`nS3-C-$suffix" } $merchant | Out-Null
$vpub = Post "/shops/$shop2Id/products/$vSpuId/publish" @{} $merchant
Check "卡密商品上架 id=$vSpuId（3 张卡密）" ($vpub.data.spu.status -eq "ON_SALE")

# ---------- 首页聚合 ----------
$homeData = GetApi "/mall/home" $null
Check "首页站点名 = $($homeData.data.siteName)" ($homeData.data.siteName -eq "喵喵购物" -and $homeData.data.siteNameEn -eq "MiaoMiao Shopping")
Check "首页公告/热门词/Banner 配置齐全" ([bool]$homeData.data.bannerTitle -and [bool]$homeData.data.notice -and @($homeData.data.hotKeywords).Count -gt 0)
Check "首页分类树 >= 5 个顶级分类（$(@($homeData.data.categories).Count)）" (@($homeData.data.categories).Count -ge 5)
$hotHit = @($homeData.data.hotProducts | Where-Object { $_.id -eq $spuId }).Count
$newHit = @($homeData.data.newProducts | Where-Object { $_.id -eq $spuId }).Count
Check "首页热销/新品包含刚上架实体商品（热销命中 $hotHit / 新品命中 $newHit）" ($hotHit -ge 1 -and $newHit -ge 1)
$selfHit = @($homeData.data.shops | Where-Object { $_.shopType -eq "SELF" }).Count
Check "首页精选店铺包含平台自营店（SELF 命中 $selfHit）" ($selfHit -ge 1)

# ---------- 公开搜索 / 筛选 / 排序 ----------
$kw = [System.Uri]::EscapeDataString($pName)
$s1 = GetApi "/mall/products?keyword=$kw" $null
Check "关键词搜索命中 $($s1.data.total) 条，最低价=$($s1.data.list[0].minPrice) 最高价=$($s1.data.list[0].maxPrice)" ($s1.data.total -eq 1 -and (Money $s1.data.list[0].minPrice) -eq 19.9 -and (Money $s1.data.list[0].maxPrice) -eq 29.9)
$s2 = GetApi "/mall/products?shopId=$shopId&keyword=$([System.Uri]::EscapeDataString('阶段三冒烟'))" $null
Check "店铺+关键词过滤命中 $($s2.data.total) 条（仅本店 1 件实体商品）" ($s2.data.total -eq 1)
$s2b = GetApi "/mall/products?shopId=$shop2Id&keyword=$([System.Uri]::EscapeDataString('阶段三冒烟'))" $null
Check "第二家店铺关键词过滤命中 $($s2b.data.total) 条（虚拟商品）" ($s2b.data.total -eq 1)
$s3 = GetApi "/mall/products?keyword=$kw&minPrice=15&maxPrice=25" $null
Check "价格区间 15~25 过滤命中 $($s3.data.total) 条" ($s3.data.total -eq 1)
$s3b = GetApi "/mall/products?keyword=$kw&minPrice=25&maxPrice=40" $null
Check "价格区间 25~40 过滤命中 $($s3b.data.total) 条（按最低价 19.9 判断被排除）" ($s3b.data.total -eq 0)
$s4 = GetApi "/mall/products?keyword=$kw&sort=priceAsc" $null
Check "价格升序排序首条最低价 $($s4.data.list[0].minPrice)" ((Money $s4.data.list[0].minPrice) -eq 19.9)
Check "非法价格区间返回 400" ((StatusOf "/mall/products?minPrice=100&maxPrice=10" $null) -eq 400)

$detail = GetApi "/mall/products/$spuId" $null
Check "公开详情包含店铺 id=$($detail.data.shop.id) 与运费模板 id=$($detail.data.freightTemplate.id)" ($detail.data.shop.id -eq $shopId -and $detail.data.freightTemplate.id -eq $tplId)
Check "公开详情 skus=2 首个可用库存=$($detail.data.skus[0].available)" (@($detail.data.skus).Count -eq 2 -and $detail.data.skus[0].available -eq 10)
$vdetail = GetApi "/mall/products/$vSpuId" $null
Check "虚拟商品公开详情 cardKey=$($vdetail.data.cardKey) 可用数=$($vdetail.data.skus[0].available)（卡密 3 取小）" ($vdetail.data.cardKey -eq $true -and $vdetail.data.skus[0].available -eq 3)

$shopDetail = GetApi "/mall/shops/$shopId" $null
Check "公开店铺主页 shopName=$($shopDetail.data.shop.shopName) 在售=$($shopDetail.data.shop.productCount)" ($shopDetail.data.shop.id -eq $shopId -and $shopDetail.data.shop.productCount -eq 1)
Check "不存在店铺返回 404" ((StatusOf "/mall/shops/99999999" $null) -eq 404)

# ---------- 购物车 ----------
Check "未登录访问购物车返回 401" ((StatusOf "/cart" $null) -eq 401)
Check "未登录加购返回 401" ((StatusOf "/cart/items" $null "POST" @{ skuId = $redSku; quantity = 1 }) -eq 401)

$bName = "smoke_s3_b_$suffix"
Post "/auth/register" @{ username = $bName; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $bName; password = "Passw0rd123" } $buyer | Out-Null
$b2Name = "smoke_s3_c_$suffix"
Post "/auth/register" @{ username = $b2Name; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer2 = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $b2Name; password = "Passw0rd123" } $buyer2 | Out-Null

$c = Post "/cart/items" @{ skuId = $redSku; quantity = 2 } $buyer
Check "加购红 2 件 -> 货款 $($c.data.totalGoodsAmount)" ((Money $c.data.totalGoodsAmount) -eq 39.8)
$c = Post "/cart/items" @{ skuId = $redSku; quantity = 1 } $buyer
Check "同规格再加 1 件合并为 quantity=$($c.data.shops[0].items[0].quantity)" ($c.data.itemCount -eq 1 -and $c.data.shops[0].items[0].quantity -eq 3)
$c = GetApi "/cart?regionCode=ZHEJIANG" $buyer
Check "浙江运费：货款 $($c.data.totalGoodsAmount) + 运费 $($c.data.totalFreight) = 应付 $($c.data.payableAmount)" ((Money $c.data.totalGoodsAmount) -eq 59.7 -and (Money $c.data.totalFreight) -eq 9 -and (Money $c.data.payableAmount) -eq 68.7)
$c = GetApi "/cart?regionCode=GUANGDONG" $buyer
Check "广东地区包邮：运费 $($c.data.totalFreight) 应付 $($c.data.payableAmount)" ((Money $c.data.totalFreight) -eq 0 -and (Money $c.data.payableAmount) -eq 59.7)

Check "加购卡密商品 4 张（仅 3 张可用）被拦截 400" ((StatusOf "/cart/items" $buyer "POST" @{ skuId = $vSkuId; quantity = 4 }) -eq 400)
$c = Post "/cart/items" @{ skuId = $vSkuId; quantity = 2 } $buyer
Check "加购卡密商品 2 张成功，购物车分组 $($c.data.shops.Count) 个店铺" (@($c.data.shops).Count -eq 2)
$c = GetApi "/cart?regionCode=ZHEJIANG" $buyer
$gA = $c.data.shops | Where-Object { $_.shopId -eq $shopId }
$gB = $c.data.shops | Where-Object { $_.shopId -eq $shop2Id }
Check "多店铺分组：实体店货款 $($gA.goodsAmount) 运费 $($gA.freight)；虚拟店货款 $($gB.goodsAmount) 运费 $($gB.freight)" ((Money $gA.goodsAmount) -eq 59.7 -and (Money $gA.freight) -eq 9 -and (Money $gB.goodsAmount) -eq 24 -and (Money $gB.freight) -eq 0)
Check "虚拟商品可用数按卡密 = $($gB.items[0].available)" ($gB.items[0].available -eq 3 -and $gB.items[0].cardKey -eq $true)
Check "合计：货款 $($c.data.totalGoodsAmount) 运费 $($c.data.totalFreight) 应付 $($c.data.payableAmount)" ((Money $c.data.totalGoodsAmount) -eq 83.7 -and (Money $c.data.totalFreight) -eq 9 -and (Money $c.data.payableAmount) -eq 92.7)
$itemA = $gA.items[0].id
$itemB = $gB.items[0].id

Check "加购超库存（蓝 6 件 / 库存 5）被拦截 400" ((StatusOf "/cart/items" $buyer "POST" @{ skuId = $blueSku; quantity = 6 }) -eq 400)
Check "加购不存在 SKU 返回 404" ((StatusOf "/cart/items" $buyer "POST" @{ skuId = 99999999; quantity = 1 }) -eq 404)
Check "修改数量超库存被拦截 400" ((StatusOf "/cart/items/$itemA" $buyer "PUT" @{ quantity = 11 }) -eq 400)

$c = PutApi "/cart/items/$itemB" @{ checked = $false } $buyer
Check "取消勾选虚拟商品：应付 $($c.data.payableAmount)（仅实体 $($c.data.totalGoodsAmount)+$($c.data.totalFreight)）" ((Money $c.data.payableAmount) -eq 68.7 -and $c.data.allChecked -eq $false)
$c = Post "/cart/check-all" @{ checked = $true } $buyer
Check "全选后应付 $($c.data.payableAmount) allChecked=$($c.data.allChecked)" ((Money $c.data.payableAmount) -eq 92.7 -and $c.data.allChecked -eq $true)
$c = PutApi "/cart/items/$itemA" @{ quantity = 4 } $buyer
Check "修改红数量为 4：货款 $($c.data.totalGoodsAmount) 运费 $($c.data.totalFreight)" ((Money $c.data.totalGoodsAmount) -eq 103.6 -and (Money $c.data.totalFreight) -eq 11)

$cnt = GetApi "/cart/count" $buyer
Check "购物车角标数量 count=$($cnt.data.count) distinct=$($cnt.data.distinctCount)" ($cnt.data.count -eq 6 -and $cnt.data.distinctCount -eq 2)
$c2 = GetApi "/cart" $buyer2
Check "其他用户购物车隔离为空" ($c2.data.itemCount -eq 0)
Check "其他用户修改他人购物车条目 404" ((StatusOf "/cart/items/$itemA" $buyer2 "PUT" @{ quantity = 1 }) -eq 404)
Check "其他用户删除他人购物车条目 404" ((StatusOf "/cart/items/$itemA" $buyer2 "Delete") -eq 404)

$c = DeleteApi "/cart/items/$itemB" $buyer
Check "删除虚拟条目后剩 $($c.data.itemCount) 条" ($c.data.itemCount -eq 1)
Check "重复删除不存在条目 404" ((StatusOf "/cart/items/$itemB" $buyer "Delete") -eq 404)
$c = DeleteApi "/cart/checked" $buyer
Check "清空已勾选后购物车为空，应付 $($c.data.payableAmount)" ($c.data.itemCount -eq 0 -and (Money $c.data.payableAmount) -eq 0)

# ---------- 清理冒烟数据 ----------
$mysql = "D:\DevelopmentEnvironment\MySQL\MySQLServer8.0\bin\mysql.exe"
$sql = @"
SET FOREIGN_KEY_CHECKS=0;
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
DELETE FROM merchant WHERE merchant_name = '阶段3店铺主体$suffix';
DELETE FROM sys_user WHERE username IN ('$mName','$bName','$b2Name');
SET FOREIGN_KEY_CHECKS=1;
"@
$prevErr = $ErrorActionPreference; $ErrorActionPreference = "Continue"; & $mysql -uroot -p123456 miaomiao -e $sql 2>$null; $ErrorActionPreference = $prevErr
Write-Output "清理脚本执行完成（退出码 $LASTEXITCODE）"
Write-Output "==== 阶段3冒烟结果：通过 $pass 项，失败 $fail 项 ===="
if ($fail -gt 0) { exit 1 }