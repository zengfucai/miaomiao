$ErrorActionPreference = "Stop"
$base = "http://localhost:8080/api"
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$pass = 0
$fail = 0

function Check($name, $cond) {
    if ($cond) { $script:pass++; Write-Output "✅ $name" }
    else { $script:fail++; Write-Output "❌ $name" }
}
function Post($url, $body, $session) {
    $json = $body | ConvertTo-Json -Depth 8
    $args = @{ Uri = "$base$url"; Method = "Post"; ContentType = "application/json; charset=utf-8"; Body = [System.Text.Encoding]::UTF8.GetBytes($json); UseBasicParsing = $true }
    if ($session) { $args.WebSession = $session }
    return Invoke-RestMethod @args
}
function PutApi($url, $body, $session) {
    $json = $body | ConvertTo-Json -Depth 8
    return Invoke-RestMethod -Uri "$base$url" -Method Put -ContentType "application/json; charset=utf-8" -Body ([System.Text.Encoding]::UTF8.GetBytes($json)) -WebSession $session -UseBasicParsing
}
function GetApi($url, $session) {
    return Invoke-RestMethod -Uri "$base$url" -WebSession $session -UseBasicParsing
}
function StatusOf($url, $session) {
    try { GetApi $url $session | Out-Null; return 200 } catch { return [int]$_.Exception.Response.StatusCode.value__ }
}

$admin = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = "admin"; password = "Admin@123456" } $admin | Out-Null
Check "管理员登录成功" $true

# 分类 / 品牌
$tree = GetApi "/catalog/categories/tree" $null
Check "公开分类树返回 >=5 个顶级分类（实际 $($tree.data.Count)）" ($tree.data.Count -ge 5)
$cat = Post "/admin/categories" @{ parentId = 3; name = "冒烟分类$suffix"; sort = 99 } $admin
Check "新增二级分类 id=$($cat.data.id) level=$($cat.data.level)" ($cat.data.level -eq 2)
try { Post "/admin/categories" @{ parentId = 3; name = "冒烟分类$suffix" } $admin | Out-Null; Check "同级重名分类应被拒绝" $false }
catch { Check "同级重名分类被拒绝 HTTP $([int]$_.Exception.Response.StatusCode.value__)" ($_.Exception.Response.StatusCode.value__ -eq 400) }
$brand = Post "/admin/brands" @{ name = "冒烟品牌$suffix"; description = "smoke" } $admin
Check "新增品牌 id=$($brand.data.id)" ($brand.data.status -eq "ACTIVE")

# 商家 + 店铺
$mName = "smoke_s2_$suffix"
Post "/auth/register" @{ username = $mName; password = "Passw0rd123"; nickname = "阶段2商家"; roleType = "BUYER" } $null | Out-Null
$merchant = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $mName; password = "Passw0rd123" } $merchant | Out-Null
$app = Post "/merchant/apply" @{ merchantName = "阶段2店铺主体$suffix"; merchantType = "INDIVIDUAL"; contactName = "曾宇"; contactPhone = "13800138000" } $merchant
Post "/admin/merchant-applications/$($app.data.id)/approve" @{} $admin | Out-Null
$shop = Post "/merchant/shops" @{ shopName = "阶段2冒烟店$suffix" } $merchant
$shopId = $shop.data.id
Post "/admin/shops/$shopId/approve" @{} $admin | Out-Null
Check "商家入驻+开店+审核通过 shopId=$shopId" $true

# 运费模板
$tplBody = @{
    name = "冒烟按件运费"; chargeType = "PIECE"; freeEnabled = $true; freeAmount = 99
    rules = @(
        @{ regionCodes = "ALL"; firstUnit = 1; firstPrice = 5; additionalUnit = 1; additionalPrice = 2; freeEnabled = $false },
        @{ regionCodes = "GUANGDONG"; firstUnit = 1; firstPrice = 8; additionalUnit = 1; additionalPrice = 3; freeEnabled = $true }
    )
}
$tpl = Post "/shops/$shopId/freight-templates" $tplBody $merchant
$tplId = $tpl.data.id
Check "创建运费模板 id=$tplId rules=$($tpl.data.rules.Count)" ($tpl.data.rules.Count -eq 2)
$fee1 = Post "/freight/calculate" @{ templateId = $tplId; regionCode = "ZHEJIANG"; pieces = 3; weightGrams = 0; goodsAmount = 10 } $null
Check "运费试算 3件到浙江 = $($fee1.data.freight)（期望 9）" ([decimal]$fee1.data.freight -eq 9)
$fee2 = Post "/freight/calculate" @{ templateId = $tplId; regionCode = "GUANGDONG"; pieces = 3; weightGrams = 0; goodsAmount = 10 } $null
Check "运费试算 广东包邮 = $($fee2.data.freight)（期望 0）" ([decimal]$fee2.data.freight -eq 0)
$fee3 = Post "/freight/calculate" @{ templateId = $tplId; regionCode = "ZHEJIANG"; pieces = 3; weightGrams = 0; goodsAmount = 100 } $null
Check "运费试算 满99包邮 = $($fee3.data.freight)（期望 0）" ([decimal]$fee3.data.freight -eq 0)
$buyerName = "smoke_s2_b_$suffix"
Post "/auth/register" @{ username = $buyerName; password = "Passw0rd123"; roleType = "BUYER" } $null | Out-Null
$buyer = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Post "/auth/login" @{ username = $buyerName; password = "Passw0rd123" } $buyer | Out-Null
Check "非本店人员访问运费模板 => HTTP $(StatusOf "/shops/$shopId/freight-templates" $buyer)（应 403）" ((StatusOf "/shops/$shopId/freight-templates" $buyer) -eq 403)

# 实体商品
$productBody = @{
    categoryId = 101; brandId = $brand.data.id; name = "冒烟测试手机$suffix"; subtitle = "冒烟"; description = "描述"
    productType = "PHYSICAL"; freightTemplateId = $tplId; weightGrams = 500
    specDefs = @(@{ name = "颜色"; values = @("红", "蓝") })
    skus = @(
        @{ skuCode = "RED-$suffix"; spec = @{ "颜色" = "红" }; price = 19.9; initialStock = 10 },
        @{ skuCode = "BLUE-$suffix"; spec = @{ "颜色" = "蓝" }; price = 29.9; initialStock = 5 }
    )
}
$p = Post "/shops/$shopId/products" $productBody $merchant
$spuId = $p.data.spu.id
Check "创建实体商品 id=$spuId status=$($p.data.spu.status) skus=$($p.data.skus.Count)" ($p.data.spu.status -eq "DRAFT" -and $p.data.skus.Count -eq 2)
$p = Post "/shops/$shopId/products/$spuId/submit" @{} $merchant
Check "提交审核 => $($p.data.spu.status)" ($p.data.spu.status -eq "PENDING_REVIEW")
Check "待审核商品前台不可见 => 404" ((StatusOf "/mall/products/$spuId" $null) -eq 404)
try { Post "/admin/products/$spuId/review" @{ approve = $false } $admin | Out-Null; Check "驳回不填原因应被拒绝" $false }
catch { Check "驳回不填原因被拒绝 HTTP $([int]$_.Exception.Response.StatusCode.value__)" ($_.Exception.ResponseStatusCode -eq 400 -or $_.Exception.Response.StatusCode.value__ -eq 400) }
$p = Post "/admin/products/$spuId/review" @{ approve = $true } $admin
Check "平台审核通过 => $($p.data.status)" ($p.data.status -eq "APPROVED")
$p = Post "/shops/$shopId/products/$spuId/publish" @{} $merchant
Check "商家上架 => $($p.data.spu.status)" ($p.data.spu.status -eq "ON_SALE")
$pub = GetApi "/mall/products/$spuId" $null
Check "前台商品详情可见 skus=$($pub.data.skus.Count) 首个可售=$($pub.data.skus[0].available)" ($pub.data.skus.Count -eq 2 -and $pub.data.skus[0].available -eq 10)
$search = GetApi "/mall/products?keyword=%E5%86%92%E7%83%9F%E6%B5%8B%E8%AF%95%E6%89%8B%E6%9C%BA$suffix" $null
Check "前台关键词搜索命中 $($search.data.total) 条" ($search.data.total -ge 1)
$p = Post "/admin/products/$spuId/freeze" @{ reason = "冒烟冻结测试" } $admin
Check "平台冻结商品 => $($p.data.status)" ($p.data.status -eq "FROZEN")
Check "冻结后前台不可见 => 404" ((StatusOf "/mall/products/$spuId" $null) -eq 404)
$p = Post "/admin/products/$spuId/unfreeze" @{} $admin
Check "解冻后 => $($p.data.status) approved=$($p.data.approved)" ($p.data.status -eq "OFF_SALE" -and $p.data.approved -eq $false)
# 重新审核上架，便于后续查看
Post "/shops/$shopId/products/$spuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$spuId/review" @{ approve = $true } $admin | Out-Null
Post "/shops/$shopId/products/$spuId/publish" @{} $merchant | Out-Null
# 编辑已上架商品 => 回到待审核
$productBody.name = "冒烟测试手机-改$suffix"
$p = PutApi "/shops/$shopId/products/$spuId" $productBody $merchant
Check "商家编辑已上架商品 => $($p.data.spu.status)（应回到 PENDING_REVIEW）" ($p.data.spu.status -eq "PENDING_REVIEW")
Check "编辑后待审核前台不可见 => 404" ((StatusOf "/mall/products/$spuId" $null) -eq 404)

# 虚拟卡密商品
$vBody = @{
    categoryId = 502; name = "冒烟会员月卡$suffix"; productType = "VIRTUAL"; virtualDeliveryType = "CARD_KEY"
    skus = @(@{ skuCode = "VIP-$suffix"; price = 15; initialStock = 5 })
}
$v = Post "/shops/$shopId/products" $vBody $merchant
$vSpuId = $v.data.spu.id
$vSkuId = $v.data.skus[0].id
Post "/shops/$shopId/products/$vSpuId/submit" @{} $merchant | Out-Null
Post "/admin/products/$vSpuId/review" @{ approve = $true } $admin | Out-Null
try { Post "/shops/$shopId/products/$vSpuId/publish" @{} $merchant | Out-Null; Check "无卡密上架应被拒绝" $false }
catch { Check "无卡密时上架被拒绝 HTTP $([int]$_.Exception.Response.StatusCode.value__)" ($_.Exception.Response.StatusCode.value__ -eq 400) }
$cardBase = "/shops/$shopId/products/$vSpuId/skus/$vSkuId/cards"
$imp = Post "$cardBase/import" @{ cards = "SMOKE-A-$suffix`nSMOKE-B-$suffix`nSMOKE-C-$suffix`nSMOKE-A-$suffix" } $merchant
Check "批量导入卡密 imported=$($imp.data.imported) duplicated=$($imp.data.duplicated) available=$($imp.data.available)" ($imp.data.imported -eq 3 -and $imp.data.duplicated -eq 1 -and $imp.data.available -eq 3)
$imp2 = Post "$cardBase/import" @{ cards = "SMOKE-A-$suffix`nSMOKE-D-$suffix" } $merchant
Check "二次导入去重 imported=$($imp2.data.imported) duplicated=$($imp2.data.duplicated) available=$($imp2.data.available)" ($imp2.data.imported -eq 1 -and $imp2.data.duplicated -eq 1 -and $imp2.data.available -eq 4)
$vpub = Post "/shops/$shopId/products/$vSpuId/publish" @{} $merchant
Check "卡密商品上架 => $($vpub.data.spu.status)" ($vpub.data.spu.status -eq "ON_SALE")
$vdetail = GetApi "/mall/products/$vSpuId" $null
Check "前台卡密商品详情 cardKey=$($vdetail.data.cardKey) available=$($vdetail.data.skus[0].available)（库存5与卡密4取小）" ($vdetail.data.cardKey -eq $true -and $vdetail.data.skus[0].available -eq 4)
$cardList = GetApi "$cardBase" $merchant
Check "卡密列表 total=$($cardList.data.total) stats: 可用$($cardList.data.stats.available)/已用$($cardList.data.stats.used)/作废$($cardList.data.stats.void)" ($cardList.data.total -eq 4)
$voidRes = Post "$cardBase/$($cardList.data.list[0].id)/void" @{} $merchant
Check "作废一张卡密 => 可用剩 $((GetApi $cardBase $merchant).data.stats.available)" ((GetApi $cardBase $merchant).data.stats.available -eq 3)

# 库存调整与流水
$invBase = "/shops/$shopId/skus/$vSkuId/inventory"
$inv0 = GetApi $invBase $merchant
$adj1 = Post "$invBase/adjust" @{ changeType = "INBOUND"; quantity = 10; remark = "冒烟补货" } $merchant
$adj2 = Post "$invBase/adjust" @{ changeType = "OUTBOUND"; quantity = 3; remark = "冒烟盘亏" } $merchant
Check "库存调整：$($inv0.data.available) -> +10 => $($adj1.data.available) -> -3 => $($adj2.data.available)" ($inv0.data.available -eq 5 -and $adj1.data.available -eq 15 -and $adj2.data.available -eq 12)
try { Post "$invBase/adjust" @{ changeType = "OUTBOUND"; quantity = 999; remark = "超卖" } $merchant | Out-Null; Check "超量出库应被拒绝" $false }
catch { Check "超量出库被拒绝 HTTP $([int]$_.Exception.Response.StatusCode.value__)（应 409）" ($_.Exception.Response.StatusCode.value__ -eq 409) }
$after = GetApi $invBase $merchant
Check "拒绝后可售库存仍为 $($after.data.available)" ($after.data.available -eq 12)
$flows = GetApi "$invBase/flows" $merchant
Check "库存流水条数 = $($flows.data.Count)（初始化+补货+盘亏）" ($flows.data.Count -ge 3)

# 清理冒烟数据（按外键顺序）
$mysql = "D:\DevelopmentEnvironment\MySQL\MySQLServer8.0\bin\mysql.exe"
$sql = @"
SET FOREIGN_KEY_CHECKS=0;
DELETE FROM inventory_flow WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM inventory_reservation WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM card_key WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM sku_inventory WHERE sku_id IN (SELECT id FROM product_sku WHERE spu_id IN ($spuId,$vSpuId));
DELETE FROM product_review_record WHERE spu_id IN ($spuId,$vSpuId);
DELETE FROM product_sku WHERE spu_id IN ($spuId,$vSpuId);
DELETE FROM product_spu WHERE id IN ($spuId,$vSpuId);
DELETE FROM freight_rule WHERE template_id = $tplId;
DELETE FROM freight_template WHERE id = $tplId;
DELETE FROM product_category WHERE id = $($cat.data.id);
DELETE FROM product_brand WHERE id = $($brand.data.id);
DELETE FROM shop WHERE id = $shopId;
DELETE FROM merchant WHERE merchant_name = '阶段2店铺主体$suffix';
DELETE FROM sys_user WHERE username = '$mName';
SET FOREIGN_KEY_CHECKS=1;
"@
$prevErr = $ErrorActionPreference; $ErrorActionPreference = "Continue"; & $mysql -uroot -p123456 miaomiao -e $sql 2>$null; $ErrorActionPreference = $prevErr
Write-Output "清理脚本执行完成（退出码 $LASTEXITCODE）"
Write-Output "==== 阶段2冒烟结果：通过 $pass 项，失败 $fail 项 ===="
if ($fail -gt 0) { exit 1 }