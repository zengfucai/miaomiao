# 阶段 3 交付报告：商城前台

> 项目：喵喵购物（MiaoMiao Shopping） · 仓库：`zengfucai/MiniStock` · 日期：2026-12-21

## 一、本阶段完成内容

### 1. 数据库（`database/migrations/V3__mall_cart_home.sql`）
- 新增 `cart_item` 表：`user_id + sku_id` 唯一（同规格自动合并数量）、`shop_id / spu_id / sku_id / quantity / checked`，含用户/商品/规格外键与索引。
- `system_config` 新增首页与搜索配置种子：`home.banner_title`、`home.banner_subtitle`、`home.notice`、`search.hot_keywords`（均幂等 `INSERT IGNORE`，可在库中直接修改后首页生效）。
- 脚本可重复执行，已记录 `schema_migration`。

### 2. 后端（`com.miaomiao.*`）
| 模块 | 主要类 | 能力 |
|---|---|---|
| `cart` | `CartItem` / `CartMapper` / `CartService` / `CartController` | 购物车全部接口需登录（未登录 401）；加购校验 SKU 启用、SPU 在售、店铺营业中、可售库存（卡密商品可用数 = min(库存可售, 可用卡密)）；同 SKU 合并数量（`ON DUPLICATE KEY UPDATE` + 事务内二次校验防并发超库存）；单规格最多 999 件、最多 100 种商品；修改数量/勾选/全选/删除单条/批量删除/清空已勾选；`GET /api/cart?regionCode=` 按店铺分组返回条目（失效原因文案：店铺停业/商品下架/规格失效/售罄/库存不足）、货款、运费、小计、合计；运费按店铺内“运费模板”聚合计件/计重并应用地区规则与满额包邮，跨店铺不合并凑包邮；虚拟商品不计运费；每次读取实时按 SKU 最新价格重算；`GET /api/cart/count` 返回数量角标；所有改删操作强制校验 `user_id` 归属，越权返回 404 |
| `mall` | `MallController` | `GET /api/mall/home` 公开首页聚合：站点配置、Banner 文案、公告、热门搜索词、启用分类树、热销 8 件、新品 8 件、营业店铺（自营优先、按在售数排序）、在售总数；`GET /api/mall/shops` 营业店铺列表；`GET /api/mall/shops/{id}` 店铺主页（仅 `OPEN` 店铺可见，否则 404，含在售商品数与热销 4 件） |
| `product` | `ProductService` / `ProductMapper` / `PublicProductController` | 公开检索扩展 `shopId`、`minPrice`、`maxPrice`（按 SKU 最低价过滤，非法区间 400），排序支持 `new / sales / priceAsc / priceDesc`；仅返回在售且有启用 SKU 的商品并填充 `minPrice / maxPrice`；公开详情新增所属店铺信息（名称/Logo/公告/简介/类型）与运费模板完整规则（试算用），店铺非营业时 404 |

### 3. 前端（Vue3 + Element Plus，响应式）
- **布局** `layouts/MallLayout.vue`：顶部搜索框（回车/按钮跳转 `/products?keyword=`）、导航（首页/全部商品/商家入驻/商家工作台/平台后台）、带数量角标的购物车入口；登录/退出同步刷新角标与清空本地状态；移动端搜索框/导航自动换行与横向滚动。
- **首页** `views/mall/Home.vue`：全新商城首页 —— 品牌 Banner + 搜索 + 热门关键词、公告条、全部分类（含二级）、热销好物、新品尝鲜、精选店铺（自营标签/在售数），空数据时引导商家/管理员上架；底部保留真实数据驱动。
- **商品列表/搜索** `views/mall/ProductList.vue`（`/products`）：左侧分类树（移动端横向 chips）、综合/销量/价格升降排序、价格区间筛选、已选筛选标签可逐个关闭与清空、分页、空态引导；筛选状态与 URL query 双向同步，可分享/刷新保持。
- **商品详情** `views/mall/ProductDetail.vue`（`/products/:id`）：多图切换或无图占位、价格区间/原价/销量/库存、多规格联动（无组合选项置灰并自动补齐可选规格）、数量步进受库存限制、加入购物车（未登录引导登录并回跳）与去购物车、运费模板规则展示 + 选择地区实时调用运费试算、虚拟商品说明、商品描述、店铺卡片与进店入口；下架/不存在展示友好 404。
- **店铺主页** `views/mall/ShopPage.vue`（`/shops/:id`）：店铺 Banner/Logo/自营或第三方标签/公告/简介/在售数，店内商品排序（综合/销量/价格升降）与分页。
- **购物车** `views/mall/CartPage.vue`（`/cart`，需登录）：按店铺分组、店铺级复选框（支持半选 indeterminate）、失效商品置灰不可勾选并显示原因、数量步进（超库存自动回滚并提示）、删除单条/删除已选/全选、地区选择重算运费、店铺货款+运费+小计展示、固定底部结算栏（已选件数/货款/运费/应付）；点击“去结算”明确提示下单与支付将在阶段 4 开放（不产生伪订单）。
- 新增 `stores/cart.js`（角标数量与购物车状态）、`components/ProductCard.vue`（通用商品卡片）；`api/index.js` 新增 `mallApi`、`cartApi`；`router/index.js` 新增 `/products`、`/products/:id`、`/shops/:id`（公开）、`/cart`（需登录）。

## 二、验证结果

| 验证项 | 结果 |
|---|---|
| 后端集成测试 `Phase3IntegrationTest`（3 个用例：首页+公开检索筛选排序、店铺主页可见性、购物车全流程/多店铺分组/运费/实时调价/库存拦截/越权/401） | ✅ 全部通过 |
| 后端全量测试（Phase1 6 + InventoryConcurrency 3 + Phase2 4 + Phase3 3） | ✅ 16/16 通过 |
| HTTP 冒烟 `scripts/smoke-phase3.ps1`（真实 Spring Boot + MySQL + Redis，含中文响应 UTF-8 校验与自动清理） | ✅ 44/44 通过 |
| 前端 `npm run build` | ✅ 构建成功（新增首页/列表/详情/店铺/购物车 chunk 均生成） |
| 数据库迁移 `V3__mall_cart_home.sql` 本地 `miaomiao` 执行 | ✅ 成功，可重复执行 |
| 部署工作流 `.github/workflows/deploy.yml` | ✅ 已包含 `database/migrations` 上传；配置 DB Secrets 时自动按序执行 V1→V2→V3，未配置则需在服务器手动执行 V3 |

## 三、已知限制与说明
1. 下单、地址、支付属于阶段 4，购物车“去结算”仅提示，不会生成订单或扣减库存。
2. 购物车运费为估算：默认地区或页面所选地区，按各店铺各运费模板独立计算，最终运费以阶段 4 下单时后端重新计算并锁定的金额为准。
3. 商品图片仅支持商家填写 URL，本地上传/对象存储仍待接入（阶段 8 前）。
4. 首页 Banner 文案、公告、热门搜索词存于 `system_config`，当前未做后台可视化装修页面（计划在阶段 7“首页装修”中提供）。
5. 前端整包 vendor 体积较大（约 1.1MB / gzip 369KB），后续可做 Element Plus 按需引入优化。

## 四、下一步（阶段 4：交易与支付）
- 收货地址管理、结算页（按店铺拆分总/子订单、商品与价格快照、库存预占）、模拟支付、线下转账审核、超时取消释放库存与卡密。