<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, ShoppingCart, Van } from '@element-plus/icons-vue'
import { mallApi, freightApi, cartApi, chatApi } from '../../api'
import { useUserStore } from '../../stores/user'
import { useCartStore } from '../../stores/cart'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const cartStore = useCartStore()

async function contactShop () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再联系客服')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (!shop.value?.id) return
  try {
    const c = await chatApi.shopContact(shop.value.id)
    router.push({ path: '/chat', query: { peerId: c.userId, name: c.nickname, shopId: shop.value.id } })
  } catch (e) { ElMessage.error(e.message || '暂时无法联系客服') }
}

const loading = ref(true)
const notFound = ref(false)
const detail = ref(null)
const selected = reactive({})
const quantity = ref(1)
const adding = ref(false)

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
const regionCode = ref('')
const freightResult = ref(null)
const freightLoading = ref(false)

const spu = computed(() => detail.value?.spu || {})
const skus = computed(() => detail.value?.skus || [])
const specDefs = computed(() => {
  const defs = detail.value?.specDefs
  if (Array.isArray(defs)) return defs
  if (typeof defs === 'string' && defs) {
    try { return JSON.parse(defs) } catch (e) { return [] }
  }
  return []
})
const images = computed(() => {
  const arr = []
  if (spu.value.mainImage) arr.push(spu.value.mainImage)
  const extra = detail.value?.images
  if (Array.isArray(extra)) {
    for (const u of extra) if (u && !arr.includes(u)) arr.push(u)
  }
  return arr
})
const activeImage = ref('')
const shop = computed(() => detail.value?.shop || {})
const freightTemplate = computed(() => detail.value?.freightTemplate || null)
const isVirtual = computed(() => spu.value.productType === 'VIRTUAL')

const matchedSku = computed(() => {
  if (!skus.value.length) return null
  if (!specDefs.value.length) return skus.value[0]
  const complete = specDefs.value.every((d) => selected[d.name] !== undefined)
  if (!complete) return null
  return skus.value.find((s) => specDefs.value.every((d) => String(s.spec?.[d.name]) === String(selected[d.name]))) || null
})

function optionDisabled (def, value) {
  return !skus.value.some((sku) => {
    const otherMatch = specDefs.value.every((d) => {
      if (d.name === def.name) return true
      const sel = selected[d.name]
      return sel === undefined || String(sku.spec?.[d.name]) === String(sel)
    })
    return otherMatch && String(sku.spec?.[def.name]) === String(value)
  })
}

function chooseSpec (def, value) {
  selected[def.name] = value
  quantity.value = 1
  // 若当前选择没有对应 SKU 或库存为 0，尝试自动补齐其他规格
  if (!matchedSku.value) {
    const candidate = skus.value.find((sku) =>
      String(sku.spec?.[def.name]) === String(value) &&
      sku.available > 0 &&
      specDefs.value.every((d) => d.name === def.name || sku.spec?.[d.name] !== undefined)
    )
    if (candidate) {
      for (const d of specDefs.value) {
        selected[d.name] = candidate.spec[d.name]
      }
    }
  }
  if (matchedSku.value && quantity.value > matchedSku.value.available) {
    quantity.value = Math.max(1, Math.min(quantity.value, matchedSku.value.available))
  }
}

const priceText = computed(() => {
  if (matchedSku.value) return `¥${Number(matchedSku.value.price).toFixed(2)}`
  if (!skus.value.length) return '暂无报价'
  const prices = skus.value.map((s) => Number(s.price))
  const min = Math.min(...prices)
  const max = Math.max(...prices)
  return min === max ? `¥${min.toFixed(2)}` : `¥${min.toFixed(2)} ~ ¥${max.toFixed(2)}`
})

const originalPrice = computed(() => matchedSku.value?.originalPrice)

const currentStock = computed(() => {
  if (!matchedSku.value) return null
  return matchedSku.value.available
})

const selectedSpecText = computed(() => {
  return specDefs.value
    .filter((d) => selected[d.name] !== undefined)
    .map((d) => `${d.name}：${selected[d.name]}`)
    .join('，')
})

const canAdd = computed(() => {
  return matchedSku.value && matchedSku.value.available > 0 && quantity.value >= 1 && quantity.value <= matchedSku.value.available
})

function initSelection () {
  for (const key of Object.keys(selected)) delete selected[key]
  const firstValid = skus.value.find((s) => s.available > 0) || skus.value[0]
  if (firstValid && specDefs.value.length) {
    for (const d of specDefs.value) {
      if (firstValid.spec?.[d.name] !== undefined) selected[d.name] = firstValid.spec[d.name]
    }
  }
  quantity.value = 1
  activeImage.value = images.value[0] || ''
}

async function loadFreight () {
  freightResult.value = null
  if (!detail.value || isVirtual.value || !freightTemplate.value || !matchedSku.value) return
  freightLoading.value = true
  try {
    const goodsAmount = (Number(matchedSku.value.price) * quantity.value).toFixed(2)
    const weight = (spu.value.weightGrams || 0) * quantity.value
    const data = await freightApi.calculate({
      templateId: freightTemplate.value.id,
      regionCode: regionCode.value,
      pieces: quantity.value,
      weightGrams: weight,
      goodsAmount
    })
    freightResult.value = data
  } catch (e) {
    freightResult.value = null
  } finally {
    freightLoading.value = false
  }
}

watch([matchedSku, quantity, regionCode], () => {
  loadFreight()
})

async function load () {
  loading.value = true
  notFound.value = false
  try {
    detail.value = await mallApi.product(route.params.id)
    initSelection()
    loadFreight()
  } catch (e) {
    notFound.value = true
  } finally {
    loading.value = false
  }
}

async function handleAddCart () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再加入购物车')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (!matchedSku.value) {
    ElMessage.warning('请先选择完整的商品规格')
    return
  }
  if (matchedSku.value.available <= 0) {
    ElMessage.warning('该规格暂时无货')
    return
  }
  adding.value = true
  try {
    const data = await cartApi.add(matchedSku.value.id, quantity.value)
    cartStore.cart = data
    cartStore.count = (data.shops || []).reduce(
      (sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0
    )
    ElMessage.success('已加入购物车')
  } finally {
    adding.value = false
  }
}

function guessTemplateType () {
  if (!freightTemplate.value) return ''
  return freightTemplate.value.chargeType === 'WEIGHT' ? '按重量计费' : '按件数计费'
}

watch(() => route.params.id, () => {
  if (route.name === 'productDetail') load()
})

onMounted(load)
</script>

<template>
  <div class="mm-page detail-page">
    <div class="back-row">
      <el-button text @click="router.back()">
        <el-icon><ArrowLeft /></el-icon> 返回
      </el-button>
      <el-breadcrumb separator="/">
        <el-breadcrumb-item :to="{ path: '/' }">首页</el-breadcrumb-item>
        <el-breadcrumb-item :to="{ path: '/products' }">全部商品</el-breadcrumb-item>
        <el-breadcrumb-item v-if="spu.categoryId" :to="{ path: '/products', query: { categoryId: spu.categoryId } }">
          {{ spu.categoryName || '分类' }}
        </el-breadcrumb-item>
        <el-breadcrumb-item>{{ spu.name || '商品详情' }}</el-breadcrumb-item>
      </el-breadcrumb>
    </div>

    <div v-if="loading" class="mm-card loading-card" v-loading="true" style="min-height: 320px"></div>

    <div v-else-if="notFound" class="mm-card mm-empty not-found">
      <div class="nf-emoji">😿</div>
      <div class="nf-title">商品不存在或已下架</div>
      <el-button type="primary" round @click="router.push('/products')">去逛逛其他商品</el-button>
    </div>

    <template v-else>
      <div class="mm-card detail-main">
        <!-- 图片区 -->
        <div class="gallery">
          <div class="gallery-main">
            <img v-if="activeImage" :src="resolveFileUrl(activeImage)" :alt="spu.name" />
            <div v-else class="gallery-placeholder">🐱</div>
            <span v-if="isVirtual" class="virtual-badge">虚拟商品 · 自动发货</span>
          </div>
          <div class="thumbs" v-if="images.length > 1">
            <div
              v-for="(img, idx) in images"
              :key="idx"
              class="thumb"
              :class="{ active: activeImage === img }"
              @click="activeImage = img"
            >
              <img :src="resolveFileUrl(img)" alt="" />
            </div>
          </div>
        </div>

        <!-- 信息区 -->
        <div class="info">
          <h1 class="p-name">{{ spu.name }}</h1>
          <div class="p-sub" v-if="spu.subtitle">{{ spu.subtitle }}</div>

          <div class="price-panel">
            <div class="price-line">
              <span class="price-label">价格</span>
              <span class="price-now">{{ priceText }}</span>
              <span class="price-origin" v-if="originalPrice && Number(originalPrice) > Number(matchedSku?.price)">
                ¥{{ Number(originalPrice).toFixed(2) }}
              </span>
            </div>
            <div class="meta-line">
              <span>已售 {{ spu.salesCount || 0 }} 件</span>
              <span class="dot">·</span>
              <span v-if="isVirtual">虚拟发货 · {{ detail?.cardKey ? '卡密发货' : '系统发货' }}</span>
              <span v-else>实体商品 · 快递配送</span>
              <span class="dot">·</span>
              <span>库存：{{ currentStock == null ? '请选择规格' : currentStock + ' 件' }}</span>
            </div>
          </div>

          <!-- 规格选择 -->
          <div class="spec-block" v-if="specDefs.length">
            <div v-for="def in specDefs" :key="def.name" class="spec-row">
              <div class="spec-label">{{ def.name }}</div>
              <div class="spec-options">
                <button
                  v-for="val in def.values"
                  :key="val"
                  type="button"
                  class="spec-option"
                  :class="{ active: String(selected[def.name]) === String(val), disabled: optionDisabled(def, val) }"
                  :disabled="optionDisabled(def, val)"
                  @click="chooseSpec(def, val)"
                >{{ val }}</button>
              </div>
            </div>
          </div>

          <!-- 数量 -->
          <div class="qty-row">
            <div class="spec-label">数量</div>
            <div class="qty-control">
              <el-input-number
                v-model="quantity"
                :min="1"
                :max="Math.max(currentStock || 1, 1)"
                :disabled="!currentStock"
                size="default"
              />
              <span class="qty-hint" v-if="currentStock">最多可买 {{ currentStock }} 件</span>
              <span class="qty-hint sold-out" v-else-if="currentStock === 0">该规格暂时售罄</span>
            </div>
          </div>

          <!-- 操作 -->
          <div class="actions">
            <el-button
              type="primary"
              size="large"
              round
              :loading="adding"
              :disabled="!canAdd"
              @click="handleAddCart"
            >
              <el-icon class="btn-icon"><ShoppingCart /></el-icon>
              加入购物车
            </el-button>
            <el-button
              size="large"
              round
              plain
              :disabled="!detail || !skus.length"
              @click="router.push('/cart')"
            >
              去购物车
            </el-button>
            <el-button
              size="large"
              round
              plain
              :disabled="!shop.id"
              @click="contactShop"
            >
              联系客服
            </el-button>
          </div>
          <div class="action-tip">
            <template v-if="!userStore.isLogin">登录后即可加入购物车，购物车会在多个设备间同步。</template>
            <template v-else>下单与支付功能将在阶段 4 上线，现在可先将心仪商品加入购物车。</template>
          </div>

          <!-- 运费试算 -->
          <div class="freight-box" v-if="!isVirtual && freightTemplate">
            <div class="freight-head">
              <span class="freight-title"><el-icon><Van /></el-icon> 运费说明 · {{ freightTemplate.name }}</span>
              <span class="freight-type">{{ guessTemplateType() }}</span>
            </div>
            <div class="freight-rules">
              <span v-if="freightTemplate.freeEnabled">满 ¥{{ Number(freightTemplate.freeAmount).toFixed(2) }} 包邮</span>
              <span v-for="(r, idx) in freightTemplate.rules" :key="idx" class="rule-chip">
                {{ r.regionCodes === 'ALL' ? '默认地区' : r.regionCodes }}：首{{ freightTemplate.chargeType === 'WEIGHT' ? (r.firstUnit >= 1000 ? (r.firstUnit / 1000) + 'kg' : r.firstUnit + 'g') : r.firstUnit + '件' }} ¥{{ Number(r.firstPrice).toFixed(2) }}，
                续{{ freightTemplate.chargeType === 'WEIGHT' ? (r.additionalUnit >= 1000 ? (r.additionalUnit / 1000) + 'kg' : r.additionalUnit + 'g') : r.additionalUnit + '件' }} ¥{{ Number(r.additionalPrice).toFixed(2) }}
              </span>
            </div>
            <div class="freight-calc">
              <span class="fc-label">运费试算：</span>
              <el-select v-model="regionCode" size="small" style="width: 130px">
                <el-option v-for="r in regions" :key="r.code" :label="r.label" :value="r.code" />
              </el-select>
              <span class="fc-result" v-loading="freightLoading">
                <template v-if="freightResult">
                  预计运费 <b :class="{ free: Number(freightResult.freight) === 0 }">
                    {{ Number(freightResult.freight) === 0 ? '包邮' : '¥' + Number(freightResult.freight).toFixed(2) }}
                  </b>
                </template>
                <template v-else>请选择规格后试算</template>
              </span>
            </div>
          </div>
          <div class="freight-box virtual-tip" v-if="isVirtual">
            <div class="freight-head">
              <span class="freight-title">🎫 虚拟商品说明</span>
            </div>
            <div class="virtual-desc">
              无需物流发货，{{ spu.autoDelivery ? '支付后将自动发放卡密/权益' : '支付后由商家手动发货' }}，请确保下单信息准确。
            </div>
          </div>
        </div>
      </div>

      <div class="detail-bottom">
        <!-- 描述 -->
        <div class="mm-card desc-card">
          <div class="block-title">商品详情</div>
          <div class="desc-content" v-if="spu.description">{{ spu.description }}</div>
          <div class="mm-empty" v-else>商家暂未填写详细描述</div>
          <div class="desc-images" v-if="images.length > 1">
            <img v-for="(img, idx) in images.slice(1)" :key="idx" :src="resolveFileUrl(img)" alt="" />
          </div>
        </div>

        <!-- 店铺卡片 -->
        <div class="mm-card shop-side-card" v-if="shop.id">
          <div class="shop-head">
            <div class="shop-logo">
              <img v-if="shop.logoUrl" :src="resolveFileUrl(shop.logoUrl)" :alt="shop.shopName" />
              <span v-else>🏪</span>
            </div>
            <div>
              <div class="shop-name">
                {{ shop.shopName }}
                <span v-if="shop.shopType === 'SELF'" class="self-tag">自营</span>
              </div>
              <div class="mm-muted">{{ shop.shopType === 'SELF' ? '平台官方店铺' : '第三方商家店铺' }}</div>
            </div>
          </div>
          <div class="shop-announce" v-if="shop.announcement">📢 {{ shop.announcement }}</div>
          <div class="shop-desc" v-if="shop.description">{{ shop.description }}</div>
          <el-button type="primary" plain round class="enter-shop" @click="router.push(`/shops/${shop.id}`)">
            进入店铺逛逛 →
          </el-button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.detail-page {
  padding-top: 14px;
}

.back-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

.detail-main {
  display: flex;
  gap: 28px;
  padding: 24px;
}

.gallery {
  width: 400px;
  flex-shrink: 0;
}

.gallery-main {
  position: relative;
  width: 100%;
  aspect-ratio: 1 / 1;
  border-radius: 14px;
  overflow: hidden;
  background: linear-gradient(135deg, #fff3ed 0%, #ffe6dc 100%);
  display: flex;
  align-items: center;
  justify-content: center;
}

.gallery-main img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.gallery-placeholder {
  font-size: 110px;
  opacity: 0.5;
}

.virtual-badge {
  position: absolute;
  left: 12px;
  top: 12px;
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(31, 35, 41, 0.75);
  color: #fff;
  font-size: 12px;
}

.thumbs {
  display: flex;
  gap: 8px;
  margin-top: 10px;
  overflow-x: auto;
}

.thumb {
  width: 62px;
  height: 62px;
  border-radius: 8px;
  overflow: hidden;
  border: 2px solid transparent;
  cursor: pointer;
  flex-shrink: 0;
  background: #fff3ed;
}

.thumb.active {
  border-color: var(--mm-primary);
}

.thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.info {
  flex: 1;
  min-width: 0;
}

.p-name {
  margin: 0 0 8px;
  font-size: 24px;
  line-height: 1.35;
  font-weight: 700;
}

.p-sub {
  color: var(--mm-text-secondary);
  font-size: 14px;
  margin-bottom: 16px;
}

.price-panel {
  background: linear-gradient(135deg, #fff7f2, #fff0e8);
  border-radius: 12px;
  padding: 16px 18px;
  margin-bottom: 18px;
}

.price-line {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}

.price-label {
  font-size: 13px;
  color: var(--mm-text-secondary);
}

.price-now {
  font-size: 30px;
  font-weight: 800;
  color: var(--mm-primary);
  line-height: 1.1;
}

.price-origin {
  font-size: 14px;
  color: var(--mm-text-secondary);
  text-decoration: line-through;
}

.meta-line {
  margin-top: 8px;
  font-size: 13px;
  color: var(--mm-text-secondary);
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.dot {
  opacity: 0.6;
}

.spec-block {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 16px;
}

.spec-row,
.qty-row {
  display: flex;
  align-items: flex-start;
  gap: 14px;
}

.spec-label {
  width: 56px;
  flex-shrink: 0;
  font-size: 14px;
  color: var(--mm-text-secondary);
  padding-top: 7px;
}

.spec-options {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.spec-option {
  padding: 7px 16px;
  border-radius: 8px;
  border: 1.5px solid var(--mm-border);
  background: #fff;
  color: var(--mm-text);
  font-size: 14px;
  cursor: pointer;
  transition: all 0.15s;
  font-family: inherit;
}

.spec-option:hover:not(.disabled) {
  border-color: var(--mm-primary);
  color: var(--mm-primary);
}

.spec-option.active {
  border-color: var(--mm-primary);
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
  font-weight: 600;
}

.spec-option.disabled {
  color: #c0c4cc;
  background: #f5f7fa;
  border-style: dashed;
  cursor: not-allowed;
}

.qty-row {
  align-items: center;
  margin-bottom: 20px;
}

.qty-row .spec-label {
  padding-top: 0;
}

.qty-control {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.qty-hint {
  font-size: 12px;
  color: var(--mm-text-secondary);
}

.qty-hint.sold-out {
  color: #f56c6c;
}

.actions {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.actions :deep(.el-button) {
  padding-left: 28px;
  padding-right: 28px;
}

.btn-icon {
  margin-right: 6px;
}

.action-tip {
  margin-top: 10px;
  font-size: 12px;
  color: var(--mm-text-secondary);
}

.freight-box {
  margin-top: 18px;
  border: 1px solid var(--mm-border);
  border-radius: 12px;
  padding: 14px 16px;
  background: #fafbfc;
}

.freight-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}

.freight-title {
  font-weight: 600;
  font-size: 14px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.freight-type {
  font-size: 12px;
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
  padding: 2px 8px;
  border-radius: 999px;
}

.freight-rules {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
  color: var(--mm-text-secondary);
  margin-bottom: 10px;
}

.rule-chip {
  background: #fff;
  border: 1px solid var(--mm-border);
  border-radius: 6px;
  padding: 2px 8px;
}

.freight-calc {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 13px;
}

.fc-label {
  color: var(--mm-text-secondary);
}

.fc-result b {
  color: var(--mm-primary);
  font-size: 15px;
}

.fc-result b.free {
  color: #16a34a;
}

.virtual-desc {
  font-size: 13px;
  color: var(--mm-text-secondary);
  line-height: 1.7;
}

.detail-bottom {
  display: flex;
  gap: 20px;
  margin-top: 16px;
  align-items: flex-start;
}

.desc-card {
  flex: 1;
  min-width: 0;
}

.block-title {
  font-size: 17px;
  font-weight: 700;
  margin-bottom: 14px;
  padding-left: 10px;
  border-left: 4px solid var(--mm-primary);
  line-height: 1.2;
}

.desc-content {
  font-size: 14px;
  line-height: 1.9;
  color: #374151;
  white-space: pre-wrap;
  word-break: break-word;
}

.desc-images {
  margin-top: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.desc-images img {
  max-width: 100%;
  border-radius: 10px;
}

.shop-side-card {
  width: 280px;
  flex-shrink: 0;
  position: sticky;
  top: 84px;
}

.shop-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

.shop-logo {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  background: linear-gradient(135deg, #fff3ed, #ffe0d1);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 24px;
  overflow: hidden;
  flex-shrink: 0;
}

.shop-logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.shop-name {
  font-weight: 700;
  font-size: 15px;
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 3px;
}

.self-tag {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--mm-primary);
  color: #fff;
  font-weight: 500;
}

.shop-announce {
  font-size: 13px;
  background: #fff7e8;
  color: #8a5a00;
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 10px;
}

.shop-desc {
  font-size: 13px;
  color: var(--mm-text-secondary);
  line-height: 1.7;
  margin-bottom: 14px;
}

.enter-shop {
  width: 100%;
}

.loading-card {
  min-height: 320px;
}

.not-found {
  padding: 60px 20px;
}

.nf-emoji {
  font-size: 54px;
  margin-bottom: 10px;
}

.nf-title {
  font-size: 17px;
  font-weight: 600;
  margin-bottom: 16px;
}

@media (max-width: 960px) {
  .detail-main {
    flex-direction: column;
    gap: 20px;
    padding: 16px;
  }

  .gallery {
    width: 100%;
  }

  .detail-bottom {
    flex-direction: column;
    align-items: stretch;
  }

  .desc-card,
  .shop-side-card {
    width: 100%;
  }

  .shop-side-card {
    position: static;
  }
}

@media (max-width: 768px) {
  .detail-page {
    padding-top: 8px;
  }

  .detail-main {
    padding: 14px;
    border-radius: 14px;
  }

  .p-name {
    font-size: 20px;
  }

  .price-now {
    font-size: 26px;
  }

  .spec-option {
    min-height: 36px;
    padding: 7px 14px;
  }

  .actions {
    gap: 10px;
  }

  .actions :deep(.el-button) {
    flex: 1 1 calc(50% - 5px);
    min-width: 0;
    min-height: 44px;
    margin-left: 0;
    padding-left: 12px;
    padding-right: 12px;
    font-size: 14px;
  }

  .back-row :deep(.el-breadcrumb) {
    display: none;
  }
}
</style>