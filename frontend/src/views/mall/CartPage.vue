<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Location } from '@element-plus/icons-vue'
import { cartApi } from '../../api'
import { useCartStore } from '../../stores/cart'

const router = useRouter()
const cartStore = useCartStore()

const initialLoading = ref(true)
const busy = ref(false)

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

function applyCart (data) {
  cartStore.cart = data
  cartStore.count = (data.shops || []).reduce(
    (sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0
  )
}

async function loadCart (regionCode) {
  try {
    const data = await cartStore.fetchCart(regionCode)
    cartStore.count = (data.shops || []).reduce(
      (sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0
    )
  } catch (e) {
    // 拦截器已提示
  } finally {
    initialLoading.value = false
  }
}

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function run (fn) {
  if (busy.value) return
  busy.value = true
  try {
    const data = await fn()
    if (data) applyCart(data)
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
      // 数量不合法（如超出库存），回滚显示
      await loadCart()
      return null
    }
  })
}

function removeItem (item) {
  ElMessageBox.confirm(`确定从购物车移除“${item.spuName}”吗？`, '移除商品', { type: 'warning' })
    .then(() => run(() => cartApi.remove(item.id)))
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
  const cnt = cart.value?.selectedItemCount || 0
  if (!cnt) {
    ElMessage.info('请先勾选要删除的商品')
    return
  }
  ElMessageBox.confirm(`确定删除已勾选的 ${cnt} 件商品吗？`, '删除已选', { type: 'warning' })
    .then(() => run(() => cartApi.removeChecked()))
    .catch(() => {})
}

function changeRegion (code) {
  loadCart(code)
}

function checkout () {
  if (!cart.value?.selectedItemCount) {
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

onMounted(() => loadCart())
</script>

<template>
  <div class="mm-page cart-page">
    <div class="page-head">
      <h1 class="page-title">🛒 我的购物车</h1>
      <div class="region-picker" v-if="shops.length">
        <el-icon><Location /></el-icon>
        <span class="mm-muted">运费估算地区：</span>
        <el-select :model-value="cartStore.regionCode" size="small" style="width: 128px" @change="changeRegion">
          <el-option v-for="r in regions" :key="r.code" :label="r.label" :value="r.code" />
        </el-select>
      </div>
    </div>

    <template v-if="initialLoading">
      <div class="mm-card" style="min-height: 240px" v-loading="true"></div>
    </template>

    <template v-else-if="!shops.length">
      <div class="mm-card empty-cart">
        <div class="empty-emoji">🛒</div>
        <div class="empty-title">购物车还是空的</div>
        <div class="mm-muted">去挑几件喜欢的商品吧，支持多店铺商品一起管理</div>
        <el-button type="primary" size="large" round class="empty-btn" @click="router.push('/products')">
          去逛逛
        </el-button>
      </div>
    </template>

    <template v-else>
      <div v-loading="busy">
        <div v-for="shop in shops" :key="shop.shopId" class="mm-card shop-group">
          <div class="group-head">
            <el-checkbox
              :model-value="shopCheckState(shop) === true"
              :indeterminate="shopCheckState(shop) === 'indeterminate'"
              :disabled="!shop.items.some((i) => i.valid)"
              @change="(val) => toggleShop(shop, val)"
            />
            <router-link :to="`/shops/${shop.shopId}`" class="group-shop-name">
              🏪 {{ shop.shopName }}
            </router-link>
            <span class="group-count">{{ shop.items.length }} 件商品</span>
          </div>

          <div class="cart-items">
            <div v-for="item in shop.items" :key="item.id" class="cart-item" :class="{ invalid: !item.valid }">
              <el-checkbox
                :model-value="item.checked"
                :disabled="!item.valid"
                @change="(val) => toggleItem(item, val)"
              />
              <div class="item-img" @click="router.push(`/products/${item.spuId}`)">
                <img v-if="item.image" :src="resolveFileUrl(item.image)" :alt="item.spuName" />
                <span v-else>🐱</span>
              </div>
              <div class="item-main">
                <router-link :to="`/products/${item.spuId}`" class="item-name">{{ item.spuName }}</router-link>
                <div class="item-spec">
                  <span v-if="specText(item.spec)">{{ specText(item.spec) }}</span>
                  <span v-else class="mm-muted">默认规格</span>
                  <span v-if="item.productType === 'VIRTUAL'" class="virtual-chip">虚拟{{ item.cardKey ? ' · 卡密' : '' }}</span>
                </div>
                <div v-if="item.issue" class="item-issue">⚠️ {{ item.issue }}</div>
              </div>
              <div class="item-price">
                <span class="price-now">¥{{ Number(item.price).toFixed(2) }}</span>
                <span v-if="item.originalPrice && Number(item.originalPrice) > Number(item.price)" class="price-old">
                  ¥{{ Number(item.originalPrice).toFixed(2) }}
                </span>
              </div>
              <div class="item-qty">
                <el-input-number
                  :model-value="item.quantity"
                  :min="1"
                  :max="Math.max(item.available, 1)"
                  :disabled="!item.valid"
                  size="small"
                  @change="(val) => changeQuantity(item, val)"
                />
              </div>
              <div class="item-subtotal">¥{{ Number(item.subtotal).toFixed(2) }}</div>
              <el-button text class="item-del" :icon="Delete" title="删除" @click="removeItem(item)" />
            </div>
          </div>

          <div class="group-foot">
            <div class="group-summary">
              <span>已选 {{ shop.selectedCount }} 件</span>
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
            <div class="freight-warn" v-if="shop.freightWarning">⚠️ {{ shop.freightWarning }}，下单前请确认运费模板</div>
          </div>
        </div>
      </div>

      <!-- 底部结算栏 -->
      <div class="checkout-bar">
        <div class="bar-left">
          <el-checkbox :model-value="cart.allChecked" @change="toggleAll">全选</el-checkbox>
          <el-button text type="danger" :disabled="!cart.selectedItemCount" @click="removeChecked">
            删除已选
          </el-button>
          <span class="mm-muted bar-region">运费按「{{ regions.find((r) => r.code === (cartStore.regionCode || ''))?.label || '默认地区' }}」估算</span>
        </div>
        <div class="bar-right">
          <div class="sum-item">已选 <b>{{ cart.selectedItemCount }}</b> 件</div>
          <div class="sum-item">货款 <b>¥{{ Number(cart.totalGoodsAmount).toFixed(2) }}</b></div>
          <div class="sum-item">
            运费
            <b :class="{ free: Number(cart.totalFreight) === 0 }">
              {{ Number(cart.totalFreight) === 0 ? '包邮' : '¥' + Number(cart.totalFreight).toFixed(2) }}
            </b>
          </div>
          <div class="sum-payable">
            应付：<span>¥{{ Number(cart.payableAmount).toFixed(2) }}</span>
          </div>
          <el-button
            type="primary"
            size="large"
            round
            class="checkout-btn"
            :disabled="!cart.selectedItemCount"
            @click="checkout"
          >
            去结算
          </el-button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.cart-page {
  padding-top: 20px;
  padding-bottom: 110px;
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.page-title {
  margin: 0;
  font-size: 24px;
  font-weight: 700;
}

.region-picker {
  display: flex;
  align-items: center;
  gap: 8px;
}

.empty-cart {
  text-align: center;
  padding: 60px 20px;
}

.empty-emoji {
  font-size: 58px;
  margin-bottom: 10px;
}

.empty-title {
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 8px;
}

.empty-btn {
  margin-top: 18px;
  padding-left: 36px;
  padding-right: 36px;
}

.shop-group {
  padding: 0;
  overflow: hidden;
}

.shop-group + .shop-group {
  margin-top: 16px;
}

.group-head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 18px;
  background: #fafbfc;
  border-bottom: 1px solid var(--mm-border);
}

.group-shop-name {
  font-weight: 600;
  font-size: 15px;
}

.group-shop-name:hover {
  color: var(--mm-primary);
}

.group-count {
  margin-left: auto;
  font-size: 12px;
  color: var(--mm-text-secondary);
}

.cart-items {
  padding: 0 18px;
}

.cart-item {
  display: grid;
  grid-template-columns: 28px 76px minmax(0, 1fr) 110px 120px 100px 36px;
  align-items: center;
  gap: 12px;
  padding: 16px 0;
  border-bottom: 1px solid var(--mm-border);
}

.cart-item:last-child {
  border-bottom: none;
}

.cart-item.invalid {
  opacity: 0.72;
  background: #fff9f9;
}

.item-img {
  width: 76px;
  height: 76px;
  border-radius: 10px;
  overflow: hidden;
  background: linear-gradient(135deg, #fff3ed, #ffe6dc);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 32px;
  cursor: pointer;
}

.item-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.item-main {
  min-width: 0;
}

.item-name {
  display: block;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.5;
  margin-bottom: 6px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.item-name:hover {
  color: var(--mm-primary);
}

.item-spec {
  font-size: 12px;
  color: var(--mm-text-secondary);
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.virtual-chip {
  background: #eef4ff;
  color: #3b6fd8;
  border-radius: 999px;
  padding: 1px 7px;
  font-size: 11px;
}

.item-issue {
  margin-top: 6px;
  font-size: 12px;
  color: #e65252;
}

.item-price {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.price-now {
  font-weight: 600;
  font-size: 15px;
}

.price-old {
  font-size: 12px;
  color: var(--mm-text-secondary);
  text-decoration: line-through;
}

.item-subtotal {
  font-weight: 700;
  color: var(--mm-primary);
  font-size: 16px;
  text-align: right;
}

.item-del {
  color: #9aa0a6;
}

.item-del:hover {
  color: #e65252;
}

.group-foot {
  border-top: 1px solid var(--mm-border);
  padding: 12px 18px;
  background: #fffcf9;
}

.group-summary {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 18px;
  font-size: 13px;
  color: var(--mm-text-secondary);
}

.group-summary b {
  color: var(--mm-text);
  font-size: 15px;
}

.group-summary b.free {
  color: #16a34a;
}

.group-summary b.warn {
  color: #e6a23c;
}

.group-total b {
  color: var(--mm-primary);
  font-size: 17px;
}

.freight-warn {
  text-align: right;
  font-size: 12px;
  color: #e6a23c;
  margin-top: 6px;
}

.checkout-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 30;
  background: rgba(255, 255, 255, 0.97);
  backdrop-filter: blur(8px);
  border-top: 1px solid var(--mm-border);
  box-shadow: 0 -6px 20px rgba(31, 35, 41, 0.08);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 24px;
}

.bar-left {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.bar-right {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.sum-item {
  font-size: 13px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
}

.sum-item b {
  color: var(--mm-text);
  font-size: 14px;
}

.sum-item b.free {
  color: #16a34a;
}

.sum-payable {
  font-size: 14px;
  color: var(--mm-text);
  white-space: nowrap;
}

.sum-payable span {
  color: var(--mm-primary);
  font-size: 24px;
  font-weight: 800;
}

.checkout-btn {
  padding-left: 34px;
  padding-right: 34px;
  height: 44px;
  font-size: 16px;
  font-weight: 600;
}

@media (max-width: 1000px) {
  .cart-item {
    grid-template-columns: 24px 64px minmax(0, 1fr) 90px;
    grid-template-areas:
      'check img main del'
      'check img price subtotal'
      'check img qty subtotal';
    row-gap: 6px;
  }

  .cart-item > :nth-child(1) { grid-area: check; align-self: center; }
  .item-img { grid-area: img; width: 64px; height: 64px; align-self: start; }
  .item-main { grid-area: main; }
  .item-price { grid-area: price; flex-direction: row; align-items: baseline; gap: 6px; }
  .item-qty { grid-area: qty; }
  .item-subtotal { grid-area: subtotal; align-self: center; }
  .item-del { grid-area: del; justify-self: end; }

  .checkout-bar {
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
    padding: 10px 14px;
  }

  .bar-left {
    justify-content: space-between;
  }

  .bar-region {
    display: none;
  }

  .bar-right {
    justify-content: space-between;
    gap: 8px 12px;
  }

  .sum-payable span {
    font-size: 20px;
  }

  .checkout-btn {
    flex: 1;
    min-width: 110px;
    height: 40px;
    padding-left: 16px;
    padding-right: 16px;
  }

  .cart-page {
    padding-bottom: 160px;
  }
}

@media (max-width: 768px) {
  .cart-page {
    padding-bottom: 230px;
  }

  .checkout-bar {
    bottom: calc(61px + env(safe-area-inset-bottom));
    z-index: 45;
    border-radius: 16px 16px 0 0;
  }
}

@media (max-width: 600px) {
  .cart-page {
    padding-top: 12px;
    padding-bottom: 250px;
  }

  .page-title {
    font-size: 20px;
  }

  .region-picker {
    width: 100%;
    flex-wrap: wrap;
    font-size: 12px;
  }

  .cart-items {
    padding: 0 12px;
  }

  .group-head,
  .group-foot {
    padding-left: 12px;
    padding-right: 12px;
  }

  .group-summary {
    gap: 8px 10px;
    justify-content: flex-start;
  }

  .cart-item {
    grid-template-columns: 22px 56px minmax(0, 1fr) 84px;
    gap: 6px 8px;
  }

  .item-img {
    width: 56px;
    height: 56px;
    font-size: 26px;
  }

  .item-main {
    align-self: start;
  }

  .item-name {
    font-size: 13px;
    -webkit-line-clamp: 2;
  }

  .item-price {
    flex-direction: column;
    align-items: flex-start;
    gap: 0;
  }

  .price-now {
    font-size: 14px;
  }

  .item-subtotal {
    font-size: 15px;
  }

  .item-qty :deep(.el-input-number) {
    width: 100%;
    min-width: 0;
  }

  .item-qty :deep(.el-input-number .el-input__wrapper) {
    padding-left: 28px;
    padding-right: 28px;
  }

  .checkout-bar {
    bottom: calc(61px + env(safe-area-inset-bottom));
    z-index: 45;
    padding: 8px 12px;
    gap: 4px;
    border-radius: 16px 16px 0 0;
  }

  .bar-left {
    gap: 6px;
  }

  .bar-left :deep(.el-button) {
    padding: 4px 6px;
  }

  .bar-right {
    gap: 4px 10px;
  }

  .sum-item {
    font-size: 12px;
  }

  .sum-payable {
    font-size: 12px;
  }

  .sum-payable span {
    font-size: 19px;
  }

  .checkout-btn {
    height: 38px;
    min-width: 96px;
    font-size: 14px;
  }
}
</style>