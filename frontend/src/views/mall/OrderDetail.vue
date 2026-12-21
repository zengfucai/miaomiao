<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, CopyDocument, Clock, Location, Wallet, BankCard } from '@element-plus/icons-vue'
import { orderApi, paymentApi } from '../../api'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const order = ref(null)
const paying = ref(false)
const cancelling = ref(false)
const deadline = ref(0)
const nowTs = ref(Date.now())
let timer = null
let expiredReloaded = false

const offlineDialog = ref(false)
const offlineInfo = ref(null)
const offlineInfoLoading = ref(false)
const offlineSubmitting = ref(false)
const offlineForm = reactive({ payerName: '', transferNo: '', remark: '' })

const statusMeta = {
  PENDING_PAYMENT: { text: '待支付', type: 'warning', icon: '⏳', desc: '请在倒计时结束前完成支付，超时订单将自动取消' },
  PAYMENT_REVIEW: { text: '线下转账审核中', type: 'primary', icon: '🏦', desc: '转账凭证已提交，平台财务核实到账后订单将自动变为已支付' },
  PAID: { text: '已支付', type: 'success', icon: '✅', desc: '支付成功！商家备货与发货进度将在阶段 5 开放' },
  CANCELLED: { text: '已取消', type: 'info', icon: '🚫', desc: '订单已取消，占用的库存已释放' }
}

const meta = computed(() => statusMeta[order.value?.status] || { text: order.value?.statusText || '', type: 'info', icon: '📦', desc: '' })
const remaining = computed(() => {
  if (!order.value || order.value.status !== 'PENDING_PAYMENT' || !deadline.value) return 0
  return Math.max(0, Math.floor((deadline.value - nowTs.value) / 1000))
})
const countdownText = computed(() => {
  const s = remaining.value
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}`
})
const latestOfflinePayment = computed(() => {
  const list = order.value?.payments || []
  return list.find((p) => p.method === 'OFFLINE_TRANSFER') || null
})

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

function applyOrder (data) {
  order.value = data
  expiredReloaded = false
  if (data.status === 'PENDING_PAYMENT') {
    const secs = data.remainingSeconds != null ? data.remainingSeconds : 0
    deadline.value = Date.now() + secs * 1000
  } else {
    deadline.value = 0
  }
}

async function load () {
  loading.value = true
  try {
    const data = await orderApi.detail(route.params.id)
    applyOrder(data)
  } catch (e) {
    setTimeout(() => router.replace('/orders'), 600)
  } finally {
    loading.value = false
  }
}

async function reload () {
  const data = await orderApi.detail(route.params.id)
  applyOrder(data)
}

function tick () {
  nowTs.value = Date.now()
  if (order.value?.status === 'PENDING_PAYMENT' && deadline.value && nowTs.value >= deadline.value && !expiredReloaded) {
    expiredReloaded = true
    setTimeout(() => reload().catch(() => {}), 2500)
  }
}

function copy (text, label = '内容') {
  if (!text) return
  const done = () => ElMessage.success(`${label}已复制`)
  if (navigator.clipboard?.writeText) {
    navigator.clipboard.writeText(text).then(done).catch(() => fallbackCopy(text, done))
  } else {
    fallbackCopy(text, done)
  }
}

function fallbackCopy (text, done) {
  const ta = document.createElement('textarea')
  ta.value = text
  ta.style.position = 'fixed'
  ta.style.opacity = '0'
  document.body.appendChild(ta)
  ta.select()
  try {
    document.execCommand('copy')
    done()
  } catch (e) {
    ElMessage.warning('复制失败，请手动选择复制')
  }
  document.body.removeChild(ta)
}

async function payMock () {
  await ElMessageBox.confirm(
    `确认使用模拟支付支付 ¥${Number(order.value.payableAmount).toFixed(2)} 吗？演示环境将即时到账。`,
    '模拟支付',
    { type: 'info', confirmButtonText: '确认支付', cancelButtonText: '取消' }
  )
  paying.value = true
  try {
    const data = await orderApi.payMock(order.value.id)
    applyOrder(data)
    ElMessage.success('支付成功！')
  } finally {
    paying.value = false
  }
}

async function openOffline () {
  offlineDialog.value = true
  offlineForm.payerName = ''
  offlineForm.transferNo = ''
  offlineForm.remark = ''
  if (!offlineInfo.value) {
    offlineInfoLoading.value = true
    try {
      offlineInfo.value = await paymentApi.offlineInfo()
    } finally {
      offlineInfoLoading.value = false
    }
  }
}

async function submitOffline () {
  if (offlineForm.payerName.trim().length < 2) {
    ElMessage.warning('请填写付款人姓名（至少 2 个字符）')
    return
  }
  if (offlineForm.transferNo.trim().length < 4) {
    ElMessage.warning('请填写转账流水号/回单号（至少 4 个字符）')
    return
  }
  offlineSubmitting.value = true
  try {
    const data = await orderApi.payOffline(order.value.id, {
      payerName: offlineForm.payerName.trim(),
      transferNo: offlineForm.transferNo.trim(),
      remark: offlineForm.remark.trim() || undefined,
      amount: order.value.payableAmount
    })
    applyOrder(data)
    offlineDialog.value = false
    ElMessage.success('转账凭证已提交，等待平台财务审核')
  } finally {
    offlineSubmitting.value = false
  }
}

async function cancelOrder () {
  await ElMessageBox.confirm('确定取消该订单吗？取消后占用的库存会立即释放。', '取消订单', {
    type: 'warning',
    confirmButtonText: '确定取消',
    cancelButtonText: '再想想'
  })
  cancelling.value = true
  try {
    const data = await orderApi.cancel(order.value.id)
    applyOrder(data)
    ElMessage.success('订单已取消')
  } finally {
    cancelling.value = false
  }
}

onMounted(() => {
  load()
  timer = setInterval(tick, 1000)
})
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<template>
  <div class="mm-page order-detail-page">
    <div class="detail-top">
      <el-button text :icon="ArrowLeft" @click="router.push('/orders')">返回我的订单</el-button>
    </div>

    <div v-if="loading && !order" class="mm-card" style="min-height: 260px" v-loading="true"></div>

    <template v-else-if="order">
      <!-- 状态横幅 -->
      <div class="status-banner" :class="`st-${order.status.toLowerCase()}`">
        <div class="banner-left">
          <div class="banner-icon">{{ meta.icon }}</div>
          <div>
            <div class="banner-title">{{ meta.text }}</div>
            <div class="banner-desc">
              <template v-if="order.status === 'PENDING_PAYMENT'">
                {{ meta.desc }}，剩余 <b class="countdown">{{ countdownText }}</b>
              </template>
              <template v-else-if="order.status === 'CANCELLED'">
                {{ order.cancelReason || meta.desc }}（{{ order.cancelledAt?.replace('T', ' ') }}）
              </template>
              <template v-else>{{ meta.desc }}</template>
            </div>
          </div>
        </div>
        <div class="banner-right">
          <span class="order-no-label">订单号</span>
          <span class="order-no">{{ order.orderNo }}</span>
          <el-button text size="small" :icon="CopyDocument" @click="copy(order.orderNo, '订单号')">复制</el-button>
        </div>
      </div>

      <!-- 待支付：支付操作面板 -->
      <div v-if="order.status === 'PENDING_PAYMENT'" class="mm-card pay-panel">
        <div class="pay-head">
          <div>
            <div class="pay-title">💳 选择支付方式</div>
            <div class="mm-muted">应付金额 <b class="pay-amount">¥{{ Number(order.payableAmount).toFixed(2) }}</b>，请在 {{ countdownText }} 内完成支付</div>
          </div>
        </div>
        <div class="pay-methods">
          <div class="pay-method mock" @click="payMock">
            <div class="pm-icon">⚡</div>
            <div class="pm-info">
              <div class="pm-name">模拟支付</div>
              <div class="pm-desc">演示环境即时到账，支付后立即确认库存并发放卡密</div>
            </div>
            <el-button type="primary" round :loading="paying" @click.stop="payMock">立即支付</el-button>
          </div>
          <div class="pay-method offline" @click="openOffline">
            <div class="pm-icon">🏦</div>
            <div class="pm-info">
              <div class="pm-name">线下转账</div>
              <div class="pm-desc">向平台收款账户转账后提交回单号，财务审核通过即支付成功</div>
            </div>
            <el-button type="warning" plain round @click.stop="openOffline">提交转账凭证</el-button>
          </div>
        </div>
        <div class="pay-footer">
          <el-button text type="danger" :loading="cancelling" @click="cancelOrder">取消订单</el-button>
          <span class="mm-muted">取消后库存立即释放，购物车需重新加购</span>
        </div>
      </div>

      <!-- 线下转账审核中 -->
      <div v-else-if="order.status === 'PAYMENT_REVIEW'" class="mm-card review-panel">
        <div class="review-title">🏦 线下转账凭证已提交，等待平台财务审核</div>
        <div v-if="latestOfflinePayment" class="review-grid">
          <div><span class="mm-muted">付款人</span><b>{{ latestOfflinePayment.payerName }}</b></div>
          <div><span class="mm-muted">转账流水号</span><b>{{ latestOfflinePayment.channelTxnNo }}</b></div>
          <div><span class="mm-muted">转账金额</span><b>¥{{ Number(latestOfflinePayment.amount).toFixed(2) }}</b></div>
          <div><span class="mm-muted">提交时间</span><b>{{ latestOfflinePayment.createdAt?.replace('T', ' ') }}</b></div>
          <div v-if="latestOfflinePayment.remark" class="full"><span class="mm-muted">备注</span><b>{{ latestOfflinePayment.remark }}</b></div>
        </div>
        <div class="review-actions">
          <span class="mm-muted">审核期间库存已为你保留，无需重复支付</span>
          <el-button type="primary" plain round size="small" @click="reload">刷新审核状态</el-button>
        </div>
      </div>

      <div class="detail-grid">
        <div class="detail-main">
          <!-- 收货信息 -->
          <div class="mm-card">
            <h2 class="section-title">📍 收货信息</h2>
            <div class="receiver-box">
              <div class="receiver-line">
                <span class="r-name">{{ order.receiver.name }}</span>
                <span class="r-phone">{{ order.receiver.phone }}</span>
              </div>
              <div class="r-address">
                <el-icon><Location /></el-icon>
                <span>{{ order.receiver.fullAddress }}</span>
              </div>
              <div v-if="order.buyerRemark" class="buyer-remark">买家留言：{{ order.buyerRemark }}</div>
            </div>
          </div>

          <!-- 商品与子订单 -->
          <div class="mm-card">
            <h2 class="section-title">🛍️ 商品清单（{{ order.subOrders?.length || 0 }} 个店铺子订单）</h2>
            <div v-for="sub in order.subOrders" :key="sub.id" class="sub-order">
              <div class="sub-head">
                <div class="sub-shop">
                  🏪 <b>{{ sub.shopName }}</b>
                  <span class="mm-muted">子订单号：{{ sub.subOrderNo }}</span>
                </div>
                <el-tag size="small" effect="plain" round>{{ sub.statusText }}</el-tag>
              </div>
              <div v-for="item in sub.items" :key="item.id" class="order-item">
                <div class="item-row">
                  <div class="item-img" @click="router.push(`/products/${item.spuId}`)">
                    <img v-if="item.imageUrl" :src="item.imageUrl" :alt="item.spuName" />
                    <span v-else>🐱</span>
                  </div>
                  <div class="item-main">
                    <router-link :to="`/products/${item.spuId}`" class="item-name">{{ item.spuName }}</router-link>
                    <div class="item-spec">
                      <span v-if="specText(item.spec)">{{ specText(item.spec) }}</span>
                      <span v-else class="mm-muted">默认规格</span>
                      <span v-if="item.productType === 'VIRTUAL'" class="virtual-chip">
                        虚拟{{ item.virtualDeliveryType === 'CARD_KEY' ? ' · 卡密' : '' }}
                      </span>
                    </div>
                  </div>
                  <div class="item-price">¥{{ Number(item.unitPrice).toFixed(2) }}</div>
                  <div class="item-qty">× {{ item.quantity }}</div>
                  <div class="item-total">¥{{ Number(item.totalAmount).toFixed(2) }}</div>
                </div>
                <!-- 已发放卡密 -->
                <div v-if="item.cards && item.cards.length" class="cards-box">
                  <div class="cards-label">🔑 已发放卡密（{{ item.cards.length }} 张）</div>
                  <div v-for="c in item.cards" :key="c.id" class="card-row">
                    <code class="card-content">{{ c.cardContent }}</code>
                    <el-button text size="small" :icon="CopyDocument" @click="copy(c.cardContent, '卡密')">复制</el-button>
                  </div>
                </div>
              </div>
              <div class="sub-foot">
                <span>货款 ¥{{ Number(sub.goodsAmount).toFixed(2) }}</span>
                <span>运费 {{ Number(sub.freightAmount) === 0 ? '¥0.00（包邮）' : '¥' + Number(sub.freightAmount).toFixed(2) }}</span>
                <span>小计 <b>¥{{ Number(sub.payableAmount).toFixed(2) }}</b></span>
              </div>
            </div>
          </div>

          <!-- 状态时间线 -->
          <div class="mm-card">
            <h2 class="section-title">🕘 订单动态</h2>
            <div class="timeline">
              <div v-for="(l, idx) in order.statusLogs" :key="l.id" class="tl-item" :class="{ last: idx === order.statusLogs.length - 1 }">
                <div class="tl-dot"></div>
                <div class="tl-body">
                  <div class="tl-title">
                    {{ l.toStatusText }}
                    <span class="tl-op">{{ l.operatorTypeText }}</span>
                  </div>
                  <div class="tl-desc">{{ l.remark }}</div>
                  <div class="tl-time">{{ l.createdAt?.replace('T', ' ') }}</div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 右侧金额与支付记录 -->
        <aside class="detail-side">
          <div class="mm-card">
            <h2 class="section-title">💰 金额明细</h2>
            <div class="amount-line"><span>商品总额</span><span>¥{{ Number(order.goodsAmount).toFixed(2) }}</span></div>
            <div class="amount-line"><span>运费总额</span><span>{{ Number(order.freightAmount) === 0 ? '¥0.00（包邮）' : '¥' + Number(order.freightAmount).toFixed(2) }}</span></div>
            <div class="amount-line total"><span>应付总额</span><span class="big">¥{{ Number(order.payableAmount).toFixed(2) }}</span></div>
            <div v-if="order.paidAt" class="amount-line paid"><span>实付金额</span><span>¥{{ Number(order.paidAmount).toFixed(2) }}</span></div>
            <div class="meta-lines">
              <div><span>下单时间</span><span>{{ order.createdAt?.replace('T', ' ') }}</span></div>
              <div v-if="order.paidAt"><span>支付时间</span><span>{{ order.paidAt.replace('T', ' ') }}</span></div>
              <div v-if="order.paymentMethod"><span>支付方式</span><span>{{ order.paymentMethodText }}</span></div>
            </div>
          </div>

          <div class="mm-card" v-if="order.payments && order.payments.length">
            <h2 class="section-title">🧾 支付记录</h2>
            <div v-for="p in order.payments" :key="p.id" class="payment-item">
              <div class="pi-top">
                <span class="pi-method">{{ p.methodText }}</span>
                <el-tag size="small" :type="p.status === 'SUCCESS' ? 'success' : p.status === 'PENDING' ? 'warning' : 'info'" effect="light">
                  {{ p.statusText }}
                </el-tag>
              </div>
              <div class="pi-amount">¥{{ Number(p.amount).toFixed(2) }}</div>
              <div class="pi-line"><span>支付单号</span><span>{{ p.paymentNo }}</span></div>
              <div v-if="p.channelTxnNo" class="pi-line"><span>交易/回单号</span><span>{{ p.channelTxnNo }}</span></div>
              <div v-if="p.payerName" class="pi-line"><span>付款人</span><span>{{ p.payerName }}</span></div>
              <div v-if="p.reviewRemark" class="pi-line"><span>审核意见</span><span>{{ p.reviewRemark }}</span></div>
              <div class="pi-time">{{ p.createdAt?.replace('T', ' ') }}</div>
            </div>
          </div>
        </aside>
      </div>
    </template>

    <!-- 线下转账弹窗 -->
    <el-dialog v-model="offlineDialog" title="🏦 线下转账" width="560px" append-to-body>
      <div v-loading="offlineInfoLoading">
        <div class="offline-amount-box">
          <span>请转账金额</span>
          <b>¥{{ Number(order?.payableAmount || 0).toFixed(2) }}</b>
        </div>
        <div class="offline-account" v-if="offlineInfo">
          <div class="oa-row">
            <span class="oa-label">收款户名</span>
            <span class="oa-val">{{ offlineInfo.accountName }}</span>
            <el-button text size="small" :icon="CopyDocument" @click="copy(offlineInfo.accountName, '户名')">复制</el-button>
          </div>
          <div class="oa-row">
            <span class="oa-label">开户银行</span>
            <span class="oa-val">{{ offlineInfo.bankName }}</span>
          </div>
          <div class="oa-row">
            <span class="oa-label">收款账号</span>
            <span class="oa-val mono">{{ offlineInfo.accountNo }}</span>
            <el-button text size="small" :icon="CopyDocument" @click="copy(offlineInfo.accountNo, '账号')">复制</el-button>
          </div>
          <div class="oa-tip">💡 {{ offlineInfo.tip }}</div>
        </div>
        <el-form label-position="top" class="offline-form">
          <el-form-item label="付款人姓名" required>
            <el-input v-model="offlineForm.payerName" maxlength="60" placeholder="与银行转账付款人一致" />
          </el-form-item>
          <el-form-item label="转账流水号 / 回单号" required>
            <el-input v-model="offlineForm.transferNo" maxlength="80" placeholder="银行回单上的交易流水号，便于财务核对" />
          </el-form-item>
          <el-form-item label="备注（选填）">
            <el-input v-model="offlineForm.remark" type="textarea" :rows="2" maxlength="200" placeholder="如：转账时间、转账银行等" />
          </el-form-item>
        </el-form>
        <div class="mm-muted offline-notice">提交后订单将进入「线下转账审核中」，平台财务确认到账后自动完成支付。</div>
      </div>
      <template #footer>
        <el-button @click="offlineDialog = false">取消</el-button>
        <el-button type="primary" :loading="offlineSubmitting" @click="submitOffline">我已转账，提交凭证</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.detail-top {
  margin-bottom: 8px;
}
.status-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  border-radius: 14px;
  padding: 22px 24px;
  background: linear-gradient(120deg, #fff7f2 0%, #ffffff 100%);
  border: 1px solid #ffe0d2;
  margin-bottom: 16px;
}
.status-banner.st-payment_review {
  background: linear-gradient(120deg, #eef5ff 0%, #ffffff 100%);
  border-color: #cfe0ff;
}
.status-banner.st-paid {
  background: linear-gradient(120deg, #edfbf3 0%, #ffffff 100%);
  border-color: #c6efd8;
}
.status-banner.st-cancelled {
  background: linear-gradient(120deg, #f5f6f8 0%, #ffffff 100%);
  border-color: #e2e5ea;
}
.banner-left {
  display: flex;
  align-items: center;
  gap: 16px;
}
.banner-icon {
  font-size: 40px;
  line-height: 1;
}
.banner-title {
  font-size: 22px;
  font-weight: 700;
  margin-bottom: 4px;
}
.banner-desc {
  font-size: 13px;
  color: var(--mm-text-secondary);
  line-height: 1.6;
}
.countdown {
  color: var(--mm-primary);
  font-size: 15px;
  font-variant-numeric: tabular-nums;
}
.banner-right {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}
.order-no-label {
  color: var(--mm-text-secondary);
}
.order-no {
  font-weight: 600;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.pay-panel {
  margin-bottom: 16px;
  border: 1.5px solid #ffd6c7;
  background: #fffdfb;
}
.pay-title {
  font-size: 17px;
  font-weight: 600;
  margin-bottom: 4px;
}
.pay-amount {
  color: var(--mm-primary);
  font-size: 20px;
}
.pay-methods {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 12px;
  margin-top: 14px;
}
.pay-method {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border: 1px solid var(--mm-border);
  border-radius: 12px;
  background: #fff;
  cursor: pointer;
  transition: all 0.2s;
}
.pay-method:hover {
  border-color: var(--mm-primary);
  box-shadow: 0 6px 18px rgba(255, 107, 53, 0.1);
}
.pm-icon {
  width: 42px;
  height: 42px;
  border-radius: 10px;
  background: var(--mm-primary-soft);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  flex-shrink: 0;
}
.pay-method.offline .pm-icon {
  background: #fff7e8;
}
.pm-info {
  flex: 1;
  min-width: 0;
}
.pm-name {
  font-size: 15px;
  font-weight: 600;
}
.pm-desc {
  font-size: 12px;
  color: var(--mm-text-secondary);
  margin-top: 2px;
  line-height: 1.5;
}
.pay-footer {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
}
.review-panel {
  margin-bottom: 16px;
  border: 1.5px solid #cfe0ff;
  background: #fbfdff;
}
.review-title {
  font-size: 16px;
  font-weight: 600;
  margin-bottom: 12px;
}
.review-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 10px 16px;
}
.review-grid > div {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 14px;
}
.review-grid > div.full {
  grid-column: 1 / -1;
}
.review-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 14px;
  gap: 10px;
  flex-wrap: wrap;
}
.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 330px;
  gap: 16px;
  align-items: start;
}
.detail-side {
  position: sticky;
  top: 86px;
}
.section-title {
  margin: 0 0 14px;
  font-size: 16px;
}
.receiver-box {
  font-size: 14px;
}
.receiver-line {
  display: flex;
  gap: 10px;
  align-items: baseline;
  margin-bottom: 6px;
}
.r-name {
  font-size: 16px;
  font-weight: 600;
}
.r-phone {
  color: var(--mm-text-secondary);
}
.r-address {
  display: flex;
  gap: 6px;
  color: var(--mm-text-secondary);
  line-height: 1.6;
}
.r-address .el-icon {
  margin-top: 3px;
  color: var(--mm-primary);
}
.buyer-remark {
  margin-top: 10px;
  background: #fafbfc;
  border-radius: 8px;
  padding: 8px 12px;
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.sub-order {
  border: 1px solid var(--mm-border);
  border-radius: 10px;
  overflow: hidden;
}
.sub-order + .sub-order {
  margin-top: 14px;
}
.sub-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 10px 14px;
  background: #fafbfc;
  border-bottom: 1px solid var(--mm-border);
  font-size: 13px;
}
.sub-shop {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.order-item {
  padding: 12px 14px;
}
.order-item + .order-item {
  border-top: 1px dashed var(--mm-border);
}
.item-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.item-img {
  width: 58px;
  height: 58px;
  border-radius: 8px;
  overflow: hidden;
  background: #f5f6f8;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.item-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.item-main {
  flex: 1;
  min-width: 0;
}
.item-name {
  font-size: 14px;
  font-weight: 500;
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.item-name:hover {
  color: var(--mm-primary);
}
.item-spec {
  margin-top: 4px;
  font-size: 12px;
  color: var(--mm-text-secondary);
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.virtual-chip {
  background: #eef6ff;
  color: #3b82f6;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 11px;
}
.item-price {
  width: 80px;
  text-align: right;
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.item-qty {
  width: 44px;
  text-align: center;
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.item-total {
  width: 86px;
  text-align: right;
  font-weight: 600;
  font-size: 14px;
}
.cards-box {
  margin-top: 10px;
  margin-left: 70px;
  background: #f7fbff;
  border: 1px dashed #bfd8ff;
  border-radius: 8px;
  padding: 10px 12px;
}
.cards-label {
  font-size: 12px;
  color: #2563eb;
  font-weight: 600;
  margin-bottom: 6px;
}
.card-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.card-row + .card-row {
  margin-top: 4px;
  border-top: 1px dotted #d7e6ff;
  padding-top: 4px;
}
.card-content {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 13px;
  word-break: break-all;
  color: #1f2937;
}
.sub-foot {
  display: flex;
  justify-content: flex-end;
  gap: 18px;
  padding: 10px 14px;
  background: #fafbfc;
  border-top: 1px solid var(--mm-border);
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.sub-foot b {
  color: var(--mm-text);
}
.timeline {
  padding-left: 4px;
}
.tl-item {
  position: relative;
  padding-left: 22px;
  padding-bottom: 18px;
}
.tl-item::before {
  content: '';
  position: absolute;
  left: 5px;
  top: 12px;
  bottom: 0;
  width: 1px;
  background: #e5e7eb;
}
.tl-item.last::before {
  display: none;
}
.tl-item.last {
  padding-bottom: 0;
}
.tl-dot {
  position: absolute;
  left: 0;
  top: 4px;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #d1d5db;
  border: 2px solid #fff;
  box-shadow: 0 0 0 1px #d1d5db;
}
.tl-item.last .tl-dot {
  background: var(--mm-primary);
  box-shadow: 0 0 0 1px var(--mm-primary);
}
.tl-title {
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
}
.tl-op {
  font-size: 11px;
  font-weight: 400;
  color: var(--mm-text-secondary);
  background: #f3f4f6;
  border-radius: 4px;
  padding: 1px 6px;
}
.tl-desc {
  font-size: 13px;
  color: var(--mm-text-secondary);
  margin-top: 3px;
  line-height: 1.55;
}
.tl-time {
  font-size: 12px;
  color: #9ca3af;
  margin-top: 3px;
}
.amount-line {
  display: flex;
  justify-content: space-between;
  font-size: 14px;
  color: var(--mm-text-secondary);
  padding: 6px 0;
}
.amount-line.total {
  border-top: 1px solid var(--mm-border);
  margin-top: 6px;
  padding-top: 12px;
  color: var(--mm-text);
  font-weight: 600;
}
.amount-line.total .big {
  color: var(--mm-primary);
  font-size: 24px;
  line-height: 1;
}
.amount-line.paid {
  color: #16a34a;
}
.meta-lines {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--mm-border);
  font-size: 12px;
  color: var(--mm-text-secondary);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.meta-lines > div {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}
.payment-item {
  border: 1px solid var(--mm-border);
  border-radius: 10px;
  padding: 12px;
  font-size: 12px;
}
.payment-item + .payment-item {
  margin-top: 10px;
}
.pi-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.pi-method {
  font-weight: 600;
  font-size: 14px;
}
.pi-amount {
  color: var(--mm-primary);
  font-size: 19px;
  font-weight: 700;
  margin: 6px 0;
}
.pi-line {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: var(--mm-text-secondary);
  margin-top: 4px;
}
.pi-line span:last-child {
  word-break: break-all;
  text-align: right;
  color: var(--mm-text);
}
.pi-time {
  margin-top: 6px;
  color: #9ca3af;
}
.offline-amount-box {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: var(--mm-primary-soft);
  border-radius: 10px;
  padding: 12px 16px;
  margin-bottom: 12px;
  font-size: 14px;
}
.offline-amount-box b {
  color: var(--mm-primary);
  font-size: 24px;
}
.offline-account {
  border: 1px solid var(--mm-border);
  border-radius: 10px;
  padding: 12px 14px;
  background: #fafbfc;
  margin-bottom: 14px;
}
.oa-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  padding: 4px 0;
}
.oa-label {
  width: 72px;
  color: var(--mm-text-secondary);
  flex-shrink: 0;
}
.oa-val {
  flex: 1;
  font-weight: 600;
  word-break: break-all;
}
.oa-val.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.oa-tip {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #dfe3e9;
  font-size: 12px;
  color: var(--mm-text-secondary);
  line-height: 1.6;
}
.offline-notice {
  line-height: 1.6;
}
@media (max-width: 900px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
  .detail-side {
    position: static;
  }
  .pay-methods {
    grid-template-columns: 1fr;
  }
  .cards-box {
    margin-left: 0;
  }
}
@media (max-width: 560px) {
  .item-row {
    flex-wrap: wrap;
  }
  .item-price {
    display: none;
  }
  .item-total {
    margin-left: auto;
    width: auto;
  }
  .banner-right {
    width: 100%;
  }
}
</style>