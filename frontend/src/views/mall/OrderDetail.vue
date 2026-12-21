<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, CopyDocument, Clock, Location, Wallet } from '@element-plus/icons-vue'
import { orderApi, paymentApi, walletApi } from '../../api'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const error = ref(false)
const order = ref(null)
const paying = ref(false)
const cancelling = ref(false)
const deadline = ref(0)
const nowTs = ref(Date.now())
let timer = null
let expiredReloaded = false

const offlineDialog = ref(false)
const walletBalance = ref(0)
const walletLoaded = ref(false)
const walletLoading = ref(false)

async function loadWallet () {
  walletLoading.value = true
  try {
    const ov = await walletApi.overview()
    walletBalance.value = Number(ov?.balance || 0)
    walletLoaded.value = true
  } catch (e) {
    walletLoaded.value = false
  } finally {
    walletLoading.value = false
  }
}

function notOpenMethod (name) {
  ElMessage.warning('该支付方式暂未开放，请选择喵币支付')
}

async function payWallet () {
  if (paying.value) return
  if (!walletLoaded.value) await loadWallet()
  const amount = Number(order.value.payableAmount || 0)
  if (walletLoaded.value && walletBalance.value < amount) {
    return guideRechargeWallet()
  }
  try {
    await ElMessageBox.confirm(
      `确认使用喵币支付 ¥${amount.toFixed(2)} 吗？当前余额 ¥${walletBalance.value.toFixed(2)}，支付后余额 ¥${(walletBalance.value - amount).toFixed(2)}。`,
      '喵币支付',
      { type: 'info', confirmButtonText: '确认支付', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  paying.value = true
  try {
    const data = await orderApi.pay(order.value.id, 'WALLET')
    applyOrder(data)
    ElMessage.success('喵币支付成功！')
    loadWallet()
  } catch (e) {
    const msg = e?.message || ''
    if (/余额不足/.test(msg)) {
      await guideRechargeWallet()
    } else if (/已支付|重复/.test(msg)) {
      reload().catch(() => {})
    }
  } finally {
    paying.value = false
  }
}

async function guideRechargeWallet () {
  const amount = Number(order.value.payableAmount || 0)
  const short = Math.max(0, amount - walletBalance.value)
  try {
    await ElMessageBox.confirm(
      `喵币余额不足，还需 ¥${short.toFixed(2)}，是否去充值？充值审核到账后回到本订单继续支付。`,
      '余额不足',
      { type: 'warning', confirmButtonText: '去充值', cancelButtonText: '再想想' }
    )
    router.push({ path: '/wallet/recharge', query: { redirect: `/orders/${order.value.id}` } })
  } catch (e) {}
}
const offlineInfo = ref(null)
const offlineInfoLoading = ref(false)
const offlineSubmitting = ref(false)
const offlineForm = reactive({ payerName: '', transferNo: '', remark: '' })

const statusMeta = {
  PENDING_PAYMENT: { text: '待支付', type: 'warning', icon: '⏳', desc: '请在倒计时结束前完成支付，超时订单将自动取消' },
  PAYMENT_REVIEW: { text: '线下转账审核中', type: 'primary', icon: '🏦', desc: '转账凭证已提交，平台财务核实到账后订单将自动变为已支付' },
  PAID: { text: '已支付 · 待发货', type: 'success', icon: '✅', desc: '支付成功！商家正在备货，发货后可在此查看包裹物流与预计送达进度' },
  SHIPPED: { text: '已发货', type: 'primary', icon: '🚚', desc: '商家已发货，请注意查收包裹；收到货后请及时确认收货，超时将自动确认' },
  COMPLETED: { text: '已完成', type: 'success', icon: '🎉', desc: '订单已完成，感谢您的支持！如有问题可在商品上申请售后' },
  REFUNDED: { text: '已退款', type: 'info', icon: '↩️', desc: '订单已全部退款，款项已模拟原路退回' },
  CANCELLED: { text: '已取消', type: 'info', icon: '🚫', desc: '订单已取消，占用的库存已释放' }
}

const asTypeMeta = {
  REFUND_ONLY: { text: '仅退款', type: 'warning' },
  RETURN_REFUND: { text: '退货退款', type: 'danger' },
  EXCHANGE: { text: '换货', type: 'primary' }
}
const asStatusMeta = {
  PENDING: { text: '待商家处理', type: 'warning' },
  WAIT_RETURN: { text: '待买家退货', type: 'primary' },
  RETURNED: { text: '待商家收货', type: 'primary' },
  REFUNDED: { text: '已退款', type: 'success' },
  EXCHANGED: { text: '换货已寄出', type: 'success' },
  REJECTED: { text: '商家已驳回', type: 'danger' },
  PLATFORM: { text: '平台介入中', type: 'danger' },
  CLOSED: { text: '已关闭', type: 'info' },
  CANCELLED: { text: '买家已撤销', type: 'info' }
}

const asDialog = ref(false)
const asItem = ref(null)
const asSub = ref(null)
const asSubmitting = ref(false)
const asForm = reactive({ type: 'REFUND_ONLY', quantity: 1, reason: '', description: '', evidence: '' })
const asTypeOptions = computed(() => {
  const isVirtual = asItem.value?.productType === 'VIRTUAL'
  return isVirtual
    ? [{ value: 'REFUND_ONLY', label: '仅退款' }]
    : [{ value: 'REFUND_ONLY', label: '仅退款' }, { value: 'RETURN_REFUND', label: '退货退款' }, { value: 'EXCHANGE', label: '换货' }]
})
const asMaxQty = computed(() => {
  const it = asItem.value
  if (!it) return 1
  return Math.max(1, (it.quantity || 1) - (it.refundedQuantity || 0))
})
const asRefundPreview = computed(() => {
  if (!asItem.value) return 0
  if (asForm.type === 'EXCHANGE') return 0
  return Number(asItem.value.unitPrice || 0) * Number(asForm.quantity || 1)
})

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
  error.value = false
  try {
    const data = await orderApi.detail(route.params.id)
    applyOrder(data)
  } catch (e) {
    error.value = true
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

async function confirmReceipt (sub) {
  await ElMessageBox.confirm(
    `确认已收到「${sub.shopName}」的包裹吗？确认后该子订单将完成，无法撤销。`,
    '确认收货',
    { type: 'warning', confirmButtonText: '确认收货', cancelButtonText: '再等等' }
  )
  try {
    await orderApi.confirmReceipt(order.value.id, { subOrderId: sub.id })
    ElMessage.success('已确认收货')
    await reload()
  } catch (e) {}
}

function openAftersale (item, sub) {
  asItem.value = item
  asSub.value = sub
  const maxQty = Math.max(1, (item.quantity || 1) - (item.refundedQuantity || 0))
  asForm.type = 'REFUND_ONLY'
  asForm.quantity = maxQty
  asForm.reason = ''
  asForm.description = ''
  asForm.evidence = ''
  asDialog.value = true
}

async function submitAftersale () {
  if (asForm.reason.trim().length < 2) {
    ElMessage.warning('请填写售后申请原因（至少 2 个字符）')
    return
  }
  if (asForm.quantity < 1 || asForm.quantity > asMaxQty.value) {
    ElMessage.warning(`申请数量需在 1 ~ ${asMaxQty.value} 之间`)
    return
  }
  asSubmitting.value = true
  try {
    await orderApi.applyAftersale(order.value.id, {
      orderItemId: asItem.value.id,
      type: asForm.type,
      quantity: asForm.quantity,
      reason: asForm.reason.trim(),
      description: asForm.description.trim() || undefined,
      evidence: asForm.evidence.trim() || undefined
    })
    asDialog.value = false
    ElMessage.success('售后申请已提交，请等待商家处理')
    await reload()
  } finally {
    asSubmitting.value = false
  }
}

onMounted(() => {
  load()
  loadWallet()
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
      <el-button text type="primary" @click="router.push('/aftersales')">🛡️ 退款/售后记录</el-button>
    </div>

    <div v-if="loading && !order" class="mm-card state-card">
      <MmSkeleton type="detail" />
    </div>

    <div v-else-if="error && !order" class="mm-card state-card">
      <MmError title="订单详情加载失败了" description="别着急，订单还在，点一下重新加载" :loading="loading" @retry="load" />
    </div>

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
          <div class="pay-method wallet" @click="payWallet">
            <div class="pm-icon">🪙</div>
            <div class="pm-info">
              <div class="pm-name">喵币支付 <span class="pm-badge">推荐</span></div>
              <div class="pm-desc">
                1 喵币 = 1 元，直接从账户余额扣款
                <span v-if="walletLoaded"> · 当前余额 <b class="wallet-bal">¥{{ walletBalance.toFixed(2) }}</b></span>
                <span v-else-if="walletLoading"> · 余额加载中...</span>
              </div>
            </div>
            <MmButton type="primary" round :loading="paying" :disabled="paying" @click.stop="payWallet">
              {{ paying ? '支付中...' : '立即支付' }}
            </MmButton>
          </div>
          <div class="pay-method not-open" @click="notOpenMethod('WECHAT')">
            <div class="pm-icon">💚</div>
            <div class="pm-info">
              <div class="pm-name">微信支付 <span class="pm-tag-soon">暂未开放</span></div>
              <div class="pm-desc">第三方支付接口暂未接入，敬请期待</div>
            </div>
            <el-button plain round @click.stop="notOpenMethod('WECHAT')">暂未开放</el-button>
          </div>
          <div class="pay-method not-open" @click="notOpenMethod('ALIPAY')">
            <div class="pm-icon">💙</div>
            <div class="pm-info">
              <div class="pm-name">支付宝支付 <span class="pm-tag-soon">暂未开放</span></div>
              <div class="pm-desc">第三方支付接口暂未接入，敬请期待</div>
            </div>
            <el-button plain round @click.stop="notOpenMethod('ALIPAY')">暂未开放</el-button>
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
                <div class="sub-head-right">
                  <el-tag size="small" effect="plain" round>{{ sub.statusText }}</el-tag>
                  <el-button
                    v-if="sub.canConfirmReceipt"
                    type="primary"
                    size="small"
                    round
                    @click="confirmReceipt(sub)"
                  >确认收货</el-button>
                </div>
              </div>
              <div v-for="item in sub.items" :key="item.id" class="order-item">
                <div class="item-row">
                  <div class="item-img" @click="router.push(`/products/${item.spuId}`)">
                    <img v-if="item.imageUrl" :src="resolveFileUrl(item.imageUrl)" :alt="item.spuName" />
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
                <!-- 虚拟商品交付内容 -->
                <div v-if="item.virtualDelivery" class="virtual-box">
                  <div class="vb-label">⚡ 虚拟商品已交付（{{ item.virtualDelivery.deliveredAt?.replace('T', ' ') }}）</div>
                  <div class="vb-content">{{ item.virtualDelivery.deliveryContent }}</div>
                </div>
                <!-- 商品售后与操作 -->
                <div v-if="(item.aftersales && item.aftersales.length) || item.canApplyAftersale || item.refundedQuantity" class="item-extra">
                  <div class="item-extra-tags">
                    <el-tag v-if="item.refundedQuantity" size="small" type="info" effect="plain">已退款 {{ item.refundedQuantity }} 件 · ¥{{ Number(item.refundedAmount || 0).toFixed(2) }}</el-tag>
                    <el-tag
                      v-for="a in (item.aftersales || [])"
                      :key="a.id"
                      size="small"
                      :type="asStatusMeta[a.status]?.type || 'info'"
                      effect="light"
                    >{{ asTypeMeta[a.type]?.text || a.typeText }} · {{ asStatusMeta[a.status]?.text || a.statusText }}</el-tag>
                  </div>
                  <div class="item-extra-actions">
                    <el-button
                      v-if="item.canApplyAftersale"
                      size="small"
                      round
                      plain
                      type="warning"
                      @click="openAftersale(item, sub)"
                    >申请售后</el-button>
                  </div>
                </div>
              </div>
              <!-- 包裹与物流轨迹 -->
              <div v-if="sub.deliveries && sub.deliveries.length" class="deliveries-box">
                <div class="deliveries-title">🚚 包裹与物流（{{ sub.deliveries.length }} 个包裹）</div>
                <div v-for="d in sub.deliveries" :key="d.id" class="delivery-card">
                  <div class="dv-head">
                    <div class="dv-no">包裹 {{ d.deliveryNo }} · {{ d.carrier }} <b>{{ d.trackingNo }}</b></div>
                    <el-tag size="small" :type="d.status === 'DELIVERED' ? 'success' : 'primary'" effect="plain" round>{{ d.statusText || d.status }}</el-tag>
                  </div>
                  <div class="dv-meta">
                    <span>发货时间：{{ d.shippedAt?.replace('T', ' ') || '-' }}</span>
                    <span v-if="d.deliveredAt">签收时间：{{ d.deliveredAt.replace('T', ' ') }}</span>
                    <span v-if="d.remark">备注：{{ d.remark }}</span>
                  </div>
                  <div class="dv-items">
                    <span v-for="di in (d.items || [])" :key="di.id || di.orderItemId" class="dv-item-chip">
                      {{ di.spuName || '商品' }} × {{ di.quantity }}
                    </span>
                  </div>
                  <div v-if="d.traces && d.traces.length" class="dv-traces">
                    <div v-for="(t, ti) in d.traces" :key="t.id || ti" class="dv-trace">
                      <span class="dv-dot" :class="{ active: ti === 0 }"></span>
                      <span class="dv-trace-text">{{ t.content || t.description || t.remark || t.nodeDesc }}</span>
                      <span class="dv-trace-time">{{ (t.traceTime || t.createdAt || t.occurredAt || '').replace('T', ' ') }}</span>
                    </div>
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
            <div v-if="Number(order.refundedAmount || 0) > 0" class="amount-line refund"><span>已退款金额</span><span>- ¥{{ Number(order.refundedAmount).toFixed(2) }}</span></div>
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

          <div class="mm-card" v-if="order.refunds && order.refunds.length">
            <h2 class="section-title">↩️ 退款记录</h2>
            <div v-for="r in order.refunds" :key="r.id" class="refund-item">
              <div class="rf-top">
                <span class="rf-no">{{ r.refundNo }}</span>
                <span class="rf-amount">¥{{ Number(r.amount).toFixed(2) }}</span>
              </div>
              <div class="rf-line"><span>退款方式</span><span>模拟原路退回 · 即时到账</span></div>
              <div v-if="r.remark" class="rf-line"><span>说明</span><span>{{ r.remark }}</span></div>
              <div class="rf-time">{{ r.createdAt?.replace('T', ' ') }}</div>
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

    <!-- 申请售后弹窗 -->
    <el-dialog v-model="asDialog" title="🛡️ 申请售后" width="520px" append-to-body>
      <div v-if="asItem" class="as-goods-preview">
        <div class="agp-img">
          <img v-if="asItem.imageUrl" :src="resolveFileUrl(asItem.imageUrl)" :alt="asItem.spuName" />
          <span v-else>🐱</span>
        </div>
        <div class="agp-info">
          <div class="agp-name">{{ asItem.spuName }}</div>
          <div class="mm-muted" style="font-size: 12px">{{ specText(asItem.spec) || '默认规格' }} · 单价 ¥{{ Number(asItem.unitPrice).toFixed(2) }} × {{ asItem.quantity }}</div>
          <div v-if="asItem.productType === 'VIRTUAL'" class="agp-virtual">虚拟商品仅支持「仅退款」，卡密类商品不支持售后</div>
        </div>
      </div>
      <el-form label-position="top" style="margin-top: 14px">
        <el-form-item label="售后类型" required>
          <el-radio-group v-model="asForm.type">
            <el-radio-button v-for="opt in asTypeOptions" :key="opt.value" :value="opt.value">{{ opt.label }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="申请数量" required>
          <el-input-number v-model="asForm.quantity" :min="1" :max="asMaxQty" />
          <span class="mm-muted" style="margin-left: 10px; font-size: 12px">最多可申请 {{ asMaxQty }} 件</span>
        </el-form-item>
        <el-form-item label="申请原因" required>
          <el-input v-model="asForm.reason" maxlength="60" show-word-limit placeholder="例如：不想要了 / 商品破损 / 发错货 / 质量问题" />
        </el-form-item>
        <el-form-item label="问题描述（选填）">
          <el-input v-model="asForm.description" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="补充说明问题情况，便于商家核实" />
        </el-form-item>
        <el-form-item label="凭证说明（选填）">
          <el-input v-model="asForm.evidence" maxlength="200" placeholder="可描述照片/聊天记录等凭证情况（演示环境无需上传图片）" />
        </el-form-item>
      </el-form>
      <div class="as-refund-tip">
        <template v-if="asForm.type === 'EXCHANGE'">
          换货：商家同意后买家寄回商品，商家确认收货并重新寄出换货商品，不产生退款。
        </template>
        <template v-else>
          预计退款 <b>¥{{ asRefundPreview.toFixed(2) }}</b>（单价 × 数量）。{{ asForm.type === 'RETURN_REFUND' ? '商家同意后需填写退货物流，商家确认收货后退款。' : '商家同意后立即模拟原路退回。' }}
        </template>
      </div>
      <template #footer>
        <el-button @click="asDialog = false">取消</el-button>
        <el-button type="primary" :loading="asSubmitting" @click="submitAftersale">提交申请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.state-card { min-height: 260px; }
.detail-top {
  margin-bottom: 8px;
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.status-banner.st-shipped {
  background: linear-gradient(120deg, var(--mm-color-info-soft) 0%, var(--mm-bg-card) 100%);
  border-color: var(--mm-color-info-soft);
}
.status-banner.st-completed {
  background: linear-gradient(120deg, var(--mm-color-success-soft) 0%, var(--mm-bg-card) 100%);
  border-color: var(--mm-color-success-soft);
}
.status-banner.st-refunded {
  background: linear-gradient(120deg, var(--mm-bg-page) 0%, var(--mm-bg-card) 100%);
  border-color: var(--mm-border);
}
.sub-head-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.virtual-box {
  margin-top: 10px;
  margin-left: 70px;
  background: var(--mm-color-purple-soft);
  border: 1px dashed var(--mm-color-purple-soft);
  border-radius: 8px;
  padding: 10px 12px;
}
.vb-label {
  font-size: 12px;
  color: var(--mm-color-purple);
  font-weight: 600;
  margin-bottom: 4px;
}
.vb-content {
  font-size: 13px;
  color: var(--mm-text-1);
  word-break: break-all;
  line-height: 1.6;
}
.item-extra {
  margin-top: 8px;
  margin-left: 70px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.item-extra-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.deliveries-box {
  margin: 0 14px 12px;
  border: 1px dashed var(--mm-border-strong);
  border-radius: 10px;
  padding: 10px 12px;
  background: var(--mm-bg-page);
}
.deliveries-title {
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 8px;
}
.delivery-card {
  border: 1px solid var(--mm-border);
  border-radius: 8px;
  padding: 10px 12px;
  background: var(--mm-bg-card);
}
.delivery-card + .delivery-card {
  margin-top: 8px;
}
.dv-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13px;
}
.dv-no b {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.dv-meta {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--mm-text-secondary);
  margin-top: 4px;
}
.dv-items {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 6px;
}
.dv-item-chip {
  font-size: 12px;
  background: var(--mm-bg-page);
  border-radius: 4px;
  padding: 2px 8px;
}
.dv-traces {
  margin-top: 8px;
  border-top: 1px dashed var(--mm-border);
  padding-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.dv-trace {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
}
.dv-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--mm-border-strong);
  flex-shrink: 0;
}
.dv-dot.active {
  background: var(--mm-primary);
}
.dv-trace-text {
  flex: 1;
  color: var(--mm-text);
}
.dv-trace-time {
  color: var(--mm-text-3);
  white-space: nowrap;
}
.amount-line.refund {
  color: var(--mm-color-error);
}
.refund-item {
  border: 1px solid var(--mm-primary-8);
  background: var(--mm-color-primary-softer);
  border-radius: 10px;
  padding: 10px 12px;
  font-size: 12px;
}
.refund-item + .refund-item {
  margin-top: 8px;
}
.rf-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.rf-no {
  font-weight: 600;
  word-break: break-all;
}
.rf-amount {
  color: var(--mm-color-error);
  font-size: 15px;
  font-weight: 700;
}
.rf-line {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: var(--mm-text-secondary);
  margin-top: 4px;
}
.rf-time {
  margin-top: 4px;
  color: var(--mm-text-3);
}
.as-goods-preview {
  display: flex;
  gap: 12px;
  align-items: center;
  background: var(--mm-bg-page);
  border-radius: 10px;
  padding: 12px;
}
.agp-img {
  width: 56px;
  height: 56px;
  border-radius: 8px;
  background: var(--mm-bg-page);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  font-size: 22px;
}
.agp-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.agp-name {
  font-weight: 600;
  font-size: 14px;
}
.agp-virtual {
  margin-top: 4px;
  font-size: 12px;
  color: var(--mm-color-purple);
}
.as-refund-tip {
  background: var(--mm-color-primary-softer);
  border: 1px solid var(--mm-primary-8);
  border-radius: 10px;
  padding: 10px 12px;
  font-size: 13px;
  line-height: 1.6;
}
.as-refund-tip b {
  color: var(--mm-color-error);
  font-size: 16px;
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
  .cards-box,
  .virtual-box,
  .item-extra {
    margin-left: 0;
  }
}
.status-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  border-radius: 14px;
  padding: 22px 24px;
  background: linear-gradient(120deg, var(--mm-color-primary-softer) 0%, var(--mm-bg-card) 100%);
  border: 1px solid var(--mm-primary-8);
  margin-bottom: 16px;
}
.status-banner.st-payment_review {
  background: linear-gradient(120deg, var(--mm-color-info-soft) 0%, var(--mm-bg-card) 100%);
  border-color: var(--mm-color-info-soft);
}
.status-banner.st-paid {
  background: linear-gradient(120deg, var(--mm-color-success-soft) 0%, var(--mm-bg-card) 100%);
  border-color: var(--mm-color-success-soft);
}
.status-banner.st-cancelled {
  background: linear-gradient(120deg, var(--mm-bg-page) 0%, var(--mm-bg-card) 100%);
  border-color: var(--mm-border);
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
  border: 1.5px solid var(--mm-primary-8);
  background: var(--mm-color-primary-softer);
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
  background: var(--mm-bg-card);
  cursor: pointer;
  transition: all 0.2s;
}
.pay-method:hover {
  border-color: var(--mm-primary);
  box-shadow: 0 6px 18px var(--mm-primary-glow);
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
  background: var(--mm-color-warning-soft);
}
.pay-method.wallet {
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-softer);
}
.pay-method.not-open {
  background: var(--mm-bg-subtle);
  cursor: not-allowed;
}
.pay-method.not-open:hover {
  border-color: var(--mm-border);
  box-shadow: none;
}
.pay-method.not-open .pm-icon {
  background: var(--mm-bg-card);
}
.pay-method.not-open .pm-name,
.pay-method.not-open .pm-desc {
  color: var(--mm-text-3);
}
.pm-badge {
  display: inline-block;
  font-size: var(--mm-font-xs);
  font-weight: 600;
  color: var(--mm-text-inverse);
  background: var(--mm-color-primary);
  border-radius: var(--mm-radius-sm);
  padding: 0 var(--mm-space-2);
  vertical-align: middle;
}
.pm-tag-soon {
  display: inline-block;
  font-size: var(--mm-font-xs);
  font-weight: 500;
  color: var(--mm-text-3);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-sm);
  padding: 0 var(--mm-space-2);
  vertical-align: middle;
}
.wallet-bal {
  color: var(--mm-color-price);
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
  border: 1.5px solid var(--mm-color-info-soft);
  background: var(--mm-bg-page);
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
  background: var(--mm-bg-page);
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
  background: var(--mm-bg-page);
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
  background: var(--mm-bg-page);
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
  background: var(--mm-color-info-soft);
  color: var(--mm-color-info);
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
  background: var(--mm-bg-page);
  border: 1px dashed var(--mm-color-info-soft);
  border-radius: 8px;
  padding: 10px 12px;
}
.cards-label {
  font-size: 12px;
  color: var(--mm-color-info);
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
  border-top: 1px dotted var(--mm-color-info-soft);
  padding-top: 4px;
}
.card-content {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 13px;
  word-break: break-all;
  color: var(--mm-text-1);
}
.sub-foot {
  display: flex;
  justify-content: flex-end;
  gap: 18px;
  padding: 10px 14px;
  background: var(--mm-bg-page);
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
  background: var(--mm-border);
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
  background: var(--mm-border-strong);
  border: 2px solid var(--mm-bg-card);
  box-shadow: 0 0 0 1px var(--mm-border-strong);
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
  background: var(--mm-bg-page);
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
  color: var(--mm-text-3);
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
  color: var(--mm-color-success);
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
  color: var(--mm-text-3);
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
  background: var(--mm-bg-page);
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
  border-top: 1px dashed var(--mm-border);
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