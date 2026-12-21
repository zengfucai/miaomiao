# 阶段 7 交付报告（运营一期）

> 范围：平台/店铺优惠券与下单分摊、商品评价与商家回复、站内通知、营销活动、首页装修、运营统计。
> 说明：阶段 7 规划中的 **WebSocket 实时聊天 / 实时推送** 未包含在本期，列为后续二期，届时新增 `spring-boot-starter-websocket` 依赖与聊天表。

## 一、数据库迁移 `database/migrations/V7__operation_phase1.sql`

| 表 | 用途 |
|---|---|
| `coupon_template` | 优惠券模板：PLATFORM 平台券 / SHOP 店铺券、面额、门槛、总量、已领数、每人限领、有效期、状态（ACTIVE/PAUSED/ENDED） |
| `user_coupon` | 用户领取的券：券码、状态 UNUSED/USED/EXPIRED、使用时间、关联订单 |
| `order_coupon` | 订单用券记录：优惠金额、`allocation_json` 各店铺分摊金额、状态 USED/RELEASED |
| `product_review` | 商品评价：订单明细唯一（一单一评）、评分 1~5、内容、图片 JSON、匿名、商家回复 |
| `notification` | 站内通知：类型、标题、内容、业务关联、已读标记 |
| `marketing_activity` | 营销活动：满减/折扣/新人专享、规则 JSON、活动时间、状态 |

同时向 `system_config` 种子写入 `home.banners`（首页轮播卡片 JSON 数组）与 `home.featured_spu_ids`（首页精选商品）。

## 二、后端实现（包 `com.miaomiao.operation`）

### 1. 优惠券与下单分摊
- 平台端：`GET/POST /api/admin/operation/coupons`、`POST /api/admin/operation/coupons/{id}/status`（需 `admin:overview:view`）。
- 店铺端：`GET/POST /api/shops/{shopId}/coupons`、`POST /api/shops/{shopId}/coupons/{id}/status`（要求 `shop:setting:manage`，只可操作本店券）。
- 买家端：`GET /api/mall/coupons`（公开可领列表）、`POST /api/coupons/{templateId}/claim`（行锁校验库存、限领、时间窗）、`GET /api/coupons/mine?status=`。
- 下单联动（`OrderService.create`）：
  - 新增请求字段 `userCouponId`；`OperationService.prepareCoupon` 行锁校验归属、状态、有效期、模板状态、门槛（店铺券按该店商品金额判断）。
  - **分摊规则**：店铺券优惠全部计入该店铺；平台券按各店铺商品金额占比分摊，尾差计入最后一个店铺（分摊合计严格等于优惠金额）。优惠上限为商品金额，并保证订单至少实付 0.01 元。
  - 主订单 `payable_amount = 商品总额 + 运费 - 优惠`；子订单 `payable_amount = 该店商品 + 该店运费 - 该店分摊`（下限 0.01）。
  - 写 `order_coupon` 并将用户券置为 USED；订单详情 `coupon` 字段返回用券与分摊信息。
- 取消退券：`doCancel`（买家取消与超时关闭共用）调用 `releaseCouponForOrder`，`order_coupon` 置 RELEASED、用户券恢复 UNUSED 并清空订单关联。

### 2. 商品评价
- `POST /api/orders/{orderId}/reviews`：校验订单归属、子订单必须 `COMPLETED`、订单明细归属、订单明细唯一评价；评分 1~5、内容 ≤1000、支持图片数组与匿名。
- `GET /api/mall/products/{spuId}/reviews`（公开）：分页列表 + 总数 + 平均分，匿名脱敏为「匿名用户」。
- `GET /api/shops/{shopId}/reviews`、`POST /api/shops/{shopId}/reviews/{reviewId}/reply`（店铺管理权限，越权 403）。
- `GET /api/reviews/mine`：买家我的评价。

### 3. 站内通知
- `GET /api/notifications`、`GET /api/notifications/unread-count`、`POST /api/notifications/{id}/read`、`POST /api/notifications/read-all`。
- 已接入业务钩子：下单成功（OrderService.create）、支付成功（PaymentService.completePayment）、订单取消/超时关闭（OrderService.doCancel，含优惠券退回提示）。

### 4. 营销活动
- `GET/POST /api/admin/operation/activities`、`POST /api/admin/operation/activities/{id}/status`；类型 `FULL_REDUCTION/DISCOUNT/NEW_USER`，规则 JSON 原样保存。
- `GET /api/mall/activities`（公开）：仅返回 ACTIVE 且当前时间在活动区间内的活动。

### 5. 首页装修
- `GET/PUT /api/admin/operation/home-config`，可管理 `home.banner_title`、`home.banner_subtitle`、`home.notice`、`home.banners`（校验必须为 JSON 数组）、`search.hot_keywords`、`home.featured_spu_ids`（校验为逗号分隔数字）。
- `GET /api/mall/home-content`（公开）：返回首页配置 + 进行中活动聚合。

### 6. 运营统计
- `GET /api/admin/operation/stats`：用户数、营业店铺数、在售商品数、订单数、已支付订单数、累计净 GMV、今日 GMV/订单、累计退款、平台佣金、评价数与均分、优惠券领取/核销数、热销商品 TOP5。

## 三、前端实现

| 页面 | 路由 | 说明 |
|---|---|---|
| 优惠券中心 `views/mall/Coupons.vue` | `/coupons` | 领券中心 + 我的优惠券（全部/未使用/已使用/已过期筛选），卡片式美化 |
| 消息通知 `views/mall/Notifications.vue` | `/notifications` | 未读高亮、分页、单条/全部已读、订单消息点击跳转订单详情 |
| 店铺评价管理 `views/merchant/Reviews.vue` | `/merchant/shops/:id/reviews` | 评分展示、回复/修改回复 |
| 店铺优惠券 `views/merchant/Coupons.vue` | `/merchant/shops/:id/coupons` | 新建店铺券、发放进度条、暂停/恢复/结束 |
| 运营中心 `views/admin/Operation.vue` | `/admin/operation` | 统计卡片 + 热销榜、平台券管理、营销活动管理、首页装修表单 |

同时新增 `operationApi`、`adminOperationApi`、`shopOperationApi`，并在后台左侧菜单增加「运营中心」。所有请求均走统一 `http` 实例（`VITE_API_BASE_URL`，默认相对路径 `/api`），未新增任何硬编码地址。

## 四、验证记录

- 数据库：本地 MySQL 已执行 `V7__operation_phase1.sql`。
- 后端：`mvn -q -f backend/pom.xml test` 全部通过（含新增 `Phase7OperationIntegrationTest` 3 个用例：券创建/领取/跨店分摊 6.67+13.33/核销退回、门槛与归属校验、首页装修/活动/统计/评价状态校验与越权隔离）。
- 前端：`npm run build` 成功，新增页面均正确分包。
- 冒烟：`scripts/smoke-phase7.ps1`（全链路真实接口：建店上架 → 建平台券 → 领取/限领 → 下单抵扣 180.00 → 取消退券/通知 → 再次下单支付发货收货 → 评价/商家回复 → 活动/首页/统计/越权）真实接口冒烟 **27/27 通过**）。

## 五、后续（阶段 7 二期 / 阶段 8）

- WebSocket 实时聊天与实时消息推送（需新增 `spring-boot-starter-websocket` 依赖及会话/消息表）。
- 结算与佣金口径中的平台优惠券成本承担规则如需平台承担，可在 `FinanceService` 按 `order_coupon.allocation_json` 做进一步扩展。
- 阶段 8 上线准备：并发库存、备份恢复、监控告警、部署验证。