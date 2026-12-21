# 阶段 2 交付报告：商品与库存

> 项目：喵喵购物（MiaoMiao Shopping） · 仓库：`zengfucai/MiniStock` · 日期：2026-12-21

## 一、本阶段完成内容

### 1. 数据库（`database/migrations/V2__catalog_inventory_shipping.sql`）
- 新增表：`product_category`、`product_brand`、`freight_template`、`freight_rule`、`product_spu`（含 `approved` 标记）、`product_sku`、`product_review_record`、`sku_inventory`（available / reserved / sold / frozen 四类数量 + 非负 CHECK）、`inventory_flow`（只增不改流水）、`inventory_reservation`（幂等键 `sku_id + ref_type + ref_id`）、`card_key`（`sku_id + card_hash` 唯一去重）。
- 新增平台权限：`admin:category:manage`、`admin:brand:manage`、`admin:product:review`、`admin:product:manage`，已授予 `SUPER_ADMIN` 与 `PLATFORM_OPERATOR`。
- 种子分类：5 个顶级 + 9 个二级（数码电器 / 服饰鞋包 / 家居生活 / 食品生鲜 / 虚拟商品）。

### 2. 后端（`com.miaomiao.*`）
| 模块 | 主要类 | 能力 |
|---|---|---|
| `catalog` | `CatalogService` / `CatalogController` | 分类树（最多三级、同级重名拦截、停用控制）、品牌 CRUD；公开分类树/品牌接口 |
| `shipping` | `FreightService` / `FreightController` | 店铺隔离开运费模板（按件 PIECE / 按重量克 WEIGHT）；规则支持地区列表与默认 `ALL`、地区包邮、满额包邮；运费试算公开接口；必须包含默认规则，重复地区/非法数值拦截 |
| `product` | `ProductService` / `SellerProductController` / `AdminProductController` / `PublicProductController` | SPU + 多 SKU、规格定义与 SKU 规格值一致性校验、实体（必须绑定本店启用运费模板）/虚拟（CARD_KEY/REDEEM_CODE/DIGITAL_FILE/MEMBERSHIP/CUSTOM）商品；状态机 `DRAFT → PENDING_REVIEW → APPROVED/REJECTED → ON_SALE → OFF_SALE/FROZEN`；第三方商家编辑已上架/已通过/已下架商品后自动回到 `PENDING_REVIEW` 且前台立即不可见；平台审核（通过/驳回需原因/冻结/解冻后需重新提审）；自营店铺（`SELF`）由 `admin:product:manage` 管理员在商家工作台内管理并跳过平台审核内部发布；前台仅展示 `ON_SALE` 商品 |
| `inventory` | `InventoryService` / `InventoryController` / `InventoryExpireJob` | 四类库存；入库/出库/盘点调整（条件 UPDATE 防负库存）；预占 `reserve`、确认 `confirm`、释放 `release`、按单据幂等；确认/释放幂等；定时释放过期预占；库存流水只增不改 |
| `cardkey` | `CardKeyService` / `CardKeyController` | 卡密批量导入（单次 ≤ 5000，SHA-256 去重，批次内+跨批次重复跳过）、列表/状态统计、作废、`allocateOne` 唯一分配（`SELECT ... FOR UPDATE` 当前读 + CAS 更新）；卡密商品无可用卡密禁止上架，前台可售数 = min(库存可售, 卡密可用) |
| `security` | `LoginRateLimiter` + `UserService` | 接入 Redis：同一用户名 10 分钟内连续失败 5 次锁定 15 分钟；Redis 不可用时自动降级放行 |

### 3. 前端（Vue3 + Element Plus）
- 商家端：`views/merchant/Products.vue`（商品列表、筛选、新建/编辑、规格批量生成 SKU、提交审核/上架/下架、库存调整与流水、卡密批量导入/列表/作废）、`views/merchant/FreightTemplates.vue`（模板与地区规则可视化编辑）、`ShopManage.vue` 增加商品管理/运费模板入口。
- 平台端：`views/admin/ProductReview.vue`（待审核列表、详情抽屉含 SKU/库存/审核时间线、通过/驳回/冻结/解冻）、`views/admin/Categories.vue`（树形分类 CRUD/启停）、`views/admin/Brands.vue`（品牌 CRUD/启停）；侧边栏菜单与路由守卫同步更新（拥有 `admin:product:manage` 的平台人员可进入商家工作台管理自营店铺）。
- `api/index.js` 新增 `catalogApi`、`sellerProductApi`、`freightApi`、`inventoryApi`、`cardApi`、`adminCatalogApi`、`adminProductApi`。

## 二、验证结果

| 验证项 | 结果 |
|---|---|
| `mvn -f backend/pom.xml test` | **13/13 通过**：`Phase1IntegrationTest` 6、`Phase2IntegrationTest` 4、`InventoryConcurrencyTest` 3 |
| 并发防超卖测试（真实 MySQL，30 线程抢 10 库存） | 成功预占恰好 10 次，`available=0 && reserved=10`，确认后 `sold=10`，确认流水恰好 10 条（重复确认幂等） |
| 同一业务单号并发预占（8 线程） | 仅 1 条预占记录、`reserved=1`、`available=4` |
| 卡密并发唯一分配（12 线程抢 5 张卡密） | 恰好 5 次成功且卡密 ID 互不重复，`USED=5 / AVAILABLE=0` |
| `mvn -f backend/pom.xml -DskipTests package` | 成功产出 `backend/target/miaomiao-backend-1.0.0.jar` |
| `npm run build` | 成功 |
| `scripts/smoke-phase2.ps1`（真实 HTTP，新 jar + 本地 Redis） | **35/35 通过**，覆盖分类/品牌、运费试算（按件/地区包邮/满额包邮）、商品全生命周期审核、编辑回审、冻结解冻、卡密导入去重与作废、库存调整/409 拦截/流水，并自动清理冒烟数据 |
| Redis 登录限流实测 | 连续 5 次错误密码后生成 `mm:login:lock:smoke_rl_*`，第 6 次返回「登录失败次数过多，请在 15 分钟后重试」 |
| `scripts/smoke-phase1.ps1` | 阶段 1 功能由集成测试持续覆盖（6/6 通过） |

## 三、已知事项与外部依赖

1. **部署前需在服务器 MySQL 执行 `database/migrations/V2__catalog_inventory_shipping.sql`**（幂等，可重复执行），否则部署新 jar 后商品相关接口会因缺表报错。
2. 服务器需可访问 Redis（默认 `localhost:6379`，密码取环境变量 `REDIS_PASSWORD`，未配置时默认 `123456`）；未部署 Redis 时登录限流自动降级放行，不影响登录。
3. 商品图片、数字文件仅保存 URL/对象存储 key，对象存储凭证仍未接入（阶段 3/8 对接）。
4. 平台自营店铺（`SELF`）的商品由具备 `admin:product:manage` 权限的账号在商家工作台管理；种子自营店铺需在阶段 3 前完成初始化并在前端可见。
5. 订单侧对 `InventoryService.reserve/confirm/release` 与 `CardKeyService.allocateOne` 的调用将在阶段 4/5 接入，本阶段已通过单元测试与集成测试验证其并发正确性。

## 四、下一步（阶段 3）
商城前台：首页、分类导航、商品搜索与筛选、商品详情（SKU 选择、运费提示、库存展示）、店铺主页、购物车、响应式适配。