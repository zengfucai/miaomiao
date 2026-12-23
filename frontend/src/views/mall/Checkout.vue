<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { Plus, Location, ArrowLeft, Lock } from '@element-plus/icons-vue'
import { orderApi, addressApi, walletApi, operationApi } from '../../api'
import { useCartStore } from '../../stores/cart'
import AddressFormDialog from '../../components/AddressFormDialog.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmError from '../../components/ui/MmError.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmButton from '../../components/ui/MmButton.vue'
import { useBreakpoint } from '../../composables/useBreakpoint'

const route = useRoute()
const router = useRouter()
const cartStore = useCartStore()
const { isMobile } = useBreakpoint()

const initialLoading = ref(true)
const error = ref(false)
const emptySelection = ref(false)
const previewLoading = ref(false)
const submitting = ref(false)
const addresses = ref([])
const selectedAddressId = ref(null)
const preview = ref(null)
const buyerRemark = ref('')
const deliveryMethod = ref('EXPRESS')
const invoiceEnabled = ref(false)
const invoiceTitle = ref('')
const invoiceTaxNo = ref('')
const invoiceEmail = ref('')
const dialogVisible = ref(false)
const myCoupons = ref([])
const couponsLoading = ref(false)
const selectedCouponId = ref(null)

// 支付方式：当前开放喵币支付
const payMethod = ref('WALLET')
const payMethods = [
  { key: 'WALLET', name: '喵币支付', icon: '币', desc: '1 喵币 = 1 元，余额直接抵扣' },
  { key: 'WECHAT', name: '微信支付', icon: '微', desc: '预留入口，暂未开放', disabled: true },
  { key: 'ALIPAY', name: '支付宝', icon: '支', desc: '预留入口，暂未开放', disabled: true }
]
const walletBalance = ref(0)
const walletLoading = ref(false)
const walletLoaded = ref(false)
const walletError = ref(false)

const payable = computed(() => Number(preview.value?.payableAmount || 0))
const couponDiscount = computed(() => Number(preview.value?.couponDiscount || 0))
const walletEnough = computed(() => walletLoaded.value && walletBalance.value >= payable.value)
const walletShort = computed(() => Math.max(0, payable.value - walletBalance.value))

function parseTime (value) {
  if (!value) return null
  if (Array.isArray(value)) {
    return new Date(value[0], (value[1] || 1) - 1, value[2] || 1, value[3] || 0, value[4] || 0, value[5] || 0).getTime()
  }
  const t = Date.parse(String(value).replace(' ', 'T'))
  return Number.isNaN(t) ? null : t
}

function couponUsable (c) {
  if (!c || c.status !== 'UNUSED' || c.displayStatus === 'EXPIRED') return false
  const now = Date.now()
  const start = parseTime(c.startAt)
  const end = parseTime(c.endAt)
  if (start && start > now) return false
  if (end && end < now) return false
  const min = Number(c.minAmount || 0)
  if (c.type === 'SHOP') {
    const shop = shops.value.find((s) => Number(s.shopId) === Number(c.shopId))
    return !!shop && Number(shop.goodsAmount || 0) >= min
  }
  return Number(preview.value?.totalGoodsAmount || 0) >= min
}

const usableCoupons = computed(() => myCoupons.value.filter(couponUsable))
const selectedCoupon = computed(() => usableCoupons.value.find((c) => c.id === selectedCouponId.value) || null)

function formatCouponDate (value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 10)
}

async function loadCoupons () {
  couponsLoading.value = true
  try {
    myCoupons.value = await operationApi.myCoupons('UNUSED')
  } catch (e) {
    myCoupons.value = []
  } finally {
    couponsLoading.value = false
  }
}

function chooseCoupon (id) {
  if (previewLoading.value) return
  const next = id || null
  if (selectedCouponId.value === next) return
  selectedCouponId.value = next
  loadPreview()
}

async function fetchWallet () {
  walletLoading.value = true
  walletError.value = false
  try {
    const ov = await walletApi.overview()
    walletBalance.value = Number(ov?.balance || 0)
    walletLoaded.value = true
  } catch (e) {
    walletError.value = true
  } finally {
    walletLoading.value = false
  }
}

function selectPayMethod (m) {
  if (m.key !== 'WALLET') return
  payMethod.value = 'WALLET'
}

async function guideRecharge (redirect) {
  try {
    await ElMessageBox.confirm(
      `喵币余额不足，还需 ¥${walletShort.value.toFixed(2)}，是否去充值？充值审核到账后即可使用喵币支付。`,
      '余额不足',
      { type: 'warning', confirmButtonText: '去充值', cancelButtonText: '再想想' }
    )
    router.push({ path: '/wallet/recharge', query: redirect ? { redirect } : {} })
  } catch (e) {}
}

const itemIds = computed(() => {
  const raw = route.query.itemIds
  if (!raw) return []
  return String(raw).split(',').map((s) => Number(s)).filter((n) => Number.isFinite(n) && n > 0)
})

const shops = computed(() => preview.value?.shops || [])
const allVirtual = computed(() => shops.value.length > 0
  && shops.value.every((shop) => (shop.items || []).length > 0 && (shop.items || []).every((item) => item.virtual)))
const selectedAddress = computed(() => addresses.value.find((a) => a.id === selectedAddressId.value) || null)

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function loadAddresses (preferId) {
  addresses.value = await addressApi.list()
  if (preferId && addresses.value.some((a) => a.id === preferId)) {
    selectedAddressId.value = preferId
  } else if (!selectedAddressId.value || !addresses.value.some((a) => a.id === selectedAddressId.value)) {
    const def = addresses.value.find((a) => a.isDefault) || addresses.value[0]
    selectedAddressId.value = def ? def.id : null
  }
}

async function loadPreview () {
  previewLoading.value = true
  try {
    const payload = { deliveryMethod: deliveryMethod.value }
    if (itemIds.value.length) payload.itemIds = itemIds.value
    if (selectedAddressId.value) payload.addressId = selectedAddressId.value
    if (selectedCouponId.value) payload.userCouponId = selectedCouponId.value
    try {
      preview.value = await orderApi.preview(payload)
    } catch (e) {
      // 优惠券失效/不满足门槛时自动取消选券并恢复无券预览
      if (payload.userCouponId) {
        selectedCouponId.value = null
        delete payload.userCouponId
        preview.value = await orderApi.preview(payload)
      } else {
        throw e
      }
    }
  } catch (e) {
    if (!preview.value) error.value = true
  } finally {
    previewLoading.value = false
  }
}

watch(deliveryMethod, () => loadPreview())

async function init () {
  initialLoading.value = true
  error.value = false
  try {
    await loadAddresses()
    await loadPreview()
  } catch (e) {
    if (!preview.value) error.value = true
  } finally {
    initialLoading.value = false
  }
}

function chooseAddress (a) {
  if (selectedAddressId.value === a.id) return
  selectedAddressId.value = a.id
  loadPreview()
}

async function onAddressSaved (saved) {
  if (saved?.id) {
    await loadAddresses(saved.id)
    await loadPreview()
  } else {
    await loadAddresses()
    await loadPreview()
  }
}

async function submitOrder () {
  if (!allVirtual.value && !selectedAddress.value) {
    ElMessage.warning('请先选择或新增收货地址')
    return
  }
  if (!shops.value.length) {
    ElMessage.warning('没有可结算的商品')
    return
  }
  if (invoiceEnabled.value && !invoiceTitle.value.trim()) {
    ElMessage.warning('请填写发票抬头，或取消开具发票')
    return
  }
  if (invoiceEmail.value.trim() && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(invoiceEmail.value.trim())) {
    ElMessage.warning('发票接收邮箱格式不正确')
    return
  }
  if (!walletLoaded.value) {
    await fetchWallet()
  }
  submitting.value = true
  try {
    const payload = {
      addressId: allVirtual.value ? undefined : selectedAddressId.value,
      buyerRemark: buyerRemark.value.trim() || undefined,
      deliveryMethod: allVirtual.value ? 'EXPRESS' : deliveryMethod.value,
      userCouponId: selectedCouponId.value || undefined,
      invoiceTitle: invoiceEnabled.value ? invoiceTitle.value.trim() : undefined,
      invoiceTaxNo: invoiceEnabled.value ? (invoiceTaxNo.value.trim() || undefined) : undefined,
      invoiceEmail: invoiceEnabled.value ? (invoiceEmail.value.trim() || undefined) : undefined
    }
    if (itemIds.value.length) payload.itemIds = itemIds.value
    const order = await orderApi.create(payload)
    cartStore.refreshCount()
    // 统一逻辑：先创建待支付订单，买家在订单详情页确认支付或取消，超时由系统自动取消
    ElMessage.success('订单已提交，请在 30 分钟内完成支付')
    router.replace(`/orders/${order.id}`)
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  init().then(loadCoupons)
  fetchWallet()
})
</script>

<template>
  <div class="mm-page checkout-page">
    <div class="checkout-top">
      <el-button text :icon="ArrowLeft" @click="router.push('/cart')">返回购物车</el-button>
      <div class="steps">
        <span class="step active"><b>1</b> 确认订单</span>
        <span class="sep"></span>
        <span class="step"><b>2</b> 支付</span>
        <span class="sep"></span>
        <span class="step"><b>3</b> 完成</span>
      </div>
    </div>

    <div v-if="initialLoading" class="mm-card state-card">
      <MmSkeleton type="list" :count="3" />
    </div>

    <div v-else-if="emptySelection" class="mm-card state-card">
      <MmEmpty icon="cart" title="还没有选择要结算的商品" description="请先回购物车勾选商品，再提交订单">
        <MmButton type="primary" round @click="router.push('/cart')">返回购物车</MmButton>
      </MmEmpty>
    </div>

    <div v-else-if="error && !preview" class="mm-card state-card">
      <MmError title="结算信息加载失败了" description="网络好像开小差了，点一下重新加载" :loading="initialLoading" @retry="init" />
    </div>

    <div v-else class="checkout-grid" v-loading="previewLoading">
      <div class="checkout-main">
        <!-- 收货地址（纯虚拟商品无需地址） -->
        <div v-if="!allVirtual" class="mm-card section-card">
          <div class="section-head">
            <h2> 收货地址</h2>
            <div class="head-actions">
              <el-button text type="primary" @click="router.push('/addresses')">管理地址</el-button>
              <el-button size="small" round :icon="Plus" @click="dialogVisible = true">新增地址</el-button>
            </div>
          </div>

          <div v-if="!addresses.length" class="no-address">
            <div class="mm-muted">还没有收货地址，添加后即可计算运费并下单</div>
            <el-button type="primary" round :icon="Plus" @click="dialogVisible = true">新增收货地址</el-button>
          </div>

          <div v-else class="address-options">
            <div
              v-for="a in addresses"
              :key="a.id"
              class="addr-option"
              :class="{ selected: selectedAddressId === a.id }"
              @click="chooseAddress(a)"
            >
              <div class="addr-top">
                <span class="name">{{ a.receiverName }}</span>
                <span class="phone">{{ a.phone }}</span>
                <el-tag v-if="a.isDefault" size="small" type="warning" effect="plain" round>默认</el-tag>
              </div>
              <div class="addr-text">
                <el-icon><Location /></el-icon>
                <span>{{ a.province }} {{ a.city }} {{ a.district }} {{ a.detail }}</span>
              </div>
              <div class="addr-check" v-if="selectedAddressId === a.id">✓</div>
            </div>
          </div>
        </div>

        <!-- 商品清单 -->
        <div class="mm-card section-card">
          <div class="section-head">
            <h2> 商品清单</h2>
            <span class="mm-muted">共 {{ preview?.itemCount || 0 }} 种商品、{{ preview?.totalQuantity || 0 }} 件，将按店铺拆分为 {{ preview?.shopCount || 0 }} 个子订单</span>
          </div>

          <div v-for="shop in shops" :key="shop.shopId" class="shop-block">
            <div class="shop-head">
              <span class="shop-name"> {{ shop.shopName }}</span>
              <span class="mm-muted">小计 ¥{{ Number(shop.payableAmount).toFixed(2) }}<template v-if="!allVirtual">（含运费 ¥{{ Number(shop.freightAmount).toFixed(2) }}）</template></span>
            </div>
            <div v-for="item in shop.items" :key="item.cartItemId" class="goods-item">
              <div class="goods-img" @click="router.push(`/products/${item.spuId}`)">
                <img v-if="item.image" :src="resolveFileUrl(item.image)" :alt="item.spuName" />
                <span v-else>🐱</span>
              </div>
              <div class="goods-main">
                <div class="goods-name">{{ item.spuName }}</div>
                <div class="goods-spec">
                  <span v-if="specText(item.spec)">{{ specText(item.spec) }}</span>
                  <span v-else class="mm-muted">默认规格</span>
                  <span v-if="item.virtual" class="virtual-chip">虚拟{{ item.cardKey ? ' · 卡密' : '' }}</span>
                </div>
              </div>
              <div class="goods-price">¥{{ Number(item.price).toFixed(2) }}</div>
              <div class="goods-qty">× {{ item.quantity }}</div>
              <div class="goods-subtotal">¥{{ Number(item.subtotal).toFixed(2) }}</div>
            </div>
            <div class="shop-foot">
              <span>货款 ¥{{ Number(shop.goodsAmount).toFixed(2) }}</span>
              <span v-if="Number(shop.couponAmount) > 0" class="shop-discount">优惠券 -¥{{ Number(shop.couponAmount).toFixed(2) }}</span>
              <span v-if="!allVirtual">
                运费
                <b :class="{ free: Number(shop.freightAmount) === 0 }">
                  {{ Number(shop.freightAmount) === 0 ? '包邮' : '¥' + Number(shop.freightAmount).toFixed(2) }}
                </b>
              </span>
              <span v-else class="mm-muted">虚拟商品 · 无需运费</span>
            </div>
          </div>
        </div>
        <!-- 优惠券 -->
        <div class="mm-card section-card coupon-card">
          <div class="section-head">
            <h2> 优惠券</h2>
            <div class="head-actions">
              <span v-if="couponDiscount > 0" class="coupon-saved">已省 ¥{{ couponDiscount.toFixed(2) }}</span>
              <el-button text type="primary" size="small" @click="router.push('/coupons')">去领券</el-button>
            </div>
          </div>
          <div v-if="couponsLoading" class="coupon-loading">优惠券加载中…</div>
          <div v-else-if="!usableCoupons.length" class="coupon-empty">
            <template v-if="myCoupons.length">当前商品暂不满足已有优惠券的使用条件</template>
            <template v-else>暂无可用优惠券，<button type="button" class="link-btn" @click="router.push('/coupons')">去领券中心看看</button></template>
          </div>
          <div v-else class="coupon-list">
            <button
              type="button"
              class="coupon-opt none"
              :class="{ active: !selectedCouponId }"
              :disabled="previewLoading"
              @click="chooseCoupon(null)"
            >
              <span class="coupon-none-text">不使用优惠券</span>
              <span class="coupon-radio">{{ !selectedCouponId ? '✓' : '' }}</span>
            </button>
            <button
              v-for="c in usableCoupons"
              :key="c.id"
              type="button"
              class="coupon-opt"
              :class="{ active: selectedCouponId === c.id }"
              :disabled="previewLoading"
              @click="chooseCoupon(c.id)"
            >
              <span class="coupon-amount"><small>¥</small>{{ Number(c.amount).toFixed(0) }}<i>满{{ Number(c.minAmount).toFixed(0) }}可用</i></span>
              <span class="coupon-info">
                <b>{{ c.name }}</b>
                <small>{{ c.type === 'SHOP' ? c.shopName + ' · 店铺券' : '平台通用券' }} · {{ formatCouponDate(c.endAt) }} 到期</small>
              </span>
              <span class="coupon-radio">{{ selectedCouponId === c.id ? '✓' : '' }}</span>
            </button>
          </div>
        </div>
      <!-- 支付方式 -->
        <div class="mm-card section-card pay-method-card">
          <div class="section-head">
            <h2> 支付方式</h2>
            <span class="mm-muted">1 喵币 = 1 元</span>
          </div>
          <div class="pay-options">
            <button
              v-for="m in payMethods"
              :key="m.key"
              type="button"
              class="pay-opt"
              :class="{ active: payMethod === m.key && !m.disabled, disabled: m.disabled }"
              @click="selectPayMethod(m)"
            >
              <span class="po-icon" aria-hidden="true">{{ m.icon }}</span>
              <span class="po-main">
                <b>
                  {{ m.name }}
                  <em v-if="m.disabled" class="po-tag">暂未开放</em>
                </b>
                <small v-if="m.key === 'WALLET'">
                  <template v-if="walletLoading">余额加载中...</template>
                  <template v-else-if="walletError">余额获取失败，请点击下方重试</template>
                  <template v-else>可用余额 ¥{{ walletBalance.toFixed(2) }}</template>
                </small>
                <small v-else>{{ m.desc }}</small>
              </span>
              <span v-if="payMethod === m.key && !m.disabled" class="po-check" aria-hidden="true">✓</span>
            </button>
          </div>
          <div v-if="walletError" class="wallet-err">
            <button type="button" class="wallet-retry" @click="fetchWallet">重试获取余额</button>
          </div>
          <div v-if="walletLoaded && preview" class="pay-hint" :class="{ short: !walletEnough }">
            <template v-if="walletEnough">喵币余额充足 ¥{{ walletBalance.toFixed(2) }}，提交后在订单详情页确认支付 ¥{{ payable.toFixed(2) }}</template>
            <template v-else>喵币余额不足，还差 ¥{{ walletShort.toFixed(2) }}，仍可先提交订单，再在订单详情页去充值</template>
          </div>
        </div>
      </div>

      <!-- 结算摘要 -->
      <aside class="checkout-side">
        <div class="mm-card summary-card">
          <h2 class="summary-title">订单摘要</h2>
          <div class="summary-address" v-if="allVirtual">
            <div class="sa-name">虚拟商品</div>
            <div class="sa-text">无需收货地址，支付后按商品类型自动发放卡密、兑换码或会员权益，可在订单详情查看</div>
          </div>
          <div class="summary-address" v-else-if="selectedAddress">
            <div class="sa-name">{{ selectedAddress.receiverName }} {{ selectedAddress.phone }}</div>
            <div class="sa-text">{{ selectedAddress.province }} {{ selectedAddress.city }} {{ selectedAddress.district }} {{ selectedAddress.detail }}</div>
          </div>
          <div class="summary-address placeholder" v-else>请选择收货地址</div>

          <div class="amount-row">
            <span>商品总额</span>
            <span>¥{{ Number(preview?.totalGoodsAmount || 0).toFixed(2) }}</span>
          </div>
          <div class="amount-row" v-if="!allVirtual">
            <span>运费总额</span>
            <span>{{ Number(preview?.totalFreightAmount || 0) === 0 ? '¥0.00（包邮）' : '¥' + Number(preview?.totalFreightAmount || 0).toFixed(2) }}</span>
          </div>
          <div v-if="couponDiscount > 0" class="amount-row discount">
            <span>优惠券{{ selectedCoupon?.name ? '（' + selectedCoupon.name + '）' : '' }}</span>
            <span>-¥{{ couponDiscount.toFixed(2) }}</span>
          </div>
          <div class="amount-row total">
            <span>应付总额</span>
            <span class="total-price">¥{{ Number(preview?.payableAmount || 0).toFixed(2) }}</span>
          </div>

          <el-input
            v-model="buyerRemark"
            type="textarea"
            :rows="2"
            maxlength="200"
            show-word-limit
            placeholder="给商家留言（选填）"
            class="remark-input"
          />

          <div class="delivery-choice" v-if="!allVirtual">
            <div class="dc-label">配送方式</div>
            <el-radio-group v-model="deliveryMethod">
              <el-radio value="EXPRESS">普通快递（按运费模板）</el-radio>
              <el-radio value="EXPRESS_FAST">加急快递（优先发货）</el-radio>
              <el-radio value="PICKUP">上门自提（免运费，提交后联系商家）</el-radio>
            </el-radio-group>
          </div>

          <div class="delivery-choice invoice-choice">
            <div class="dc-label">
              <el-checkbox v-model="invoiceEnabled">开具电子发票</el-checkbox>
            </div>
            <div v-if="invoiceEnabled" class="invoice-fields">
              <el-input v-model="invoiceTitle" maxlength="150" placeholder="发票抬头（个人/公司名称）" />
              <el-input v-model="invoiceTaxNo" maxlength="50" placeholder="税号（企业抬头选填）" />
              <el-input v-model="invoiceEmail" maxlength="100" placeholder="接收邮箱（选填，默认订单页可补填）" />
              <div class="mm-muted invoice-tip">发票金额按订单实付金额开具，提交后可在订单详情查看。</div>
            </div>
          </div>

          <el-button
            type="primary"
            size="large"
            round
            class="submit-btn"
            :loading="submitting"
            :disabled="!shops.length || (!allVirtual && !selectedAddress)"
            @click="submitOrder"
          >
            <el-icon style="margin-right: 6px"><Lock /></el-icon>
            提交订单
          </el-button>
          <div class="mm-muted tip">
            提交后请在 {{ preview?.payTimeoutMinutes || 30 }} 分钟内完成支付，超时订单将自动取消并释放库存。
          </div>
        </div>
      </aside>
    </div>

    <AddressFormDialog v-model="dialogVisible" :address="null" @saved="onAddressSaved" />

    <div v-if="isMobile" class="mobile-checkout-bar">
      <div class="mcb-total">
        <span>应付总额</span>
        <b>¥{{ Number(preview?.payableAmount || 0).toFixed(2) }}</b>
      </div>
      <el-button type="primary" round class="mcb-submit" :loading="submitting" :disabled="!shops.length || (!allVirtual && !selectedAddress)" @click="submitOrder">提交订单</el-button>
    </div>
  </div>
</template>

<style scoped>
/* 优惠券 */
.invoice-fields { display: flex; flex-direction: column; gap: 8px; margin-top: 8px; }
.invoice-tip { font-size: 12px; }

.coupon-saved {
  font-size: 12px;
  font-weight: 600;
  color: #d97706;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 999px;
  padding: 2px 10px;
}

.coupon-loading,
.coupon-empty {
  font-size: 13px;
  color: var(--mm-text-secondary);
  padding: 6px 0;
}

.link-btn {
  border: none;
  background: transparent;
  color: var(--mm-color-primary);
  cursor: pointer;
  padding: 0;
  font-size: 13px;
}

.coupon-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.coupon-opt {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  text-align: left;
  padding: 10px 12px;
  border-radius: var(--mm-radius-md);
  border: 1.5px solid var(--mm-border);
  background: var(--mm-bg-card);
  cursor: pointer;
  transition: border-color var(--mm-transition), background var(--mm-transition), box-shadow var(--mm-transition);
}

.coupon-opt:hover:not(:disabled) {
  border-color: var(--mm-color-primary);
}

.coupon-opt.active {
  border-color: #f59e0b;
  background: #fffbeb;
  box-shadow: 0 0 0 2px rgba(245, 158, 11, 0.12);
}

.coupon-opt:disabled {
  cursor: wait;
  opacity: 0.75;
}

.coupon-amount {
  flex-shrink: 0;
  width: 82px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #d97706;
  font-size: 24px;
  font-weight: 700;
  line-height: 1.1;
  border-right: 1px dashed #fcd34d;
  padding-right: 10px;
}

.coupon-amount small {
  font-size: 13px;
  font-weight: 600;
}

.coupon-amount i {
  font-style: normal;
  font-size: 11px;
  font-weight: 500;
  color: #b45309;
  margin-top: 3px;
}

.coupon-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.coupon-info b {
  font-size: 14px;
  color: var(--mm-text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.coupon-info small {
  font-size: 12px;
  color: var(--mm-text-2);
}

.coupon-radio {
  flex-shrink: 0;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  border: 1.5px solid var(--mm-border-strong);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
}

.coupon-opt.active .coupon-radio {
  background: #f59e0b;
  border-color: #f59e0b;
}

.coupon-none-text {
  flex: 1;
  font-size: 13px;
  color: var(--mm-text-2);
}

.shop-discount {
  color: #d97706;
  font-weight: 500;
}

.amount-row.discount {
  color: #d97706;
}

.amount-row.discount span:last-child {
  font-weight: 600;
}

@media (max-width: 560px) {
  .coupon-opt {
    padding: 9px 10px;
    gap: 8px;
  }

  .coupon-amount {
    width: 68px;
    font-size: 21px;
  }
}

/* 支付方式 */
.pay-options {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--mm-space-3);
}

.pay-opt {
  position: relative;
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  text-align: left;
  padding: var(--mm-space-3);
  min-height: var(--mm-control-h);
  border-radius: var(--mm-radius-md);
  border: 1px solid var(--mm-border-strong);
  background: var(--mm-bg-card);
  cursor: pointer;
  transition: border-color var(--mm-transition), background var(--mm-transition);
}

.pay-opt:hover {
  border-color: var(--mm-color-primary);
}

.pay-opt.active {
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-softer);
  box-shadow: 0 0 0 2px var(--mm-primary-glow);
}

.pay-opt.disabled {
  background: var(--mm-bg-subtle);
  border-color: var(--mm-border);
  cursor: not-allowed;
}

.po-icon {
  font-size: var(--mm-font-lg);
  flex-shrink: 0;
}

.po-main {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-1);
  min-width: 0;
  flex: 1;
}

.po-main b {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  flex-wrap: wrap;
}

.po-main small {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.pay-opt.disabled .po-main b,
.pay-opt.disabled .po-main small {
  color: var(--mm-text-3);
}

.po-tag {
  font-style: normal;
  font-size: var(--mm-font-xs);
  font-weight: 500;
  padding: 0 var(--mm-space-1);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-bg-card);
  color: var(--mm-text-3);
  border: 1px solid var(--mm-border);
}

.po-check {
  color: var(--mm-color-primary);
  font-weight: 700;
  font-size: var(--mm-font-md);
  flex-shrink: 0;
}

.wallet-err {
  margin-top: var(--mm-space-2);
}

.wallet-retry {
  border: none;
  background: transparent;
  color: var(--mm-color-primary);
  font-size: var(--mm-font-xs);
  cursor: pointer;
  padding: var(--mm-space-1) 0;
}

.pay-hint {
  margin-top: var(--mm-space-3);
  font-size: var(--mm-font-xs);
  color: var(--mm-color-success);
  background: var(--mm-color-success-soft);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-2) var(--mm-space-3);
}

.pay-hint.short {
  color: var(--mm-color-warning);
  background: var(--mm-color-warning-soft);
}

@media (max-width: 767px) {
  .checkout-page { padding-bottom: calc(var(--mm-tabbar-h) + 86px + env(safe-area-inset-bottom)); }
  .summary-card .submit-btn, .summary-card .tip { display: none; }
  .submit-btn { display: none; }
  .mobile-checkout-bar { position: fixed; left: 0; right: 0; bottom: calc(var(--mm-tabbar-h) + env(safe-area-inset-bottom)); z-index: 90; display: flex; align-items: center; justify-content: space-between; gap: var(--mm-space-3); padding: 10px 14px; background: rgba(255, 255, 255, 0.96); backdrop-filter: blur(10px); border-top: 1px solid var(--mm-border); box-shadow: 0 -4px 16px rgba(31, 31, 31, 0.08); }
  .mcb-total { display: flex; flex-direction: column; line-height: 1.2; flex-shrink: 0; }
  .mcb-total span { font-size: 11px; color: var(--mm-text-2); }
  .mcb-total b { font-size: 20px; font-weight: 800; color: var(--mm-color-price); }
  .mcb-submit { flex: 1; max-width: 190px; height: 44px; font-size: 16px; }
  .pay-options {
    grid-template-columns: 1fr;
    gap: var(--mm-space-2);
  }
}

.state-card { min-height: 260px; }
.checkout-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
  flex-wrap: wrap;
  gap: 8px;
}
.steps {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: var(--mm-text-3);
}
.step {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.step b {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #e5e5e5;
  color: #666666;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}
.step.active {
  color: var(--mm-primary);
  font-weight: 600;
}
.step.active b {
  background: var(--mm-primary);
}
.sep {
  width: 28px;
  height: 1px;
  background: var(--mm-border);
}
.checkout-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 330px;
  gap: 16px;
  align-items: start;
}
.section-card + .section-card {
  margin-top: 16px;
}
.section-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.section-head h2 {
  margin: 0;
  font-size: 17px;
}
.head-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}
.no-address {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 24px 0;
}
.address-options {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}
.addr-option {
  position: relative;
  border: 1.5px solid var(--mm-border);
  border-radius: var(--mm-radius-md);
  padding: 12px 14px;
  cursor: pointer;
  transition: all 0.2s;
  background: var(--mm-bg-card);
}
.addr-option:hover {
  border-color: var(--mm-primary-5);
}
.addr-option.selected {
  border-color: var(--mm-primary);
  background: var(--mm-color-primary-softer);
  box-shadow: 0 4px 14px var(--mm-primary-glow);
}
.addr-top {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}
.addr-top .name {
  font-weight: 600;
  font-size: 15px;
}
.addr-top .phone {
  color: var(--mm-text-secondary);
  font-size: 13px;
}
.addr-text {
  display: flex;
  gap: 5px;
  font-size: 13px;
  color: var(--mm-text-secondary);
  line-height: 1.55;
  padding-right: 18px;
}
.addr-text .el-icon {
  margin-top: 3px;
  flex-shrink: 0;
  color: var(--mm-primary);
}
.addr-check {
  position: absolute;
  right: 10px;
  bottom: 8px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--mm-primary);
  color: var(--mm-bg-card);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
}
.shop-block {
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-md);
  overflow: hidden;
}
.shop-block + .shop-block {
  margin-top: 14px;
}
.shop-head {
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
.shop-name {
  font-weight: 600;
  font-size: 14px;
}
.goods-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
}
.goods-item + .goods-item {
  border-top: 1px dashed var(--mm-border);
}
.goods-img {
  width: 58px;
  height: 58px;
  border-radius: 8px;
  background: var(--mm-bg-page);
  overflow: hidden;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.goods-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.goods-main {
  flex: 1;
  min-width: 0;
}
.goods-name {
  font-size: 14px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.goods-spec {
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
.goods-price {
  width: 78px;
  text-align: right;
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.goods-qty {
  width: 48px;
  text-align: center;
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.goods-subtotal {
  width: 88px;
  text-align: right;
  font-weight: 600;
  font-size: 14px;
}
.shop-foot {
  display: flex;
  justify-content: flex-end;
  gap: 18px;
  padding: 10px 14px;
  background: var(--mm-bg-page);
  border-top: 1px solid var(--mm-border);
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.shop-foot b {
  color: var(--mm-text);
}
.shop-foot b.free {
  color: var(--mm-color-success);
}
.summary-card {
  position: sticky;
  top: 86px;
}
.summary-title {
  margin: 0 0 12px;
  font-size: 17px;
}
.summary-address {
  background: var(--mm-bg-page);
  border: 1px dashed var(--mm-border);
  border-radius: 8px;
  padding: 10px 12px;
  margin-bottom: 14px;
}
.summary-address.placeholder {
  color: var(--mm-text-secondary);
  font-size: 13px;
  text-align: center;
}
.sa-name {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 4px;
}
.sa-text {
  font-size: 12px;
  color: var(--mm-text-secondary);
  line-height: 1.55;
}
.amount-row {
  display: flex;
  justify-content: space-between;
  font-size: 14px;
  color: var(--mm-text-secondary);
  padding: 6px 0;
}
.amount-row.total {
  border-top: 1px solid var(--mm-border);
  margin-top: 8px;
  padding-top: 12px;
  color: var(--mm-text);
  font-weight: 600;
}
.total-price {
  color: var(--mm-primary);
  font-size: 24px;
  font-weight: 700;
  line-height: 1;
}
.delivery-choice { margin-top: 14px; }
.dc-label { font-size: 13px; color: var(--mm-text-secondary); margin-bottom: 6px; }
.remark-input {
  margin-top: 12px;
}
.submit-btn {
  width: 100%;
  margin-top: 14px;
  height: 46px;
  font-size: 16px;
  font-weight: 600;
}
.tip {
  margin-top: 10px;
  line-height: 1.6;
}
@media (max-width: 900px) {
  .checkout-grid {
    grid-template-columns: 1fr;
  }
  .summary-card {
    position: static;
  }
  .goods-price {
    display: none;
  }
}
@media (max-width: 560px) {
  .goods-item {
    flex-wrap: wrap;
    gap: 8px;
  }
  .goods-subtotal {
    width: auto;
    margin-left: auto;
  }
  .steps {
    display: none;
  }
}
</style>
