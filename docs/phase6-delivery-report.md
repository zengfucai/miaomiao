# 阶段 6 交付报告：财务（佣金与快照 / 商家结算 / 提现 / 资金流水 / 对账）

## 一、交付内容

### 1. 数据库迁移

`database/migrations/V6__finance_settlement.sql`（幂等，可重复执行）：

| 表 | 用途 |
|---|---|
| `commission_rule` | 平台佣金规则：全平台 / 按类目 / 按店铺，支持费率、优先级、启用停用 |
| `order_commission` | 订单佣金快照：按订单明细记录规则名称、费率、计佣基数、佣金、已退基数与已退佣金 |
| `merchant_account` | 店铺资金账户：可用余额、提现冻结金额、累计收入、累计提现 |
| `merchant_settlement` | 商家结算单：按子订单生成，记录货款、运费、退款、佣金、应结金额与状态 |
| `withdrawal_request` | 商家提现申请：收款信息、金额、待审核 / 已打款 / 已驳回 |
| `fund_ledger` | 商家资金流水：记录金额、可用变动、冻结变动、变动后余额与业务关联 |
| `finance_reconciliation` | 平台财务对账记录：区间收款、退款、佣金、结算、未结算、差异与分店铺明细 |

初始化默认全平台佣金规则 5%（支付宝/微信等渠道费另行约定时可在后台调整）。

### 2. 后端模块 `com.miaomiao.finance`

- **佣金规则**：`GET/POST/PUT /api/admin/finance/commission-rules`
  - 规则匹配优先级：店铺规则 > 类目规则 > 全平台规则；同一范围按 `priority` 降序、`id` 降序。
  - 校验费率范围 0~1、范围对象存在性。
- **佣金快照**：支付成功时按订单明细生成快照，锁定当时规则名称与费率，后续改规则不影响历史订单。
- **商家结算**：
  - 订单确认收货（买家确认 / 自动确认）后按子订单生成待结算单；
  - 纯虚拟商品支付交付后即生成待结算单；
  - 应结金额 = 商品小计 - 已退款 + 运费 - 净佣金（最低为 0）；
  - 平台 `POST /api/admin/finance/settlements/{id}/settle` 结算入账到商家可用余额，写入资金流水，佣金快照标记 `SETTLED`，重复结算被拒绝。
- **售后退款联动**：
  - 退款完成后按剩余计佣基数重算佣金（四舍五入到分），记录 `refunded_commission_amount`，全额退款佣金标记 `WAIVED`；
  - 待结算单同步减少应结金额；子订单全部退款时关闭待结算单；
  - 已结算订单产生退款时，自动生成负向调整并扣减商家可用余额，写 `REFUND_ADJUSTMENT` 流水。
- **提现**：
  - 商家申请：`POST /api/shops/{shopId}/finance/withdrawals`，校验权限、金额与收款信息，冻结相应金额；
  - 平台审核：`POST /api/admin/finance/withdrawals/{id}/approve`（打款，扣减冻结并累计已提现）、`/reject`（驳回并解冻）；
  - 支持账户汇总、结算单 / 佣金明细 / 提现记录 / 资金流水分页查询。
- **平台对账**：
  - `POST /api/admin/finance/reconciliations/generate` 按日期区间核对：支付、退款、净收款、佣金、结算总额、未结算、区间结算入账、待结算、提现打款与差异；
  - 生成分店铺明细并持久化，`checkDiff = 0` 为 `BALANCED`，否则 `DIFF`；
  - 提供总览统计与对账记录查询。
- **权限隔离**：
  - 平台接口受 `admin:finance:manage` 保护；
  - 商家查询要求 `shop:finance:view`，提现要求 `shop:finance:operate`，买家及无权限店铺人员返回 403。

### 3. 前端页面

- 商家端：`/merchant/shops/:id/finance`（`frontend/src/views/merchant/Finance.vue`）
  - 账户卡片：可用余额、冻结金额、待结算金额、累计收入、累计提现；
  - 页签：结算单、佣金明细、资金流水、提现记录；
  - 申请提现弹窗（金额、收款户名、开户行、收款账号、备注）。
  - 店铺管理页新增「财务结算」入口。
- 平台端：`/admin/finance`（`frontend/src/views/admin/Finance.vue`），后台菜单新增「财务结算对账」
  - 总览：待结算、待审核提现、累计佣金、累计已结算、累计已提现、商家账户余额；
  - 页签：商家结算（单笔结算）、提现审核（通过打款 / 驳回）、佣金规则（新增 / 编辑）、佣金明细、资金流水、平台对账（按区间生成、查看分店铺明细）。
- 新增 API 客户端：`shopFinanceApi`、`adminFinanceApi`。

### 4. 测试与验证

- 新增 `backend/src/test/java/com/miaomiao/Phase6IntegrationTest.java`（3 个用例）：
  1. 佣金快照 → 确认收货生成结算单 → 平台结算 → 提现申请/驳回/打款 → 对账账平；
  2. 售后退款联动佣金与已结算账户扣减；
  3. 店铺规则优先于全平台规则，停用后回落默认费率。
- 后端全量测试：**28/28 通过**（原 25 + 新增 3）。
- 前端 `npm run build`：成功。
- 新增 `scripts/smoke-phase6.ps1`（UTF-8 BOM，复用 `smoke-config.ps1`）：**21/21 通过**，覆盖规则、佣金快照、结算、提现、退款联动、流水、对账、总览与越权 403。

## 二、关键业务口径

- 佣金比例以小数存储：`0.0500` 表示 5%。
- 计佣基数为订单明细商品小计（不含运费）；运费归商家。
- 结算单按子订单唯一，应结金额 `= max(0, goods_amount - refunded_amount + freight_amount - net_commission)`。
- 商家账户余额允许因已结算订单退款调整出现扣减；提现只能提取可用余额。
- 资金流水字段：`amount` 为业务发生额，`available_change` / `frozen_change` 为账户可用与冻结的实际增减。

## 三、后续阶段

- 阶段 7：运营（优惠券与分摊、营销活动、评价、WebSocket 聊天、通知、首页装修、统计）。