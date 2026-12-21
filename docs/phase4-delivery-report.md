# 阶段 4 交付报告：交易与支付

> 项目：喵喵购物（MiaoMiao Shopping） · 仓库：`zengfucai/MiniStock` · 日期：2026-12-21

## 一、本阶段完成内容

### 1. 数据库（`database/migrations/V4__trade_and_payment.sql`）
- 新增 7 张表：
  - `user_address`：收货地址（收货人/手机号/省市区/地区码 `provinceCode`（`GUANGDONG/GUANGXI/ZHEJIANG/JIANGSU/SHANGHAI/BEIJING/OTHER`）/详细地址/默认标记/用户归属索引）。
  - `order_main`：总订单（`order_no` 唯一、`user_id`、状态 `PENDING_PAYMENT/PAYMENT_REVIEW/PAID/CANCELLED`、货款/运费/应付/实付、支付方式与支付时间、取消原因、买家留言、收货人快照、支付截止时间 `pay_expire_at`）。
  - `order_sub`：子订单（按店铺拆分，`sub_order_no` 唯一、店铺/商家/商品/运费金额、状态与时间戳、发货与收货快照）。
  - `order_item`：订单明细（SPU/SKU 名称、规格、图片、单价、数量、小计、商品类型、运费模板、虚拟交付方式快照，以及卡密商品所属子订单）。
  - `order_status_log`：订单状态流转日志（操作人类型/ID、前后状态、备注、时间）。
  - `payment_record`：支付记录（`payment_no` 唯一、订单 ID、支付方式 `MOCK/OFFLINE_TRANSFER`、金额、状态 `PENDING/SUCCESS/FAILED/CANCELLED`、付款人/转账单号/备注、审核人/审核时间/驳回原因）。
  - `order_card`：支付成功后给订单明细发放的卡密记录（订单/子订单/明细/SKU/`card_key_id`）。
- `system_config` 追加线下转账收款信息配置：`payment.offline_account_name`、`payment.offline_bank_name`、`payment.offline_account_no`、`payment.offline_tip`（可直接在库中修改，前端实时读取）。
- `home.notice` 更新为阶段 4 已上线文案；脚本幂等，已记录 `schema_migration`。

### 2. 后端（`com.miaomiao.*`）
| 模块 | 主要类 | 能力 |
|---|---|---|
| `address` | `UserAddress` / `UserAddressMapper` / `AddressService` / `AddressController` | 收货地址增删改查（全部需登录）：最多 20 条、手机号为大陆 11 位手机号格式、首条自动设为默认、设置默认时取消其他默认保证唯一、删除默认地址后自动把剩余首条提升为默认、越权操作返回 404；`GET/POST /api/addresses`、`PUT/DELETE /api/addresses/{id}`、`POST /api/addresses/{id}/default` |
| `order` | `OrderMain` / `OrderSub` / `OrderItem` / `OrderStatusLog` / `OrderCard` 及 Mapper；`OrderService` / `OrderExpireJob` / `OrderController` | **结算预览** `POST /api/orders/preview`：可按勾选条目或指定 `itemIds` 结算，复用购物车实时校验（失效/库存/停售），按店铺分组、按运费模板聚合计件/计重并应用地区规则与满额包邮（虚拟商品不计运费），返回按店铺拆分的货款/运费/应付、地区码与支付超时分钟数。**创建订单** `POST /api/orders`：校验地址归属与可售库存并写收货人/商品/店铺/价格全量快照；生成 `MMyyyyMMddHHmmss+6位随机` 总单号，按店铺拆分子订单（`orderNo-01/02`）；事务内对每个 SKU 以 `ORDER_ITEM` 为引用写入库存预占（过期时间 = 支付超时 + 5 分钟宽限），删除已结算购物车条目，写状态日志。**订单列表/详情**：`GET /api/orders?status=&keyword=&page=&size=`（状态、订单号/店铺名/商品名关键字）、`GET /api/orders/{id}`（含子订单、明细、卡密内容、状态时间线、支付记录，越权 404）。**取消** `POST /api/orders/{id}/cancel`：仅待支付可取消，状态置 `CANCELLED` 并按引用释放预占。**超时任务** `OrderExpireJob` 每 60 秒扫描超时 `PENDING_PAYMENT` 订单，自动取消并释放预占（原因“超时未支付，系统自动取消”） |
| `payment` | `PaymentRecord` / `PaymentRecordMapper` / `PaymentService` / `PaymentController` / `AdminPaymentController` | **模拟支付** `POST /api/orders/{id}/pay/mock`：校验订单归属与待支付/未超时，事务内确认预占转已售、状态 `PAID`、支付单 `SUCCESS`；对 `CARD_KEY` 虚拟商品调用 `CardKeyService.allocateMany` 发放卡密并写 `order_card`；写状态日志；重复/非待支付/超时返回 400。**线下转账**：`GET /api/payments/offline-info` 返回平台收款信息（登录可见）；`POST /api/orders/{id}/pay/offline` 校验付款人与转账单号、金额必须与应付一致（允许省略则取应付），订单进入 `PAYMENT_REVIEW` 并创建 `PENDING` 支付单，同时把库存预占延长到 7 天；审核中不可重复提交/取消/模拟支付。**平台审核**：`GET /api/admin/payments/offline?status=&page=&size=` 分页列表（含订单/买家信息），`POST /api/admin/payments/offline/{paymentId}/approve` 确认到账（订单 `PAID`、确认预占、发卡密），`POST .../reject` 驳回需填原因（支付单 `FAILED`，订单回到 `PENDING_PAYMENT` 并重算支付超时、延长预占，买家可重新提交新凭证再次审核）；重复审核返回 400；接口均需 `admin:finance:manage` 权限 |
| `inventory` | `InventoryMapper` / `InventoryService` | 新增 `updateReservationExpire` 与 `extendReservationExpire`，支持线下转账审核期间延长订单预占过期时间 |

### 3. 前端（Vue3 + Element Plus，响应式）
- **收货地址** `views/mall/Addresses.vue` + `components/AddressFormDialog.vue`：地址卡片列表（默认标签、收件人、脱敏手机号、完整地址）、新增/编辑弹窗（省市区选择与 `provinceCode` 映射、默认开关、表单校验）、设为默认、删除确认、空态引导。
- **结算页** `views/mall/Checkout.vue`：选择/新增收货地址、商品清单按店铺分组（含销量、规格、单价、数量、小计、运费）、金额明细（货款/运费/应付）、买家留言、提交订单后跳转订单详情；库存不足或地址缺失给明确提示。
- **订单列表** `views/mall/Orders.vue`：状态标签页（全部/待支付/审核中/已支付/已取消）、关键字搜索、分页、订单卡片（店铺/商品缩略、状态、金额、操作：查看详情、去支付、取消）、收货地址入口。
- **订单详情** `views/mall/OrderDetail.vue`：状态头部与待支付倒计时、收货信息、按店铺子订单分组、已发卡密展示与一键复制、支付记录、状态时间线、操作（模拟支付确认弹窗、线下转账弹窗显示平台收款账户/备注/转账单号输入与金额提示、取消订单）。
- **平台后台 · 线下转账审核** `views/admin/OfflinePayments.vue`（`/admin/payments`）：状态筛选（待审核/已通过/已驳回/全部）、卡片/表格展示付款人、转账单号、金额、订单号、买家、提交时间、凭证备注；待审核项支持“确认到账”与“驳回”（填写驳回原因），分页。
- **购物车** `views/mall/CartPage.vue`：“去结算”不再提示，携带已勾选有效条目 `itemIds` 跳转 `/checkout`。
- 布局与路由：`MallLayout` 登录后显示“购物车/我的订单”，`AdminLayout` 增加“线下转账审核”；新增 `/checkout`、`/orders`、`/orders/:id`、`/addresses`、`/admin/payments` 路由（前四者需登录）；`api/index.js` 新增 `addressApi / orderApi / paymentApi / adminPaymentApi`。

## 二、验证结果

| 验证项 | 结果 |
|---|---|
| 后端集成测试 `Phase4IntegrationTest`（5 用例：地址 CRUD/默认唯一/越权；多店铺预览+拆单+快照+预占+取消释放+越权；模拟支付确认库存+卡密发放+重复支付拒绝；线下转账金额校验/提交/审核列表/越权 403/驳回重提/通过/重复审核；库存占满拦截+超时关闭释放） | ✅ 5/5 通过 |
| 后端全量测试（Phase1 6 + InventoryConcurrency 3 + Phase2 4 + Phase3 3 + Phase4 5） | ✅ 21/21 通过 |
| 前端 `npm run build` | ✅ 构建成功（新增地址/结算/订单列表/订单详情/线下转账审核 chunk 均生成） |
| HTTP 冒烟 `scripts/smoke-phase4.ps1`（真实 Spring Boot + MySQL + Redis，覆盖地址、预览、拆单、取消释放、模拟支付发卡密、线下转账提交/驳回/重提/通过、越权 401/403/404、库存占满拦截、状态筛选搜索，自动清理） | ✅ 44/44 通过 |
| 数据库迁移 `V4__trade_and_payment.sql` 本地 `miaomiao` 执行 | ✅ 成功，可重复执行 |
| 部署工作流 `.github/workflows/deploy.yml` | ✅ 推送 `main` 触发自动部署；服务器配置了 DB Secrets 时会自动执行 V4，未配置则需在服务器手动执行 `database/migrations/V4__trade_and_payment.sql` |

## 三、关键业务规则
1. **订单号规则**：总订单 `MM + yyyyMMddHHmmss + 6 位随机数`；子订单 `总订单号-序号`；支付单 `PAY + 时间 + 支付单 ID 补位`。
2. **订单状态机**：`PENDING_PAYMENT →（模拟支付/线下转账审核通过）→ PAID`；`PENDING_PAYMENT →（用户取消/超时任务/线下转账被驳回）→ CANCELLED 或 PENDING_PAYMENT`；`PENDING_PAYMENT →（提交线下转账）→ PAYMENT_REVIEW →（驳回）→ PENDING_PAYMENT /（通过）→ PAID`。所有流转写 `order_status_log`。
3. **库存预占**：下单即预占（引用类型 `ORDER_ITEM`，引用 ID 为订单明细 ID），预占过期 = 支付超时 + 5 分钟；支付/审核通过时确认预占转已售；取消/超时/驳回后释放或延长；`InventoryService.reserve` 与 `confirmByRef` 继续保证并发不超卖。
4. **卡密商品**：下单时按“库存可售与可用卡密较小值”校验；支付成功（含线下转账审核通过）时才真正分配卡密并落 `order_card`，买家在订单详情可见；若极端并发下卡密不足，支付事务整体回滚并提示，订单保持待支付。
5. **线下转账**：转账金额必须等于订单应付金额；审核中订单锁定；驳回后保留原 `FAILED` 支付单并允许提交新凭证；平台收款账户信息从 `system_config` 实时读取。

## 四、已知限制与说明
1. 支付目前为模拟支付与线下转账审核，真实第三方支付渠道（微信/支付宝）未接入，计划在阶段 8 前评估或作为可插拔扩展保留。
2. 订单预占在 `InventoryExpireJob` 中仍保留 5 分钟宽限；支付时会再次校验支付截止时间，避免超时订单被支付。
3. 商家侧完整订单管理（发货、物流、售后）在阶段 5；平台侧当前仅提供线下转账审核列表与用户订单查看接口。
4. 商品图片仍为 URL 填写，未接入本地上传/对象存储。
5. 线下转账审核列表在移动端以卡片展示，桌面端以表格展示；订单详情倒计时在页面隐藏后基于服务器时间重新计算。

## 五、下一步（阶段 5：履约与售后）
- 商家订单管理（按店铺查看/发货）、多包裹发货与物流单号、虚拟商品交付记录、自动确认收货、退款/退货/换货与平台介入、售后状态机与资金处理。