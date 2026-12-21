# 阶段 7 交付报告（运营一期 + 二期 WebSocket）

> 范围：平台/店铺优惠券与下单分摊、商品评价与商家回复、站内通知、营销活动、首页装修、运营统计（一期）；WebSocket 实时聊天与站内通知实时推送（二期）。
> 二期新增 `spring-boot-starter-websocket` 依赖与 `chat_message` 表（`database/migrations/V8__chat_websocket.sql`），详见第六节。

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

## 五、后续（阶段 8）

- 阶段 8 上线准备：并发库存、备份恢复、监控告警、部署验证。
- 生产 Nginx 如启用 WebSocket 直连，需要为 `/ws/` 或 `/api/ws/chat` 增加 Upgrade/Connection 代理头；未配置时前端已自动降级 HTTP 轮询。

## 六、阶段 7 二期：WebSocket 实时聊天与通知推送

### 1. 数据库迁移 `database/migrations/V8__chat_websocket.sql`
- 新增 `chat_message` 表：`sender_id`、`receiver_id`、`shop_id`、`content`、`msg_type`、`read_flag`、`read_at`、`created_at`，含会话索引 `(sender_id, receiver_id, id)`、接收方未读索引 `(receiver_id, read_flag)`、店铺索引 `shop_id`。
- `order_sub` 新增 `coupon_amount` 列，记录该子订单分摊的优惠券金额，作为结算/对账口径。

### 2. 后端 `com.miaomiao.chat`
- `ChatWebSocketHandler` + `ChatHandshakeInterceptor` + `WebSocketConfig`：基于 HttpSession(`JSESSIONID`) 鉴权握手，未登录返回 401；同时注册 `/ws/chat` 与 `/api/ws/chat`；支持 `PING/PONG`、`CHAT`（落库后推送接收方 `CHAT`、发送方 `ACK`）、`READ/READ_ACK`；在线会话表支持站内通知 `NOTIFICATION` 实时推送。
- `ChatService`：发送校验、会话列表（最新消息、未读数、对方昵称）、历史消息（拉取即已读）、标记已读、未读总数、联系人列表、店铺客服账号解析（商家负责人，回退管理员）。
- `ChatController` REST 兜底：`GET /api/chat/conversations`、`GET /api/chat/messages`、`POST /api/chat/messages`、`POST /api/chat/read`、`GET /api/chat/unread-count`、`GET /api/chat/contacts`、`GET /api/chat/shop-contact`。
- `OperationService.notify` 落库后调用 WebSocket 实时推送通知；`WS_ALLOWED_ORIGIN_PATTERNS` 支持配置允许的 Origin。

### 3. 前端
- `utils/chatSocket.js`：统一 WS 客户端，自动重连（指数退避）、心跳、事件订阅；地址由 `resolveWsUrl('/ws/chat')` 生成，无硬编码。
- `views/mall/Chat.vue`（`/chat`）：会话列表 + 消息窗口、在线状态、ACK 回填、离线自动 REST 兜底、5 秒轮询降级、联系人弹窗与直达参数。
- `MallLayout.vue`：消息/聊天/优惠券入口、未读角标、WS 通知弹窗与未读数刷新，WS 断开时轮询兜底。
- `ProductDetail.vue`、`ShopPage.vue` 增加「联系客服」入口。
- 修复一期页面重复解包 `res.data.data` 导致的空数据问题；结算与对账统一扣减 `order_sub.coupon_amount`（商家承担优惠券口径）。

### 4. 验证
- `Phase7ChatIntegrationTest`：注册两用户 → 未登录握手 401 → CONNECTED/PING-PONG → WS 实时收发与 ACK/落库 → REST 会话未读与历史已读 → REST 发消息 WS 实时达 → 站内通知实时推送 → 未登录 REST 401 / 自发自 400 / 空消息 ERROR。
- `mvn -q -f backend/pom.xml test` 全量通过；`npm run build` 成功。
- 历史订单 `order_sub.coupon_amount` 已按 `order_coupon.allocation_json` 回填；生产部署通过 GitHub Actions 自动执行 V8 迁移。