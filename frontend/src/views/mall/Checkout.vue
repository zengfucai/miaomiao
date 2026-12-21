<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Location, ArrowLeft, Lock } from '@element-plus/icons-vue'
import { orderApi, addressApi } from '../../api'
import { useCartStore } from '../../stores/cart'
import AddressFormDialog from '../../components/AddressFormDialog.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmError from '../../components/ui/MmError.vue'

const route = useRoute()
const router = useRouter()
const cartStore = useCartStore()

const initialLoading = ref(true)
const error = ref(false)
const previewLoading = ref(false)
const submitting = ref(false)
const addresses = ref([])
const selectedAddressId = ref(null)
const preview = ref(null)
const buyerRemark = ref('')
const dialogVisible = ref(false)

const itemIds = computed(() => {
  const raw = route.query.itemIds
  if (!raw) return []
  return String(raw).split(',').map((s) => Number(s)).filter((n) => Number.isFinite(n) && n > 0)
})

const shops = computed(() => preview.value?.shops || [])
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
    const payload = {}
    if (itemIds.value.length) payload.itemIds = itemIds.value
    if (selectedAddressId.value) payload.addressId = selectedAddressId.value
    preview.value = await orderApi.preview(payload)
  } catch (e) {
    if (!preview.value) error.value = true
  } finally {
    previewLoading.value = false
  }
}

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
  }
}

async function submitOrder () {
  if (!selectedAddress.value) {
    ElMessage.warning('请先选择或新增收货地址')
    return
  }
  if (!shops.value.length) {
    ElMessage.warning('没有可结算的商品')
    return
  }
  submitting.value = true
  try {
    const payload = {
      addressId: selectedAddressId.value,
      buyerRemark: buyerRemark.value.trim() || undefined
    }
    if (itemIds.value.length) payload.itemIds = itemIds.value
    const order = await orderApi.create(payload)
    cartStore.refreshCount()
    ElMessage.success('订单提交成功，请在 30 分钟内完成支付')
    router.replace(`/orders/${order.id}`)
  } finally {
    submitting.value = false
  }
}

onMounted(init)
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

    <div v-else-if="error && !preview" class="mm-card state-card">
      <MmError title="结算信息加载失败了" description="网络好像开小差了，点一下重新加载" :loading="initialLoading" @retry="init" />
    </div>

    <div v-else class="checkout-grid" v-loading="previewLoading">
      <div class="checkout-main">
        <!-- 收货地址 -->
        <div class="mm-card section-card">
          <div class="section-head">
            <h2>📍 收货地址</h2>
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
            <h2>🛍️ 商品清单</h2>
            <span class="mm-muted">共 {{ preview?.itemCount || 0 }} 种商品、{{ preview?.totalQuantity || 0 }} 件，将按店铺拆分为 {{ preview?.shopCount || 0 }} 个子订单</span>
          </div>

          <div v-for="shop in shops" :key="shop.shopId" class="shop-block">
            <div class="shop-head">
              <span class="shop-name">🏪 {{ shop.shopName }}</span>
              <span class="mm-muted">小计 ¥{{ Number(shop.payableAmount).toFixed(2) }}（含运费 ¥{{ Number(shop.freightAmount).toFixed(2) }}）</span>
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
              <span>
                运费
                <b :class="{ free: Number(shop.freightAmount) === 0 }">
                  {{ Number(shop.freightAmount) === 0 ? '包邮' : '¥' + Number(shop.freightAmount).toFixed(2) }}
                </b>
              </span>
            </div>
          </div>
        </div>
      </div>

      <!-- 结算摘要 -->
      <aside class="checkout-side">
        <div class="mm-card summary-card">
          <h2 class="summary-title">订单摘要</h2>
          <div class="summary-address" v-if="selectedAddress">
            <div class="sa-name">{{ selectedAddress.receiverName }} {{ selectedAddress.phone }}</div>
            <div class="sa-text">{{ selectedAddress.province }} {{ selectedAddress.city }} {{ selectedAddress.district }} {{ selectedAddress.detail }}</div>
          </div>
          <div class="summary-address placeholder" v-else>请选择收货地址</div>

          <div class="amount-row">
            <span>商品总额</span>
            <span>¥{{ Number(preview?.totalGoodsAmount || 0).toFixed(2) }}</span>
          </div>
          <div class="amount-row">
            <span>运费总额</span>
            <span>{{ Number(preview?.totalFreightAmount || 0) === 0 ? '¥0.00（包邮）' : '¥' + Number(preview?.totalFreightAmount || 0).toFixed(2) }}</span>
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

          <el-button
            type="primary"
            size="large"
            round
            class="submit-btn"
            :loading="submitting"
            :disabled="!shops.length || !selectedAddress"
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
  </div>
</template>

<style scoped>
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
  color: var(--mm-text-secondary);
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
  background: var(--mm-border);
  color: var(--mm-bg-card);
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
  border-radius: 10px;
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
  border-radius: 10px;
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