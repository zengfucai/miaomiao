# 阶段 5 交付报告：履约与售后

> 项目：喵喵购物（MiaoMiao Shopping） · 仓库：`zengfucai/MiniStock` · 日期：2026-12-21

## 一、本阶段完成内容

### 1. 数据库（`database/migrations/V5__fulfillment_aftersale.sql`）
- 扩展既有订单表：
  - `order_main`：`refunded_amount`（已退款金额），总订单状态扩展 `SHIPPED / COMPLETED / REFUNDED`。
  - `order_sub`：`refunded_amount`、`shipped_at`、`completed_at`，子订单状态支持 `PAID（待发货）/ SHIPPED（已发货）/ COMPLETED（已完成）/ REFUNDED（已退款）`。
  - `order_item`：`shipped_quantity`（已发数量）、`refunded_quantity`（已退数量）、`refunded_amount`（已退金额）。
- 新增 7 张表：
  - `order_delivery`：发货包裹（包裹号 `DL` 开头、订单/子订单/店铺、物流公司 `carrier`、物流单号 `tracking_no`、状态 `SHIPPED/DELIVERED`、备注、发货人、发货时间、签收时间）。
  - `order_delivery_item`：包裹明细（包裹 ID、订单明细 ID、本次发货数量）。
  - `order_logistics_trace`：物流轨迹节点（包裹 ID、节点时间、描述、所在地）。
  - `order_virtual_delivery`：虚拟商品交付记录（订单/子订单/明细/店铺、交付类型、交付内容、状态、交付时间）。
  - `aftersale`：售后单（售后单号 `AS` 开头、订单/子订单/明细/店铺/买家、类型 `REFUND_ONLY / RETURN_REFUND / EXCHANGE`、申请数量、退款金额、原因/描述/凭证、状态、商家备注/驳回原因、买家退货物流、换货物流、平台裁定结果/说明/时间、完成时间）。
  - `aftersale_log`：售后状态流转日志（前后状态、操作人类型 `BUYER/MERCHANT/PLATFORM/SYSTEM`、操作人 ID、备注、时间）。
  - `refund_record`：退款记录（退款单号 `RF` 开头、售后单/订单/子订单/明细/店铺/买家、金额、类型、渠道 `MOCK`、状态 `SUCCESS`、备注、时间）。
- 新增平台权限 `admin:aftersale:manage` 并授予 `SUPER_ADMIN`、`PLATFORM_FINANCE`。
- 更新 `home.notice` 文案，写入 `schema_migration`；迁移脚本可重复执行。

### 2. 后端（`com.miaomiao.*`）
| 模块 | 主要类 | 能力 |
|---|---|---|
| `fulfillment` | `OrderDelivery` / `OrderDeliveryItem` / `OrderLogisticsTrace` / `OrderVirtualDelivery`、`FulfillmentMapper`、`FulfillmentService`、`FulfillmentAutoConfirmJob`、`MerchantFulfillmentController` | **商家子订单列表/详情** `GET /api/shops/{shopId}/sub-orders?status=&keyword=&page=&size=`、`GET /api/shops/{shopId}/sub-orders/{subId}`（需 `shop:order:manage`；返回收货人、商品发货进度 `remainingShippable`、包裹与轨迹、是否可发货）；**多包裹发货** `POST /api/shops/{shopId}/sub-orders/{subId}/deliveries`（需 `shop:ship:manage`，body `{carrier, trackingNo, remark?, items:[{orderItemId, quantity}]}`）：同一子订单支持多次分批、不同物流发货；每次生成 `order_delivery` 包裹记录（`DL` 开头单号）+ 明细 + 轨迹“商家已发货，包裹等待XX揽收”；`order_item.shipped_quantity` 累加并按 `已发 + 已退 + 本次 <= 数量` 防超发；虚拟商品/已完成/已退款/已取消订单拦截发货；所有实体商品发完后子单 `PAID→SHIPPED`，并聚合总订单状态；**买家确认收货** `POST /api/orders/{id}/confirm-receipt {subOrderId?}`：可确认指定子单或全部已发货子单，子单 `SHIPPED→COMPLETED`、包裹置 `DELIVERED` 并追加签收轨迹、写日志，重复确认 400；**自动确认收货** `FulfillmentAutoConfirmJob` 每 60 秒扫描 `SHIPPED` 且 `shipped_at` 早于 `order.auto_confirm_days`（默认 7 天）的子单，自动完成并写 SYSTEM 日志与轨迹；**虚拟商品交付** `deliverVirtualItems`：支付成功时给所有 `VIRTUAL` 明细写 `order_virtual_delivery`（卡密写“卡密已发放，请在订单详情查看并复制使用”；数字文件取 SPU `virtual_file_url`；兑换码/会员/自定义各有说明文案），卡密本身仍写入 `order_card` 并在订单详情展示 |
| `aftersale` | `AfterSale` / `AfterSaleLog` / `RefundRecord`、`AftersaleMapper`、`AftersaleService`、`AftersaleController`、`ShopAftersaleController`、`AdminAftersaleController` | **买家**：`POST /api/orders/{id}/aftersales` 申请售后；`GET /api/aftersales?status=&page=&size=`、`GET /api/aftersales/{id}`、`POST /api/aftersales/{id}/cancel`（PENDING/WAIT_RETURN/REJECTED 可撤销）、`POST /api/aftersales/{id}/return-shipment`（WAIT_RETURN 填写退货物流→RETURNED）、`POST /api/aftersales/{id}/platform-intervene`（REJECTED 可申请平台介入→PLATFORM）。**商家**：`GET /api/shops/{shopId}/aftersales`、`GET .../{id}`、`POST .../{id}/approve`、`POST .../{id}/reject`、`POST .../{id}/confirm-return`（需 `shop:aftersale:manage`）。**平台**：`GET /api/admin/aftersales`、`GET .../{id}`、`POST .../{id}/resolve {result:"APPROVE"|"REJECT", remark}`（需 `admin:aftersale:manage`）。**规则**：仅 `PAID/SHIPPED/COMPLETED` 子单可申请；卡密商品（`CARD_KEY`）直接拒绝售后；其他虚拟商品仅支持 `REFUND_ONLY`；同一商品活跃售后占用数量（`PENDING/WAIT_RETURN/RETURNED/REJECTED/PLATFORM`），申请数量不得超过剩余可申请数量；退款金额 = 单价 × 数量（`EXCHANGE` 为 0）。**状态机**：`PENDING →（商家同意仅退款）→ REFUNDED`；`PENDING →（商家同意退货退款/换货）→ WAIT_RETURN →（买家填退货物流）→ RETURNED →（商家确认）→ REFUNDED / EXCHANGED`；`PENDING →（商家驳回）→ REJECTED →（买家申请平台介入）→ PLATFORM →（平台支持）→ REFUNDED（或换货走 WAIT_RETURN）/（平台驳回）→ CLOSED`。**退款落地** `doRefundEffects`：写 `refund_record`（`RF` 开头、`MOCK`、`SUCCESS`），累加明细/子单/总订单已退款数量与金额，实体商品未发货仅退款或退货退款时调用 `InventoryService.restoreSold` 回补可售库存，子单全部退完后置 `REFUNDED` 并聚合总订单状态（全退→`REFUNDED`、全部完成/退款且有完成→`COMPLETED`、全部已发/完成/退款且有发货→`SHIPPED`、否则有活跃已付子单→`PAID`） |
| `order` | `OrderMain` / `OrderSub` / `OrderItem`、`OrderService`、`OrderController` | 订单实体扩展履约/退款字段；订单详情新增顶层 `refundedAmount`、`deliveries[]`（包裹+物流轨迹）、`aftersales[]`、`refunds[]`、`autoConfirmDays`；子单新增 `refundedAmount/shippedAt/completedAt/deliveries/canConfirmReceipt` 与阶段 5 状态文案；商品明细新增 `shippedQuantity/refundedQuantity/refundedAmount/virtualDelivery/aftersales/canApplyAftersale`；状态文案扩展 `SHIPPED/COMPLETED/REFUNDED`；新增确认收货、申请售后入口接口 |
| `payment` | `PaymentService` | `completePayment` 支付成功后调用 `FulfillmentService.deliverVirtualItems(order, items)` 写入虚拟商品交付记录 |

### 3. 前端（Vue3 + Element Plus，响应式）
- **商家订单履约** `views/merchant/Orders.vue`（`/merchant/shops/:id/orders`）：状态标签页（全部/待发货/已发货/已完成/已退款）、搜索、子单卡片（收货人/商品发货进度/包裹与轨迹）；发货弹窗支持物流公司选择/自定义、物流单号、各实体商品剩余可发数量与备注，支持同一子订单多次分批发货。
- **商家售后处理** `views/merchant/Aftersales.vue`（`/merchant/shops/:id/aftersales`）：状态标签页（待处理/待买家退货/待商家收货/已退款/换货已寄出/商家已驳回/平台介入中/已关闭/全部）、搜索、售后卡片（商品/买家/类型/退款金额/原因与凭证/退货物流/换货物流/平台意见）；支持同意（仅退款立即模拟退款，退货/换货进入待买家退货）、驳回弹窗（必填原因）、确认收货弹窗（换货需填写新物流公司与单号）、进度详情时间线与退款记录。
- **平台售后介入** `views/admin/Aftersales.vue`（`/admin/aftersales`，权限 `admin:aftersale:manage`）：默认展示平台介入中售后单，状态筛选、关键字搜索、卡片列表；支持查看详情与流转日志、裁定弹窗（支持买家 / 驳回买家，必填 2~200 字平台处理说明，明确提示支持退款/支持换货/驳回后果）。
- **买家售后中心** `views/mall/Aftersales.vue`（`/aftersales`）：状态标签页、分页、售后卡片；待买家退货可填写退货物流、商家驳回可申请平台介入、待处理/待退货/已驳回可撤销；进度详情弹窗展示流转时间线与退款记录。
- **买家订单列表** `views/mall/Orders.vue`：状态标签新增待发货/已发货/已完成/已退款，状态文案更新；页头增加“退款/售后”入口；卡片展示已退款金额。
- **买家订单详情** `views/mall/OrderDetail.vue`：状态头部扩展 `SHIPPED/COMPLETED/REFUNDED`；子订单展示多个包裹（包裹号、物流公司/单号、状态、发货/签收时间、包裹商品与物流轨迹）及“确认收货”按钮；商品明细展示虚拟交付内容、已退款数量/金额、关联售后状态标签；支持“申请售后”弹窗（类型：仅退款/退货退款/换货，虚拟商品仅允许仅退款；数量上限、原因、问题描述、凭证说明，实时预览预计退款金额）；金额明细展示已退款金额，侧栏展示退款记录；页头提供售后记录入口。
- 路由与菜单：注册买家 `/aftersales`、商家 `/merchant/shops/:id/orders` 与 `/:id/aftersales`、平台 `/admin/aftersales`；`AdminLayout` 增加“售后介入处理”，`ShopManage` 增加“订单履约/售后处理”按钮；`api/index.js` 追加 `orderApi.confirmReceipt/applyAftersale`、`fulfillmentApi / shopAftersaleApi / aftersaleApi / adminAftersaleApi`。

## 二、验证结果

| 验证项 | 结果 |
|---|---|
| 数据库迁移 `V5__fulfillment_aftersale.sql` 本地 `miaomiao` 执行 | ✅ 成功，可重复执行 |
| 后端集成测试 `Phase5IntegrationTest`（4 用例：多包裹分批发货/超发拦截/确认收货/自动确认；虚拟交付与卡密售后拦截；仅退款→驳回→平台介入→平台支持全额退款；退货退款+换货+平台支持换货） | ✅ 4/4 通过 |
| 后端全量测试（Phase1 6 + InventoryConcurrency 3 + Phase2 4 + Phase3 3 + Phase4 5 + Phase5 4） | ✅ 25/25 通过 |
| 前端 `npm run build` | ✅ 构建成功（新增商家履约/商家售后/平台售后/买家售后 chunk 均生成） |
| HTTP 冒烟 `scripts/smoke-phase5.ps1`（真实 Spring Boot + MySQL + Redis，覆盖多包裹分批发货/超发 400/越权 403、虚拟交付、确认收货与重复确认 400、卡密售后拒绝、仅退款驳回→平台介入→支持退款、撤销重提、全额退款订单 REFUNDED 与库存回补、退货退款、换货+平台支持换货、超期自动确认任务，自动清理） | ✅ 50/50 通过 |
| 部署工作流 `.github/workflows/deploy.yml` | ✅ 推送 `main` 触发自动部署；服务器配置了 DB Secrets 时会自动执行 V5，未配置则需在服务器手动执行 `database/migrations/V5__fulfillment_aftersale.sql` |

## 三、关键业务规则
1. **发货与超发**：实体商品按数量维度分批发货，每次发货生成独立包裹（`DL` 开头）与物流轨迹；可用发货量 = `quantity - shipped_quantity - refunded_quantity`，超出返回 400；子订单内全部实体商品发完后子单变为 `SHIPPED`。
2. **确认收货**：买家可对指定已发货子单或全部已发货子单确认收货；发货满 `order.auto_confirm_days`（默认 7 天）由定时任务自动确认；确认后包裹签收并写入轨迹，子订单 `COMPLETED`。
3. **虚拟商品交付**：支付成功即交付并写交付记录；卡密类商品同时发放卡密并禁止售后，其他虚拟商品仅支持仅退款。
4. **售后状态机**：`PENDING → REFUNDED / WAIT_RETURN / REJECTED`；`WAIT_RETURN → RETURNED`；`RETURNED → REFUNDED / EXCHANGED`；`REJECTED → PLATFORM`；`PLATFORM → REFUNDED / WAIT_RETURN / CLOSED`；`PENDING/WAIT_RETURN/REJECTED → CANCELLED`。所有流转写 `aftersale_log`。
5. **退款与库存**：退款金额按明细单价 × 售后数量计算（换货为 0）；退款写 `refund_record` 并累加各层已退款金额/数量；未发货仅退款与退货退款回补可售库存，已发货仅退款不回补；子订单全部退完变为 `REFUNDED`，总订单状态由 `FulfillmentService.recomputeMainStatus` 聚合。
6. **权限**：商家履约需 `shop:order:manage`，发货需 `shop:ship:manage`，商家售后需 `shop:aftersale:manage`；平台裁定需 `admin:aftersale:manage`；越权统一 403。

## 四、已知限制与说明
1. 物流轨迹目前为发货/签收/自动确认等系统节点，未接入第三方物流查件接口；物流公司与单号由商家填写。
2. 退款统一为模拟原路退回（`channel=MOCK`），真实支付渠道退款在接入第三方支付后扩展。
3. 售后凭证为文字说明，暂不支持图片上传；平台介入为人工裁定，无自动判责。
4. 自动确认收货任务为进程内定时任务（每 60 秒），多实例部署时依赖状态条件更新避免重复完成（`WHERE status='SHIPPED'`）。
5. 换货确认寄出后仅记录新物流单号，不生成新的物流查询轨迹。

## 五、下一步（阶段 6：财务）
- 佣金规则与快照、商家结算、提现、资金流水、对账。