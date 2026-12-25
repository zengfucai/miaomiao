<script setup>
import { resolveFileUrl } from '../../config'
import { uploadImageFile } from '../../utils/upload'
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { ArrowLeft, CopyDocument, Clock, Location, Wallet } from '@element-plus/icons-vue'
import { chatApi, mallApi, operationApi, orderApi, walletApi } from '../../api'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'
import { useUserStore } from '../../stores/user'
import { formatTime } from '../../utils/format'

const route = useRoute()
const store = useUserStore()
const router = useRouter()

async function contactService () {
  const sub = order.value?.subOrders?.[0]
  if (!sub?.shopId) {
    ElMessage.warning('该订单暂无可咨询的店铺客服')
    return
  }
  try {
    const c = await chatApi.shopContact(sub.shopId)
    const q = new URLSearchParams({
      shopId: String(sub.shopId),
      peerId: String(c.userId),
      name: String(c.nickname || ''),
      orderId: String(order.value.id),
      subOrderId: String(sub.id)
    })
    router.replace(`/chat?${q.toString()}`)
  } catch (e) {
    ElMessage.error(e.message || '暂时无法联系客服')
  }
}

const loading = ref(true)
const error = ref(false)
const order = ref(null)
const paying = ref(false)
const cancelling = ref(false)
const urgingSubId = ref(null)
const urgedSubIds = ref(new Set())
const deadline = ref(0)
const nowTs = ref(Date.now())
let timer = null
let expiredReloaded = false

const walletBalance = ref(0)
const walletLoaded = ref(false)
const walletLoading = ref(false)
const platformConfig = ref({ aftersale: { returnTimeoutHours: 48 } })
const returnTimeoutHours = () => Number(platformConfig.value.aftersale?.returnTimeoutHours ?? 48)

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
const invoiceVisible = ref(false)
const invoiceSubmitting = ref(false)
const invoiceForm = reactive({ title: '', taxNo: '', email: '' })
const invoiceFileLoading = ref(null)
async function openInvoiceFile (row, download = 0) {
  if (invoiceFileLoading.value) return
  invoiceFileLoading.value = row.id
  try {
    const blob = await orderApi.invoiceFile(order.value.id, row.id, download)
    const url = URL.createObjectURL(new Blob([blob], { type: 'text/html;charset=utf-8' }))
    if (download) {
      const a = document.createElement('a')
      a.href = url
      a.download = `发票-${row.invoiceNo || row.id}.html`
      document.body.appendChild(a)
      a.click()
      document.body.removeChild(a)
      ElMessage.success('发票文件已下载，可用浏览器打开后另存为 PDF')
    } else {
      window.open(url, '_blank')
    }
    setTimeout(() => URL.revokeObjectURL(url), 30000)
  } catch (e) {
    ElMessage.error(e?.message || '发票文件获取失败')
  } finally {
    invoiceFileLoading.value = null
  }
}
function openInvoice () {
  invoiceForm.title = store.user?.nickname || store.user?.username || ''
  invoiceForm.taxNo = ''
  invoiceForm.email = store.user?.email || ''
  invoiceVisible.value = true
}
async function submitInvoice () {
  if (!invoiceForm.title.trim()) { ElMessage.warning('请填写发票抬头'); return }
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(invoiceForm.email.trim())) { ElMessage.warning('请填写正确的接收邮箱'); return }
  invoiceSubmitting.value = true
  try {
    await orderApi.applyInvoice(order.value.id, { ...invoiceForm })
    ElMessage.success('发票申请已提交')
    invoiceVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '申请失败')
  } finally {
    invoiceSubmitting.value = false
  }
}
const statusMeta = {
  PENDING_PAYMENT: { text: '待支付', type: 'warning', icon: '待', desc: '请在倒计时结束前完成支付，超时订单将自动取消' },
  PAID: { text: '已支付 · 待发货', type: 'success', icon: '付', desc: '支付成功！商家正在备货，发货后可在此查看包裹物流与预计送达进度' },
  SHIPPED: { text: '已发货', type: 'primary', icon: '运', desc: '商家已发货，请注意查收包裹；收到货后请及时确认收货，超时将自动确认' },
  COMPLETED: { text: '已完成', type: 'success', icon: '成', desc: '订单已完成，感谢您的支持！如有问题可在商品上申请售后' },
  REFUNDED: { text: '已退款', type: 'info', icon: '退', desc: '订单已全部退款，款项已退回喵币钱包' },
  CANCELLED: { text: '已取消', type: 'info', icon: '消', desc: '订单已取消，占用的库存已释放' }
}

const orderProgress = computed(() => {
  const st = order.value?.status
  if (st === 'PENDING_PAYMENT') return 0
  if (st === 'PAID' || st === 'SHIPPED') return 1
  if (st === 'COMPLETED') return 2
  return -1
})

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
const asForm = reactive({ type: 'REFUND_ONLY', quantity: 1, reason: '', description: '', evidenceUrls: [] })
const asEvidenceUploading = ref(false)
async function uploadEvidence(options) {
  asEvidenceUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    asForm.evidenceUrls.push(url)
    ElMessage.success('凭证图片上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || '凭证上传失败')
    options.onError?.(e)
  } finally {
    asEvidenceUploading.value = false
  }
}
function removeEvidence (idx) {
  asForm.evidenceUrls.splice(idx, 1)
}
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
  const it = asItem.value
  if (!it || asForm.type === 'EXCHANGE') return 0
  const totalQty = Math.max(1, Number(it.quantity || 1))
  const refundedQty = Math.min(totalQty, Number(it.refundedQuantity || 0))
  const remainingQty = Math.max(1, totalQty - refundedQty)
  const qty = Math.min(Number(asForm.quantity || 1), remainingQty)
  // 按实付分摊：商品行金额扣除该行优惠券后得到实付，再按「剩余数量」比例分摊，
  // 最后一件自动结清剩余实付，避免第二次退款因仍除以原始数量而少退。
  let itemCoupon = Number(it.couponAmount || 0)
  if (!itemCoupon && asSub.value?.couponAmount && Number(asSub.value.goodsAmount || 0) > 0) {
    itemCoupon = Number(asSub.value.couponAmount) * (Number(it.totalAmount || 0) / Number(asSub.value.goodsAmount))
  }
  const paid = Math.max(0, Number(it.totalAmount || 0) - itemCoupon)
  const remainingPaid = Math.max(0, paid - Number(it.refundedAmount || 0))
  let refundable = qty >= remainingQty ? remainingPaid : remainingPaid * (qty / remainingQty)
  // 未发货整单退款：商品实付 + 实付运费，与后端和三端展示保持一致
  if (asIncludesFreight.value) {
    refundable += Math.max(0, Number(asSub.value?.freightAmount || 0))
  }
  return Math.round(refundable * 100) / 100
})

const asPreview = ref(null)
const asPreviewError = ref('')
let asPreviewSeq = 0
const asPreviewAmount = computed(() => Number(asPreview.value?.refundAmount ?? asRefundPreview.value))
const asPreviewFreight = computed(() => Number(asPreview.value?.freightRefund ?? 0))
async function refreshRefundPreview () {
  if (!asItem.value || !order.value || asForm.type === 'EXCHANGE') {
    asPreview.value = null
    asPreviewError.value = ''
    return
  }
  const seq = ++asPreviewSeq
  try {
    const res = await orderApi.previewAftersale({
      orderId: order.value.id,
      orderItemId: asItem.value.id,
      type: asForm.type,
      quantity: asForm.quantity
    })
    if (seq === asPreviewSeq) {
      asPreview.value = res
      asPreviewError.value = ''
    }
  } catch (e) {
    if (seq === asPreviewSeq) {
      asPreview.value = null
      asPreviewError.value = e?.message || '退款金额试算失败，请刷新后重试'
    }
  }
}
watch(() => [asForm.type, asForm.quantity, asItem.value?.id], refreshRefundPreview)

const asIncludesFreight = computed(() => {
  if (asForm.type !== 'REFUND_ONLY' || !asSub.value || !asItem.value) return false
  const sub = asSub.value
  if (String(sub.status || '') !== 'PAID') return false
  const qty = Number(asForm.quantity || 1)
  const remainingQty = Math.max(1, Number(asItem.value.quantity || 1) - Number(asItem.value.refundedQuantity || 0))
  if (qty < remainingQty) return false
  if (Number(asItem.value.shippedQuantity || 0) > 0) return false
  const items = sub.items || []
  return items.every((row) => Number(row.id) === Number(asItem.value.id)
    || Number(row.refundedQuantity || 0) >= Number(row.quantity || 1))
})

const reviewDialog = ref(false)
const reviewItem = ref(null)
const reviewSub = ref(null)
const reviewSubmitting = ref(false)
const reviewForm = reactive({ rating: 5, content: '', anonymous: false, images: [] })
const reviewImageUploading = ref(false)
async function uploadReviewImage (options) {
  if (reviewForm.images.length >= 6) { ElMessage.warning('最多上传 6 张图片'); return }
  reviewImageUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    reviewForm.images.push(url)
    ElMessage.success('评价图片上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || '图片上传失败')
    options.onError?.(e)
  } finally {
    reviewImageUploading.value = false
  }
}
function removeReviewImage (idx) { reviewForm.images.splice(idx, 1) }
const reviewedItemIds = ref(new Set())
const reviewLoaded = ref(false)
const reviewRateTexts = ['非常差', '较差', '一般', '满意', '非常满意']

function openReview (item, sub) {
  if (reviewedItemIds.value.has(Number(item.id))) return
  reviewItem.value = item
  reviewSub.value = sub
  reviewForm.rating = 5
  reviewForm.content = ''
  reviewForm.anonymous = false
  reviewForm.images = []
  reviewDialog.value = true
}

async function loadReviewedItems (orderId) {
  reviewLoaded.value = false
  try {
    const res = await operationApi.myReviews({ page: 1, size: 50 })
    const list = res?.list || []
    reviewedItemIds.value = new Set(
      list
        .filter(r => Number(r.orderId) === Number(orderId) && r.orderItemId != null)
        .map(r => Number(r.orderItemId))
    )
  } catch (e) {
    reviewedItemIds.value = new Set()
  } finally {
    reviewLoaded.value = true
  }
}

async function submitReview () {
  if (!order.value || !reviewItem.value || reviewSubmitting.value) return
  if (!reviewForm.rating) {
    ElMessage.warning('请选择商品评分')
    return
  }
  reviewSubmitting.value = true
  try {
    await operationApi.createReviews(order.value.id, [{
      orderItemId: reviewItem.value.id,
      rating: reviewForm.rating,
      content: reviewForm.content.trim(),
      anonymous: reviewForm.anonymous,
      images: [...reviewForm.images]
    }])
    ElMessage.success('评价提交成功')
    const next = new Set(reviewedItemIds.value)
    next.add(Number(reviewItem.value.id))
    reviewedItemIds.value = next
    reviewDialog.value = false
  } catch (e) {
    ElMessage.error(e?.message || '评价提交失败')
  } finally {
    reviewSubmitting.value = false
  }
}

const hasShippedPhysical = computed(() => {
  const subs = order.value?.subOrders || []
  return subs.some((s) => {
    if (subIsVirtual(s)) return false
    if (['SHIPPED', 'COMPLETED'].includes(String(s.status || ''))) return true
    if (s.shippedAt) return true
    return (s.items || []).some((it) => Number(it.shippedQuantity || 0) > 0)
  })
})
const canChangeBeforeShip = computed(() => {
  if (order.value?.status !== 'PAID') return false
  const subs = order.value?.subOrders || []
  if (!subs.length) return true
  return !subs.some((s) => {
    if (['SHIPPED', 'COMPLETED', 'CANCELLED', 'REFUNDED'].includes(String(s.status || ''))) return true
    if (s.shippedAt) return true
    return (s.items || []).some((it) => Number(it.shippedQuantity || 0) > 0)
  })
})
const canApplyInvoice = computed(() => {
  if (!order.value) return false
  if (['SHIPPED', 'COMPLETED'].includes(String(order.value.status || ''))) return true
  return hasShippedPhysical.value
})

const virtualOnly = computed(() => {
  const subs = order.value?.subOrders || []
  const items = subs.flatMap((s) => s.items || [])
  return items.length > 0 && items.every((it) => it.productType === 'VIRTUAL')
})
function subIsVirtual (sub) {
  return (sub.items || []).length > 0 && (sub.items || []).every((it) => it.productType === 'VIRTUAL')
}
const virtualDeliveryTypes = computed(() => {
  const subs = order.value?.subOrders || []
  const items = subs.flatMap((s) => s.items || [])
  return [...new Set(items.filter((it) => it.productType === 'VIRTUAL').map((it) => it.virtualDeliveryType).filter(Boolean))]
})
const virtualDeliveredTitle = computed(() => {
  const types = virtualDeliveryTypes.value
  if (types.length !== 1) return '虚拟商品已发放'
  const type = types[0]
  if (type === 'CARD_KEY') return '卡密已发放'
  if (type === 'REDEEM_CODE') return '兑换码已发放'
  if (type === 'MEMBERSHIP') return '会员权益已开通'
  if (type === 'DIGITAL_FILE') return '数字文件已发放'
  return '虚拟内容已发放'
})
const virtualDeliveredDesc = computed(() => {
  const types = virtualDeliveryTypes.value
  if (types.length === 1 && types[0] === 'MEMBERSHIP') {
    return '会员权益已开通，可在账户中查看；如有问题可联系店铺客服。'
  }
  if (types.length === 1 && types[0] === 'DIGITAL_FILE') {
    return '数字文件已发放，请在本页查看或下载；如有问题可联系店铺客服。'
  }
  return `${virtualDeliveredTitle.value}，请在本页复制使用；如有问题可联系店铺客服。`
})
const meta = computed(() => {
  if (order.value?.status === 'COMPLETED' && virtualOnly.value) {
    return { text: '已完成', type: 'success', icon: '成', desc: virtualDeliveredDesc.value }
  }
  return statusMeta[order.value?.status] || { text: order.value?.statusText || '', type: 'info', icon: '单', desc: '' }
})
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


function virtualTypeLabel (type) {
  if (type === 'CARD_KEY') return '卡密'
  if (type === 'REDEEM_CODE') return '兑换码'
  if (type === 'MEMBERSHIP') return '会员权益'
  if (type === 'DIGITAL_FILE') return '数字文件'
  return '虚拟内容'
}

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
    loadReviewedItems(data.id)
    syncLogistics(data)
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

async function syncLogistics (data) {
  const deliveries = []
  for (const sub of (data.subs || [])) {
    for (const d of (sub.deliveries || [])) deliveries.push(d)
  }
  await Promise.all(deliveries.map(async (d) => {
    try {
      const res = await orderApi.logisticsTrack(route.params.id, d.id)
      const tracks = (res?.tracks || []).slice().sort((a, b) => String(b.traceTime || '').localeCompare(String(a.traceTime || '')))
      if (tracks.length) d.traces = tracks
    } catch (e) { /* 物流接口不可用时保留本地轨迹 */ }
  }))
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

async function downloadDigitalFile (item) {
  try {
    const res = await orderApi.digitalFile(order.value.id, item.id)
    const url = res?.downloadUrl
    if (!url) throw new Error('未获取到下载地址')
    window.open(url, '_blank')
    ElMessage.success('下载链接已生成，5 分钟内有效且仅可使用一次')
  } catch (e) {
    ElMessage.error(e?.message || '下载链接生成失败，请稍后重试')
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





const addressVisible = ref(false)
const addressSaving = ref(false)
const addressForm = reactive({ receiverName: '', receiverPhone: '', provinceCode: '', region: '', address: '' })

function openAddressDialog () {
  const r = order.value?.receiver || {}
  addressForm.receiverName = r.name || ''
  addressForm.receiverPhone = r.phone || ''
  addressForm.provinceCode = r.provinceCode || ''
  addressForm.region = r.region || ''
  addressForm.address = r.address || ''
  addressVisible.value = true
}

async function saveAddress () {
  if (addressSaving.value) return
  if (!addressForm.receiverName.trim() || !/^1[3-9]\d{9}$/.test(addressForm.receiverPhone.trim())
    || !addressForm.region.trim() || addressForm.address.trim().length < 5) {
    ElMessage.warning('请填写收货人、11 位手机号、地区和详细地址')
    return
  }
  addressSaving.value = true
  try {
    const data = await orderApi.updateAddress(order.value.id, { ...addressForm })
    applyOrder(data)
    addressVisible.value = false
    ElMessage.success('收货地址已更新，商家将按新地址发货')
  } catch (e) {
    ElMessage.error(e.message || '修改地址失败')
  } finally {
    addressSaving.value = false
  }
}

async function cancelOrder () {
  await ElMessageBox.confirm('确定取消该订单吗？取消后占用的库存会立即释放，已支付的喵币原路退回。', '取消订单', {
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
    const detail = await orderApi.confirmReceipt(order.value.id, { subOrderId: sub.id })
    if (detail) applyOrder(detail)
    else await reload()
    ElMessage.success('已确认收货')
  } catch (e) {}
}

async function urgeShipment (sub) {
  if (urgingSubId.value) return
  urgingSubId.value = sub.id
  try {
    await orderApi.urgeShipment(order.value.id, sub.id)
    const next = new Set(urgedSubIds.value)
    next.add(Number(sub.id))
    urgedSubIds.value = next
    ElMessage.success('已提醒商家尽快发货，商家会在消息中心收到通知')
  } catch (e) {
    ElMessage.error(e?.message || '催发货失败，请稍后再试')
  } finally {
    urgingSubId.value = null
  }
}

function openAftersale (item, sub) {
  asItem.value = item
  asSub.value = sub
  const maxQty = Math.max(1, (item.quantity || 1) - (item.refundedQuantity || 0))
  asForm.type = 'REFUND_ONLY'
  asForm.quantity = maxQty
  asForm.reason = ''
  asForm.description = ''
  asForm.evidenceUrls = []
  asPreview.value = null
  asPreviewError.value = ''
  asDialog.value = true
  refreshRefundPreview()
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
  if (asForm.type !== 'EXCHANGE' && !asPreview.value) {
    ElMessage.warning(asPreviewError.value || '退款金额尚未试算完成，请稍后重试')
    return
  }
  asSubmitting.value = true
  try {
    const result = await orderApi.applyAftersale(order.value.id, {
      orderItemId: asItem.value.id,
      type: asForm.type,
      quantity: asForm.quantity,
      reason: asForm.reason.trim(),
      description: asForm.description.trim() || undefined,
      evidence: asForm.evidenceUrls.length ? asForm.evidenceUrls.join(' ') : undefined
    })
    asDialog.value = false
    if (result?.status === 'REFUNDED') {
      ElMessage.success('退款已自动退回喵币余额')
    } else if (asForm.type === 'REFUND_ONLY') {
      ElMessage.success('售后已提交，系统将在规则时限内自动处理；商家拒绝或超时会转平台')
    } else {
      ElMessage.success('售后申请已提交，请等待商家处理')
    }
    await reload()
  } finally {
    asSubmitting.value = false
  }
}

onMounted(() => {
  mallApi.platformConfig().then((cfg) => { platformConfig.value = cfg }).catch(() => {})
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
      <el-button text type="primary" @click="router.push('/aftersales')"> 退款/售后记录</el-button>
      <el-button text type="primary" @click="contactService">联系客服</el-button>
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

      <!-- 订单步骤条：下单 → 支付 → 完成 -->
      <div v-if="orderProgress >= 0" class="order-steps mm-card">
        <div class="os-step" :class="{ active: orderProgress >= 0, done: orderProgress > 0 }"><b>1</b><span>提交订单</span></div>
        <div class="os-line" :class="{ done: orderProgress > 0 }" />
        <div class="os-step" :class="{ active: orderProgress >= 1, done: orderProgress > 1 }"><b>2</b><span>支付</span></div>
        <div class="os-line" :class="{ done: orderProgress > 1 }" />
        <div class="os-step" :class="{ active: orderProgress >= 2 }"><b>3</b><span>完成</span></div>
      </div>

      <!-- 待支付：支付操作面板 -->
      <div v-if="order.status === 'PENDING_PAYMENT'" class="mm-card pay-panel">
        <div class="pay-head">
          <div>
            <div class="pay-title"> 选择支付方式</div>
            <div class="mm-muted">应付金额 <b class="pay-amount">¥{{ Number(order.payableAmount).toFixed(2) }}</b>，请在 {{ countdownText }} 内完成支付</div>
          </div>
        </div>
        <div class="pay-methods">
          <div class="pay-method wallet" @click="payWallet">
            <div class="pm-icon"></div>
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
          <div class="pay-method disabled" aria-disabled="true">
            <div class="pm-icon wx">微</div>
            <div class="pm-info">
              <div class="pm-name">微信支付 <span class="pm-badge muted-badge">暂未开放</span></div>
              <div class="pm-desc">预留入口，接入后可直接跳转微信支付</div>
            </div>
            <MmButton round disabled>暂不可用</MmButton>
          </div>
          <div class="pay-method disabled" aria-disabled="true">
            <div class="pm-icon ali">支</div>
            <div class="pm-info">
              <div class="pm-name">支付宝 <span class="pm-badge muted-badge">暂未开放</span></div>
              <div class="pm-desc">预留入口，接入后可直接跳转支付宝</div>
            </div>
            <MmButton round disabled>暂不可用</MmButton>
          </div>
        </div>
        <div class="pay-footer">
          <el-button text type="danger" :loading="cancelling" @click="cancelOrder">取消订单</el-button>
          <span class="mm-muted">取消后库存立即释放，购物车需重新加购</span>
        </div>
      </div>

      

      <div class="detail-grid">
        <div class="detail-main">
          <!-- 收货信息（纯虚拟商品无需收货地址） -->
          <div v-if="!virtualOnly" class="mm-card">
            <h2 class="section-title"> 收货信息</h2>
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
              <div v-if="canChangeBeforeShip" class="receiver-actions">
                <el-button text type="primary" @click="openAddressDialog">修改地址</el-button>
                <el-button text type="danger" :loading="cancelling" @click="cancelOrder">取消订单（未发货）</el-button>
              </div>
              <div v-else-if="order.status === 'PAID'" class="mm-muted" style="font-size:12px;margin-top:6px">已有商品发货，不能再修改地址或取消订单；剩余商品问题请联系店铺客服。</div>
            </div>
          </div>

          <!-- 商品与子订单 -->
          <div class="mm-card">
            <h2 class="section-title"> 商品清单（{{ order.subOrders?.length || 0 }} 个店铺子订单）</h2>
            <div v-for="sub in order.subOrders" :key="sub.id" class="sub-order">
              <div class="sub-head">
                <div class="sub-shop">
                   <b>{{ sub.shopName }}</b>
                  <span class="mm-muted">子订单号：{{ sub.subOrderNo }}</span>
                </div>
                <div class="sub-head-right">
                  <el-tag size="small" effect="plain" round>{{ sub.statusText }}</el-tag>
                  <el-button
                    v-if="sub.status === 'PAID' && !subIsVirtual(sub)"
                    size="small"
                    round
                    plain
                    type="warning"
                    :loading="urgingSubId === sub.id"
                    :disabled="urgedSubIds.has(Number(sub.id))"
                    @click="urgeShipment(sub)"
                  >{{ urgedSubIds.has(Number(sub.id)) ? '已催发货' : '催发货' }}</el-button>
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
                        虚拟 · {{ virtualTypeLabel(item.virtualDeliveryType) }}
                      </span>
                    </div>
                  </div>
                  <div class="item-price">¥{{ Number(item.unitPrice).toFixed(2) }}</div>
                  <div class="item-qty">× {{ item.quantity }}</div>
                  <div class="item-total">¥{{ Number(item.totalAmount).toFixed(2) }}</div>
                </div>
                <!-- 已发放卡密 -->
                <div v-if="item.cards && item.cards.length" class="cards-box">
                  <div class="cards-label">已发放{{ virtualTypeLabel(item.virtualDeliveryType) }}（{{ item.cards.length }} 张）</div>
                  <div v-for="c in item.cards" :key="c.id" class="card-row">
                    <code class="card-content">{{ c.cardContent }}</code>
                    <el-button text size="small" :icon="CopyDocument" @click="copy(c.cardContent, virtualTypeLabel(item.virtualDeliveryType))">复制</el-button>
                  </div>
                </div>
                <!-- 虚拟商品交付内容（卡密/兑换码已在上方逐条展示） -->
                <div v-if="item.virtualDelivery && !(item.cards && item.cards.length)" class="virtual-box">
                  <div class="vb-label"> 虚拟商品已交付（{{ item.virtualDelivery.deliveredAt?.replace('T', ' ') }}）</div>
                  <div class="vb-content">{{ item.virtualDelivery.deliveryContent }}</div>
                  <el-button v-if="item.virtualDeliveryType === 'DIGITAL_FILE'"
                             type="primary" plain size="small" style="margin-top: 8px"
                             @click="downloadDigitalFile(item)">下载数字文件</el-button>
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
                    <el-button
                      v-if="reviewLoaded && sub.status === 'COMPLETED' && !reviewedItemIds.has(Number(item.id))"
                      size="small"
                      round
                      plain
                      type="primary"
                      @click="openReview(item, sub)"
                    >评价商品</el-button>
                    <el-tag v-else-if="reviewLoaded && sub.status === 'COMPLETED' && reviewedItemIds.has(Number(item.id))" size="small" type="success" effect="plain">已评价</el-tag>
                  </div>
                </div>
              </div>
              <!-- 包裹与物流轨迹 -->
              <div v-if="sub.deliveries && sub.deliveries.length" class="deliveries-box">
                <div class="deliveries-title"> 包裹与物流（{{ sub.deliveries.length }} 个包裹）</div>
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
                <span v-if="Number(sub.couponAmount) > 0" class="sub-discount">优惠券 ¥{{ Number(sub.couponAmount).toFixed(2) }}</span>
                <span v-if="!subIsVirtual(sub)">运费 {{ Number(sub.freightAmount) === 0 ? '¥0.00（包邮）' : '¥' + Number(sub.freightAmount).toFixed(2) }}</span>
                <span v-else class="mm-muted">虚拟商品 · 无需运费</span>
                <span>小计 <b>¥{{ Number(sub.payableAmount).toFixed(2) }}</b></span>
              </div>
            </div>
          </div>

          <!-- 状态时间线 -->
          <div class="mm-card">
            <h2 class="section-title"> 订单动态</h2>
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
            <h2 class="section-title"> 金额明细</h2>
            <div class="amount-line"><span>商品总额</span><span>¥{{ Number(order.goodsAmount).toFixed(2) }}</span></div>
            <div class="amount-line" v-if="!virtualOnly"><span>运费总额</span><span>{{ Number(order.freightAmount) === 0 ? '¥0.00（包邮）' : '¥' + Number(order.freightAmount).toFixed(2) }}</span></div>
            <div v-if="Number(order.coupon?.discountAmount ?? order.couponAmount ?? 0) > 0" class="amount-line discount">
              <span>优惠券{{ order.coupon?.couponName ? '·' + order.coupon.couponName : '' }}</span>
              <span>- ¥{{ Number(order.coupon?.discountAmount ?? order.couponAmount ?? 0).toFixed(2) }}</span>
            </div>
            <div class="amount-line total"><span>应付总额</span><span class="big">¥{{ Number(order.payableAmount).toFixed(2) }}</span></div>
            <div v-if="order.paidAt" class="amount-line paid"><span>实付金额</span><span>¥{{ Number(order.paidAmount).toFixed(2) }}</span></div>
            <div v-if="Number(order.refundedAmount || 0) > 0" class="amount-line refund"><span>已退款金额</span><span>- ¥{{ Number(order.refundedAmount).toFixed(2) }}</span></div>
            <div class="meta-lines">
              <div><span>下单时间</span><span>{{ order.createdAt?.replace('T', ' ') }}</span></div>
              <div v-if="order.paidAt"><span>支付时间</span><span>{{ order.paidAt.replace('T', ' ') }}</span></div>
              <div v-if="order.paymentMethod"><span>支付方式</span><span>{{ order.paymentMethodText }}</span></div>
            </div>
            <div v-if="order.invoiceList && order.invoiceList.length" class="invoice-box">
              <div class="inv-title">电子发票 · {{ order.invoiceStatus === 'ISSUED' ? '已开具' : '自动开票处理中' }}</div>
              <div v-for="inv in order.invoiceList" :key="inv.id" class="invoice-record">
                <div class="inv-shop">
                  <b>{{ inv.shopName }}</b>
                  <el-tag size="small" :type="inv.status === 'ISSUED' ? 'success' : 'warning'" effect="plain">{{ inv.status === 'ISSUED' ? '已开具' : '自动开票中' }}</el-tag>
                </div>
                <div class="meta-lines">
                  <div><span>发票抬头</span><span>{{ inv.title }}</span></div>
                  <div v-if="inv.taxNo"><span>税号</span><span>{{ inv.taxNo }}</span></div>
                  <div><span>发票号</span><span>{{ inv.invoiceNo || '系统自动开票处理中' }}</span></div>
                  <div><span>金额</span><span>¥{{ Number(inv.amount || 0).toFixed(2) }}</span></div>
                  <div v-if="inv.issuedAt"><span>开票时间</span><span>{{ inv.issuedAt }}</span></div>
                </div>
                <div v-if="inv.status === 'ISSUED'" class="inv-actions">
                  <el-button size="small" plain :loading="invoiceFileLoading === inv.id" @click="openInvoiceFile(inv, 0)">查看发票</el-button>
                  <el-button size="small" type="primary" plain :loading="invoiceFileLoading === inv.id" @click="openInvoiceFile(inv, 1)">下载发票</el-button>
                </div>
                <div v-else class="mm-muted inv-pending">电子发票在订单发货后由系统自动开具；开具后可在此查看和下载，无需重复申请。</div>
              </div>
            </div>
            <div v-else-if="order.invoice && order.invoice.title" class="invoice-box">
              <div class="inv-title">电子发票信息已提交</div>
              <div class="meta-lines">
                <div><span>发票抬头</span><span>{{ order.invoice.title }}</span></div>
                <div v-if="order.invoice.taxNo"><span>税号</span><span>{{ order.invoice.taxNo }}</span></div>
                <div><span>接收邮箱</span><span>{{ order.invoice.email }}</span></div>
                <div><span>提交时间</span><span>{{ formatTime(order.invoice.appliedAt) }}</span></div>
              </div>
              <div class="mm-muted inv-pending">发票信息已随订单提交，发货后系统自动开具电子发票；跨店订单按店铺分别开具。</div>
            </div>
            <el-button v-else-if="canApplyInvoice" plain style="width: 100%; margin-top: 12px" @click="openInvoice">申请开具电子发票</el-button>
            <div v-else-if="order.status === 'PAID'" class="mm-muted inv-pending" style="margin-top: 12px">订单发货后可申请开具电子发票；跨店订单按店铺分别开票。</div>
          </div>

          <div class="mm-card" v-if="order.payments && order.payments.length">
            <h2 class="section-title"> 支付记录</h2>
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
            <h2 class="section-title">↩ 退款记录</h2>
            <div v-for="r in order.refunds" :key="r.id" class="refund-item">
              <div class="rf-top">
                <span class="rf-no">{{ r.refundNo }}</span>
                <span class="rf-amount">¥{{ Number(r.amount).toFixed(2) }}</span>
              </div>
              <div class="rf-line"><span>退款方式</span><span>退回喵币钱包 · 即时到账</span></div>
              <div v-if="r.remark" class="rf-line"><span>说明</span><span>{{ r.remark }}</span></div>
              <div class="rf-time">{{ r.createdAt?.replace('T', ' ') }}</div>
            </div>
          </div>
        </aside>
      </div>
    </template>

    <!-- 申请发票弹窗 -->
    <el-dialog v-model="invoiceVisible" title="申请电子发票" width="460px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="发票抬头" required>
          <el-input v-model="invoiceForm.title" maxlength="100" placeholder="个人姓名或企业名称" />
        </el-form-item>
        <el-form-item label="纳税人识别号（企业抬头选填）">
          <el-input v-model="invoiceForm.taxNo" maxlength="30" placeholder="企业报销建议填写" />
        </el-form-item>
        <el-form-item label="接收邮箱" required>
          <el-input v-model="invoiceForm.email" maxlength="100" placeholder="电子发票将发送至该邮箱" />
        </el-form-item>
      </el-form>
      <div class="mm-muted">发票将在订单发货后按店铺分别开具，金额为该店铺子订单实付；提交后可在订单详情查看下载。</div>
      <template #footer>
        <el-button @click="invoiceVisible = false">取消</el-button>
        <el-button type="primary" :loading="invoiceSubmitting" @click="submitInvoice">提交申请</el-button>
      </template>
    </el-dialog>

    <!-- 申请售后弹窗 -->
    <el-dialog v-model="asDialog" title=" 申请售后" width="520px" append-to-body>
      <div v-if="asItem" class="as-goods-preview">
        <div class="agp-img">
          <img v-if="asItem.imageUrl" :src="resolveFileUrl(asItem.imageUrl)" :alt="asItem.spuName" />
          <span v-else>🐱</span>
        </div>
        <div class="agp-info">
          <div class="agp-name">{{ asItem.spuName }}</div>
          <div class="mm-muted" style="font-size: 12px">{{ specText(asItem.spec) || '默认规格' }} · 单价 ¥{{ Number(asItem.unitPrice).toFixed(2) }} × {{ asItem.quantity }}</div>
          <div v-if="asItem.productType === 'VIRTUAL'" class="agp-virtual">虚拟商品仅支持「仅退款」，已发放的虚拟内容不支持售后</div>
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
        <el-form-item label="凭证图片（选填）">
          <div style="display:flex;flex-direction:column;gap:8px;width:100%">
            <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
              <el-upload :show-file-list="false" :http-request="uploadEvidence" accept="image/*">
                <el-button size="small" :loading="asEvidenceUploading">上传凭证图片</el-button>
              </el-upload>
              <span class="mm-muted" style="font-size:12px">支持 JPG/PNG/WEBP，单张不超过 5MB；图片与问题描述分开保存</span>
            </div>
            <div v-if="asForm.evidenceUrls.length" class="evidence-thumbs">
              <div v-for="(url, idx) in asForm.evidenceUrls" :key="url" class="evidence-thumb">
                <el-image :src="resolveFileUrl(url)" :preview-src-list="asForm.evidenceUrls.map(resolveFileUrl)" :initial-index="idx" fit="cover" preview-teleported />
                <button type="button" class="evidence-remove" @click="removeEvidence(idx)">×</button>
              </div>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <div class="as-refund-tip">
        <template v-if="asForm.type === 'EXCHANGE'">
          换货：商家同意后买家寄回商品，商家确认收货并重新寄出换货商品，不产生退款。
        </template>
        <template v-else>
          <span v-if="asPreviewError" class="as-preview-error">{{ asPreviewError }}，暂不能提交，请刷新页面后重试。</span>
          预计退款 <b>¥{{ asPreviewAmount.toFixed(2) }}</b>（按实付金额扣除优惠券后按数量分摊，已退款部分不重复退<span v-if="asPreviewFreight > 0">，含按剩余件数重算后退回的运费 ¥{{ asPreviewFreight.toFixed(2) }}</span>）。<br />
          优惠券：整单优惠按商品实付比例分摊；整单全部退款且券未过期时自动退回，部分退款不返还已使用优惠券；运费：未发货整单退款退实付运费；部分退款按剩余件数重算，退回已付运费与剩余件数应收运费的差额。<br />
          {{ asForm.type === 'RETURN_REFUND'
            ? `提交后先由商家处理；商家同意后填写退货物流，退货寄出后 ${returnTimeoutHours()} 小时商家未处理，系统自动退款。`
            : (asSub?.status === 'PAID'
                ? '未发货仅退款提交后系统自动退款，无需商家同意。'
                : '提交后按平台规则自动审核：小额仅退款自动到账；需商家处理的会在售后详情显示剩余时间。') }}
        </template>
      </div>
      <template #footer>
        <el-button @click="asDialog = false">取消</el-button>
        <el-button type="primary" :loading="asSubmitting" :disabled="asForm.type !== 'EXCHANGE' && !asPreview" @click="submitAftersale">提交申请</el-button>
      </template>
    </el-dialog>

    <!-- 商品评价弹窗 -->
    <el-dialog v-model="reviewDialog" title="评价商品" width="480px" append-to-body>
      <div v-if="reviewItem" class="rv-product"> {{ reviewItem.spuName }}</div>
      <el-form label-position="top">
        <el-form-item label="商品评分" required>
          <el-rate v-model="reviewForm.rating" show-text :texts="reviewRateTexts" />
        </el-form-item>
        <el-form-item label="评价内容（选填）">
          <el-input
            v-model="reviewForm.content"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="说说商品质量、物流或使用体验，帮助其他买家参考"
          />
        </el-form-item>
        <el-form-item label="晒图（选填，最多 6 张）">
          <div class="review-upload">
            <el-upload :show-file-list="false" :http-request="uploadReviewImage" accept="image/*" multiple>
              <el-button size="small" :loading="reviewImageUploading">上传评价图片</el-button>
            </el-upload>
            <div v-if="reviewForm.images.length" class="evidence-thumbs">
              <div v-for="(url, idx) in reviewForm.images" :key="url" class="evidence-thumb">
                <el-image :src="resolveFileUrl(url)" :preview-src-list="reviewForm.images.map(resolveFileUrl)" :initial-index="idx" fit="cover" preview-teleported />
                <button type="button" class="evidence-remove" @click="removeReviewImage(idx)">×</button>
              </div>
            </div>
          </div>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="reviewForm.anonymous">匿名评价</el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reviewDialog = false">取消</el-button>
        <el-button type="primary" :loading="reviewSubmitting" @click="submitReview">提交评价</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="addressVisible" title="修改收货地址" width="460px" :close-on-click-modal="false">
      <el-form label-width="82px">
        <el-form-item label="收货人"><el-input v-model="addressForm.receiverName" maxlength="40" /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="addressForm.receiverPhone" maxlength="11" /></el-form-item>
        <el-form-item label="地区"><el-input v-model="addressForm.region" placeholder="如：广东省 惠州市 惠城区" maxlength="100" /></el-form-item>
        <el-form-item label="详细地址"><el-input v-model="addressForm.address" type="textarea" :rows="2" maxlength="260" /></el-form-item>
      </el-form>
      <div class="mm-muted" style="font-size:12px;line-height:1.6">仅待发货订单可修改；已发货后请联系店铺客服协商。</div>
      <template #footer>
        <el-button @click="addressVisible = false">取消</el-button>
        <el-button type="primary" :loading="addressSaving" @click="saveAddress">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.invoice-box { margin-top: 14px; padding: 12px; border-radius: 10px; background: #fff7f2; border: 1px solid #ffe3d4; }
.inv-title { font-weight: 700; margin-bottom: 6px; color: #ff6b35; }
.invoice-record { padding: 10px 0; border-top: 1px dashed #f0d4c3; }
.invoice-record:first-of-type { border-top: 0; padding-top: 2px; }
.inv-shop { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; }
.inv-actions { display: flex; gap: 8px; margin-top: 8px; }
.review-upload { display: flex; flex-direction: column; gap: 8px; }
.inv-pending { margin-top: 8px; font-size: 12px; }

.order-steps { display: flex; align-items: center; gap: 12px; padding: 16px 22px; margin-bottom: 14px; }
.os-step { display: flex; align-items: center; gap: 8px; color: var(--mm-text-3); font-size: 14px; }
.os-step b { width: 24px; height: 24px; border-radius: 50%; display: inline-flex; align-items: center; justify-content: center; background: var(--mm-bg-subtle); color: var(--mm-text-3); }
.os-step.active { color: var(--mm-text-1); font-weight: 600; }
.os-step.active b { background: var(--mm-color-primary); color: #fff; }
.os-step.done b { background: #22c55e; color: #fff; }
.os-line { flex: 1; height: 2px; background: var(--mm-border); min-width: 24px; }
.os-line.done { background: #22c55e; }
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
.rv-product {
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--mm-bg-subtle);
  color: var(--mm-text-1);
  font-weight: 600;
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
.evidence-thumbs { display: flex; flex-wrap: wrap; gap: 8px; }
.evidence-thumb { position: relative; width: 64px; height: 64px; border-radius: 8px; overflow: hidden; border: 1px solid var(--mm-border); }
.evidence-thumb :deep(.el-image) { width: 100%; height: 100%; display: block; }
.evidence-remove {
  position: absolute; top: 2px; right: 2px; width: 18px; height: 18px; border: none; border-radius: 50%;
  background: rgba(0, 0, 0, 0.6); color: #fff; line-height: 16px; font-size: 14px; cursor: pointer; padding: 0;
}
.as-preview-error { display: block; color: #d4380d; font-weight: 600; margin-bottom: 6px; }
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
  border-radius: var(--mm-radius-lg);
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
.receiver-actions { display: flex; gap: 8px; margin-top: 8px; }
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

.sub-discount,
.amount-line.discount {
  color: #d97706;
}
.pay-method.disabled { opacity: .55; cursor: not-allowed; filter: grayscale(.25); }
.pay-method.disabled .pm-icon { background: #f2f3f5; color: #9aa0a6; }
.muted-badge { background: #f2f3f5 !important; color: #8b9098 !important; }
</style>
