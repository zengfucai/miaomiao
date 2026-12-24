<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { Delete, Location } from '@element-plus/icons-vue'
import { resolveFileUrl } from '../../config'
import { cartApi, mallApi, operationApi } from '../../api'
import ProductCard from '../../components/ProductCard.vue'
import { useCartStore } from '../../stores/cart'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmPrice from '../../components/ui/MmPrice.vue'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'

const router = useRouter()
const cartStore = useCartStore()
const { isMobile } = useBreakpoint()

const initialLoading = ref(true)
const busy = ref(false)
const error = ref(false)
const needLogin = ref(false)
const recommend = ref([])
async function loadRecommend () {
  try {
    const home = await mallApi.home()
    recommend.value = (home.hotProducts || []).slice(0, 8)
  } catch (e) { recommend.value = [] }
}

const regions = [
  { label: '默认地区', code: '' },
  { label: '广东', code: 'GUANGDONG' },
  { label: '广西', code: 'GUANGXI' },
  { label: '浙江', code: 'ZHEJIANG' },
  { label: '江苏', code: 'JIANGSU' },
  { label: '上海', code: 'SHANGHAI' },
  { label: '北京', code: 'BEIJING' },
  { label: '其他地区', code: 'OTHER' }
]

const cart = computed(() => cartStore.cart)
const shops = computed(() => cart.value?.shops || [])
const couponHints = ref({})

async function loadCouponHints () {
  const next = {}
  for (const shop of shops.value) {
    const goods = Number(shop.goodsAmount || 0)
    if (!goods) continue
    try {
      const coupons = await operationApi.availableCoupons(shop.shopId)
      const usable = (coupons || [])
        .map((c) => ({ ...c, min: Number(c.minAmount || 0), cut: Number(c.amount || 0) }))
        .filter((c) => c.min > goods && c.cut > 0)
        .sort((a, b) => (a.min - goods) - (b.min - goods))
      if (usable.length) {
        next[shop.shopId] = { ...usable[0], gap: (usable[0].min - goods).toFixed(2) }
      }
    } catch (e) { /* 凑单提示失败不影响购物车 */ }
  }
  couponHints.value = next
}

function applyCart (data) {
  cartStore.cart = data
  cartStore.count = (data.shops || []).reduce(
    (sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0
  )
  loadCouponHints()
}

async function loadCart (regionCode) {
  error.value = false
  try {
    const data = await cartStore.fetchCart(regionCode)
    cartStore.count = (data.shops || []).reduce(
      (sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0
    )
    loadCouponHints()
  } catch (e) {
    // 区分登录失效与真实网络错误，避免把 401 伪装成加载失败
    if (e?.isAuth) needLogin.value = true
    else if (!cart.value) error.value = true
  } finally {
    initialLoading.value = false
  }
}

function retryLoad () {
  initialLoading.value = true
  loadCart()
}

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function run (fn, successMsg = '') {
  if (busy.value) return
  busy.value = true
  try {
    const data = await fn()
    if (data) applyCart(data)
    if (successMsg) ElMessage.success(successMsg)
  } catch (e) {
    ElMessage.error(e?.message || '操作失败，请稍后再试')
  } finally {
    busy.value = false
  }
}

function toggleItem (item, val) {
  run(() => cartApi.update(item.id, { checked: val }))
}

function changeQuantity (item, val) {
  const qty = Number(val)
  if (!qty || qty < 1) return
  run(async () => {
    try {
      return await cartApi.update(item.id, { quantity: qty })
    } catch (e) {
      // 数量不合法（如超出库存），回滚显示并明确提示原因
      ElMessage.warning(e?.message || `该商品最多可购买 ${item.available || 0} 件，数量已按库存调整`)
      await loadCart()
      return null
    }
  })
}

function removeItem (item) {
  ElMessageBox.confirm(`确定从购物车移除“${item.spuName}”吗？`, '移除商品', { type: 'warning' })
    .then(() => run(() => cartApi.remove(item.id), '已从购物车移除'))
    .catch(() => {})
}

function shopCheckState (shop) {
  const validItems = (shop.items || []).filter((i) => i.valid)
  if (!validItems.length) return false
  const checkedCount = validItems.filter((i) => i.checked).length
  if (checkedCount === validItems.length) return true
  if (checkedCount === 0) return false
  return 'indeterminate'
}

function toggleShop (shop, val) {
  const validItems = (shop.items || []).filter((i) => i.valid)
  if (!validItems.length) return
  // 逐条更新，保证同店铺状态一致
  run(async () => {
    let last = null
    const targets = validItems.filter((i) => i.checked !== val)
    for (const it of targets) {
      last = await cartApi.update(it.id, { checked: val })
    }
    return last
  })
}

function toggleAll (val) {
  run(() => cartApi.checkAll(val))
}

function removeChecked () {
  const cnt = cart.value?.selectedQuantity ?? 0
  if (!cnt) {
    ElMessage.info('请先勾选要删除的商品')
    return
  }
  ElMessageBox.confirm(`确定删除已勾选的 ${cnt} 件商品吗？`, '删除已选', { type: 'warning' })
    .then(() => run(() => cartApi.removeChecked(), '已删除所选商品'))
    .catch(() => {})
}

function changeRegion (code) {
  initialLoading.value = true
  loadCart(code)
}

function checkout () {
  if (!cart.value?.selectedQuantity) {
    ElMessage.warning('请先勾选要结算的商品')
    return
  }
  const ids = []
  for (const shop of shops.value) {
    for (const item of shop.items || []) {
      if (item.checked && item.valid) ids.push(item.id)
    }
  }
  if (!ids.length) {
    ElMessage.warning('请先勾选要结算的商品')
    return
  }
  router.push({ path: '/checkout', query: { itemIds: ids.join(',') } })
}

onMounted(() => { loadCart(); loadRecommend() })
</script>

<template>
  <div class="mm-page cart-page">
    <div class="page-head">
      <h1 class="page-title">购物车</h1>
      <div class="region-picker" v-if="shops.length && !initialLoading">
        <el-icon><Location /></el-icon>
        <span class="region-label">运费估算地区</span>
        <el-select :model-value="cartStore.regionCode" size="small" class="region-select" @change="changeRegion">
          <el-option v-for="r in regions" :key="r.code" :label="r.label" :value="r.code" />
        </el-select>
      </div>
    </div>

    <!-- 加载中 -->
    <MmSkeleton v-if="initialLoading" type="list" :count="3" />

    <!-- 加载失败 -->
    <div v-else-if="needLogin" class="state-card">
      <MmEmpty icon="user" title="请先登录查看购物车" description="登录后购物车商品会同步到你的账号">
        <MmButton type="primary" @click="router.push('/login?redirect=/cart')">去登录</MmButton>
      </MmEmpty>
    </div>

    <div v-else-if="error" class="state-card">
      <MmError title="购物车加载失败了" description="请检查网络后重试" @retry="retryLoad" />
    </div>

    <!-- 空状态 -->
    <div v-else-if="!shops.length" class="cart-empty-wrap">
      <div class="state-card">
        <MmEmpty icon="cart" title="购物车还是空的" description="去挑几件喜欢的商品吧，支持多店铺商品一起管理">
          <MmButton type="primary" size="lg" @click="router.push('/products')">去逛逛</MmButton>
        </MmEmpty>
      </div>
      <section v-if="recommend.length" class="cart-recommend">
        <div class="section-head"><h2>猜你喜欢</h2><router-link to="/products" class="more-link">查看更多</router-link></div>
        <div class="mm-product-grid">
          <ProductCard v-for="p in recommend" :key="p.id" :product="p" />
        </div>
      </section>
    </div>

    <!-- 购物车列表 -->
    <template v-else>
      <div class="cart-list" :class="{ 'is-busy': busy }">
        <div v-for="shop in shops" :key="shop.shopId" class="shop-group">
          <div class="group-head">
            <el-checkbox
              :model-value="shopCheckState(shop) === true"
              :indeterminate="shopCheckState(shop) === 'indeterminate'"
              :disabled="!shop.items.some((i) => i.valid)"
              @change="(val) => toggleShop(shop, val)"
            />
            <router-link :to="`/shops/${shop.shopId}`" class="group-shop-name">
              <span class="shop-icon" aria-hidden="true"></span>{{ shop.shopName }}
            </router-link>
            <span class="group-count">{{ shop.items.reduce((s, i) => s + (Number(i.quantity) || 0), 0) }} 件商品</span>
          </div>

          <div class="cart-items">
            <div v-for="item in shop.items" :key="item.id" class="cart-item" :class="{ invalid: !item.valid }">
              <div class="item-check">
                <el-checkbox
                  :model-value="item.checked"
                  :disabled="!item.valid"
                  @change="(val) => toggleItem(item, val)"
                />
              </div>
              <div class="item-img" @click="router.push(`/products/${item.spuId}`)">
                <img v-if="item.image" :src="resolveFileUrl(item.image)" :alt="item.spuName" loading="lazy" decoding="async" />
                <span v-else aria-hidden="true">🐱</span>
              </div>
              <div class="item-main">
                <router-link :to="`/products/${item.spuId}`" class="item-name">{{ item.spuName }}</router-link>
                <div class="item-spec">
                  <span v-if="specText(item.spec)">{{ specText(item.spec) }}</span>
                  <span v-else class="spec-default">默认规格</span>
                  <span v-if="item.productType === 'VIRTUAL'" class="virtual-chip">虚拟{{ item.cardKey ? ' · 卡密' : '' }}</span>
                </div>
                <div v-if="item.issue" class="item-issue">{{ item.issue }}</div>
              </div>
              <div class="item-price">
                <MmPrice :value="item.price" size="sm" tone="price" />
                <span v-if="item.originalPrice && Number(item.originalPrice) > Number(item.price)" class="price-old">
                  ¥{{ Number(item.originalPrice).toFixed(2) }}
                </span>
              </div>
              <div class="item-qty">
                <van-stepper
                  v-if="isMobile"
                  :model-value="item.quantity"
                  :min="1"
                  :max="Math.max(item.available, 1)"
                  :disabled="!item.valid || busy"
                  button-size="32px"
                  integer
                  @change="(val) => changeQuantity(item, val)"
                />
                <el-input-number
                  v-else
                  :model-value="item.quantity"
                  :min="1"
                  :max="Math.max(item.available, 1)"
                  :disabled="!item.valid || busy"
                  size="small"
                  @change="(val) => changeQuantity(item, val)"
                />
              </div>
              <div class="item-subtotal">
                <span class="subtotal-label">小计</span>
                <MmPrice :value="item.subtotal" size="sm" />
              </div>
              <el-button text class="item-del" :icon="Delete" title="删除" aria-label="删除商品" @click="removeItem(item)" />
            </div>
          </div>

          <div class="group-foot">
            <div class="group-summary">
              <span>已选 <b>{{ shop.selectedQuantity ?? shop.selectedCount }}</b> 件</span>
              <span>货款 <b>¥{{ Number(shop.goodsAmount).toFixed(2) }}</b></span>
              <span>
                运费
                <b v-if="shop.freightWarning" class="warn">待确认</b>
                <b v-else :class="{ free: Number(shop.freight) === 0 }">
                  {{ Number(shop.freight) === 0 ? '包邮' : '¥' + Number(shop.freight).toFixed(2) }}
                </b>
              </span>
              <span class="group-total">小计 <b>¥{{ Number(shop.totalAmount).toFixed(2) }}</b></span>
            </div>
            <div class="freight-warn" v-if="shop.freightWarning">{{ shop.freightWarning }}，下单前请确认运费模板</div>
            <div v-if="couponHints[shop.shopId]" class="coupon-hint">
              再买 <b>¥{{ couponHints[shop.shopId].gap }}</b> 可享「满 ¥{{ couponHints[shop.shopId].min }} 减 ¥{{ couponHints[shop.shopId].cut }}」
              <router-link :to="`/shops/${shop.shopId}`">去凑单 →</router-link>
            </div>
          </div>
        </div>
      </div>

      <!-- 底部结算栏 -->
      <div class="checkout-bar">
        <div class="bar-left">
          <el-checkbox :model-value="cart.allChecked" :disabled="busy" @change="toggleAll">全选</el-checkbox>
          <button type="button" class="bar-del" :disabled="!cart.selectedQuantity || busy" @click="removeChecked">
            删除已选
          </button>
          <span v-if="!isMobile" class="bar-region">
            运费按「{{ regions.find((r) => r.code === (cartStore.regionCode || ''))?.label || '默认地区' }}」估算
          </span>
        </div>
        <div class="bar-right">
          <div v-if="!isMobile" class="sum-details">
            <span class="sum-title">优惠明细</span>
            <span>商品总额 <b>¥{{ Number(cart.totalGoodsAmount).toFixed(2) }}</b></span>
            <span>运费 <b :class="{ free: Number(cart.totalFreight) === 0 }">{{ Number(cart.totalFreight) === 0 ? '包邮' : '¥' + Number(cart.totalFreight).toFixed(2) }}</b></span>
            <span>优惠券 <b class="coupon-tip">结算页可选</b></span>
            <span>已选 <b>{{ cart.selectedQuantity ?? cart.selectedItemCount }}</b> 件</span>
          </div>
          <div class="sum-payable">
            <span class="pay-label">应付</span>
            <MmPrice :value="cart.payableAmount" size="md" />
          </div>
          <MmButton
            type="primary"
            size="lg"
            class="checkout-btn"
            :loading="busy"
            :disabled="!cart.selectedQuantity"
            @click="checkout"
          >
            去结算{{ cart.selectedQuantity ? `(${cart.selectedQuantity})` : '' }}
          </MmButton>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.cart-page {
  padding-bottom: 96px;
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.page-head .page-title {
  margin: 0;
}

.region-picker {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
}

.region-select {
  width: 120px;
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
  min-height: 280px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.state-card > * {
  width: 100%;
}

/* ---------------- 店铺分组 ---------------- */
.cart-list {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-4);
}

.cart-list.is-busy {
  opacity: 0.7;
  pointer-events: none;
  transition: opacity var(--mm-transition);
}

.shop-group {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  overflow: hidden;
}

.group-head {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  padding: var(--mm-space-3) var(--mm-space-4);
  border-bottom: 1px solid var(--mm-border);
}

.group-shop-name {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-shop-name:hover {
  color: var(--mm-color-primary);
}

.shop-icon {
  flex-shrink: 0;
}

.group-count {
  margin-left: auto;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  flex-shrink: 0;
}

/* ---------------- PC 商品行 ---------------- */
.cart-item {
  display: grid;
  grid-template-columns: auto 88px minmax(0, 1fr) 110px 132px 110px 36px;
  grid-template-areas: 'check img main price qty subtotal del';
  align-items: center;
  gap: var(--mm-space-3);
  padding: var(--mm-space-4);
  border-bottom: 1px solid var(--mm-border);
}

.cart-item:last-child {
  border-bottom: none;
}

.cart-item.invalid {
  background: var(--mm-bg-subtle);
}

.item-check { grid-area: check; display: flex; align-items: center; }
.item-img { grid-area: img; }
.item-main { grid-area: main; min-width: 0; display: flex; flex-direction: column; gap: var(--mm-space-1); }
.item-price { grid-area: price; display: flex; flex-direction: column; align-items: flex-start; gap: 2px; }
.item-qty { grid-area: qty; }
.item-subtotal { grid-area: subtotal; }
.item-del { grid-area: del; }

.item-img {
  width: 88px;
  height: 88px;
  aspect-ratio: 1 / 1;
  border-radius: var(--mm-radius-sm);
  overflow: hidden;
  background: var(--mm-bg-subtle);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 32px;
  color: var(--mm-text-3);
  cursor: pointer;
  flex-shrink: 0;
}

.item-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.item-name {
  font-size: var(--mm-font-sm);
  font-weight: 500;
  color: var(--mm-text-1);
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.item-name:hover {
  color: var(--mm-color-primary);
}

.item-spec {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.spec-default {
  color: var(--mm-text-3);
}

.virtual-chip {
  padding: 0 var(--mm-space-1);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-accent-soft);
  color: var(--mm-color-accent);
  font-size: var(--mm-font-xs);
  font-weight: 500;
}

.item-issue {
  font-size: var(--mm-font-xs);
  color: var(--mm-color-error);
  background: var(--mm-color-error-soft);
  border-radius: var(--mm-radius-sm);
  padding: 2px var(--mm-space-2);
  align-self: flex-start;
}

.price-old {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  text-decoration: line-through;
}

.item-subtotal {
  display: flex;
  align-items: baseline;
  gap: var(--mm-space-1);
}

.subtotal-label {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.item-del {
  color: var(--mm-text-3);
}

.item-del:hover {
  color: var(--mm-color-error);
}

/* ---------------- 分组小计 ---------------- */
.group-foot {
  padding: var(--mm-space-3) var(--mm-space-4);
  background: var(--mm-bg-page);
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
}

.group-summary {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: baseline;
  gap: var(--mm-space-2) var(--mm-space-4);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.group-summary b {
  color: var(--mm-text-1);
  font-weight: 600;
}

.group-summary b.free {
  color: var(--mm-color-success);
}

.group-summary b.warn {
  color: var(--mm-color-warning);
}

.group-total b {
  color: var(--mm-color-price);
  font-size: var(--mm-font-sm);
}

.freight-warn {
  text-align: right;
  font-size: var(--mm-font-xs);
  color: var(--mm-color-warning);
}

.coupon-hint {
  text-align: right;
  font-size: var(--mm-font-xs);
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  border-radius: var(--mm-radius-sm);
  padding: 4px 8px;
  margin-top: 6px;
}

.coupon-hint b {
  color: var(--mm-color-price);
}

.coupon-hint a {
  color: var(--mm-color-primary);
  font-weight: 600;
  margin-left: 4px;
  text-decoration: none;
}

.sum-title {
  font-weight: 600;
  color: var(--mm-text-1);
}

.sum-details .coupon-tip {
  color: var(--mm-text-3);
  font-weight: 400;
}

/* ---------------- 结算栏 ---------------- */
.checkout-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 80;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-4);
  padding: var(--mm-space-3) var(--mm-space-5);
  background: var(--mm-bg-card);
  border-top: 1px solid var(--mm-border);
  box-shadow: 0 -4px 16px rgba(31, 31, 31, 0.06);
}

.bar-left,
.bar-right {
  display: flex;
  align-items: center;
  gap: var(--mm-space-4);
}

.bar-left {
  gap: var(--mm-space-3);
}

.bar-del {
  border: none;
  background: transparent;
  color: var(--mm-color-error);
  font-size: var(--mm-font-sm);
  cursor: pointer;
  padding: var(--mm-space-2) var(--mm-space-1);
}

.bar-del:disabled {
  color: var(--mm-text-3);
  cursor: not-allowed;
}

.bar-region {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.sum-details {
  display: flex;
  align-items: baseline;
  gap: var(--mm-space-4);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.sum-details b {
  color: var(--mm-text-1);
}

.sum-details b.free {
  color: var(--mm-color-success);
}

.sum-payable {
  display: inline-flex;
  align-items: baseline;
  gap: var(--mm-space-1);
}

.pay-label {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.checkout-btn {
  min-width: 140px;
  border-radius: var(--mm-radius-pill) !important;
  background: var(--mm-gradient-hot) !important;
  border-color: transparent !important;
  color: var(--mm-text-inverse) !important;
  box-shadow: 0 6px 16px rgba(var(--mm-color-primary-rgb), 0.28);
}

.checkout-btn:hover {
  filter: brightness(1.04);
}

/* ---------------- 手机端 ---------------- */
@media (max-width: 767px) {
  .cart-page {
    padding-bottom: calc(var(--mm-tabbar-h) + 76px + env(safe-area-inset-bottom));
  }

  .page-head {
    margin-bottom: var(--mm-space-3);
  }

  .region-picker {
    width: 100%;
  }

  .cart-list {
    gap: var(--mm-space-3);
  }

  .group-head {
    padding: var(--mm-space-3);
  }

  .cart-item {
    grid-template-columns: auto 80px minmax(0, 1fr) auto;
    grid-template-areas:
      'check img main del'
      'check img price price'
      'check img qty subtotal';
    gap: var(--mm-space-2) var(--mm-space-2);
    padding: var(--mm-space-3);
    align-items: start;
  }

  .item-check {
    padding-top: var(--mm-space-2);
  }

  .item-img {
    width: 80px;
    height: 80px;
  }

  .item-del {
    align-self: start;
    padding: 0;
    min-height: var(--mm-control-h-sm);
    min-width: var(--mm-control-h-sm);
  }

  .item-price {
    flex-direction: row;
    align-items: baseline;
    gap: var(--mm-space-2);
    margin-top: var(--mm-space-1);
  }

  .item-qty {
    display: flex;
    align-items: center;
  }

  .item-subtotal {
    justify-content: flex-end;
    align-self: center;
  }

  .group-foot {
    padding: var(--mm-space-3);
  }

  .group-summary {
    justify-content: flex-start;
    gap: var(--mm-space-1) var(--mm-space-3);
  }

  .freight-warn {
    text-align: left;
  }

  .checkout-bar {
    bottom: calc(var(--mm-tabbar-h) + env(safe-area-inset-bottom));
    padding: var(--mm-space-2) var(--mm-space-3);
    gap: var(--mm-space-2);
  }

  .bar-left {
    gap: var(--mm-space-2);
  }

  .bar-del {
    font-size: var(--mm-font-xs);
    padding: var(--mm-space-1);
  }

  .bar-right {
    gap: var(--mm-space-3);
    margin-left: auto;
  }

  .sum-payable {
    flex-direction: column;
    align-items: flex-end;
    gap: 0;
    line-height: 1.2;
  }

  .checkout-btn {
    min-width: 96px;
    padding: 0 var(--mm-space-4);
  }
}

.cart-empty-wrap .state-card { margin-bottom: 22px; }
.cart-recommend .section-head { display: flex; align-items: center; justify-content: space-between; margin: 0 0 12px; }
.cart-recommend .section-head h2 { margin: 0; font-size: 18px; }
.cart-recommend .more-link { font-size: 13px; color: var(--mm-text-3); }

</style>

<style scoped>
:deep(.el-input-number__decrease:not(.is-disabled)),
:deep(.el-input-number__increase:not(.is-disabled)) {
  color: var(--mm-text-1);
  background: var(--mm-bg-subtle);
}
</style>
