<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ArrowLeft, ShoppingCart, Van, Service, CircleCheck, Shop } from '@element-plus/icons-vue'
import { resolveFileUrl } from '../../config'
import { mallApi, freightApi, cartApi, chatApi, personalApi } from '../../api'
import { useUserStore } from '../../stores/user'
import { useCartStore } from '../../stores/cart'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmPrice from '../../components/ui/MmPrice.vue'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const cartStore = useCartStore()
const { isMobile } = useBreakpoint()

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
const error = ref(false)
const notFound = ref(false)
const detail = ref(null)
const selected = reactive({})
const quantity = ref(1)
const adding = ref(false)
const buying = ref(false)
const favorited = ref(false)
const favLoading = ref(false)

const regions = [
  { label: '默认地区（全国）', code: 'ALL' },
  { label: '广东', code: 'GUANGDONG' },
  { label: '广西', code: 'GUANGXI' },
  { label: '浙江', code: 'ZHEJIANG' },
  { label: '江苏', code: 'JIANGSU' },
  { label: '上海', code: 'SHANGHAI' },
  { label: '北京', code: 'BEIJING' },
  { label: '其他地区', code: 'OTHER' }
]
const regionCode = ref('ALL')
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

const priceRangeText = computed(() => {
  if (!skus.value.length) return ''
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
  error.value = false
  try {
    detail.value = await mallApi.product(route.params.id)
    initSelection()
    loadFreight()
    if (userStore.isLogin) {
      personalApi.recordHistory(route.params.id).catch(() => {})
      personalApi.favoriteCheck(route.params.id)
        .then((r) => { favorited.value = !!r?.favorited })
        .catch(() => {})
    }
  } catch (e) {
    const msg = e?.message || ''
    if (/不存在|下架|404/.test(msg)) notFound.value = true
    else error.value = true
  } finally {
    loading.value = false
  }
}

async function toggleFavorite () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再收藏商品')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (favLoading.value) return
  favLoading.value = true
  try {
    const r = favorited.value
      ? await personalApi.unfavorite(route.params.id)
      : await personalApi.favorite(route.params.id)
    favorited.value = !!r?.favorited
    ElMessage.success(favorited.value ? '已加入收藏' : '已取消收藏')
    if (typeof window !== 'undefined') window.dispatchEvent(new Event('mm:badges-refresh'))
  } catch (e) {
    ElMessage.error(e.message || '操作失败，请稍后再试')
  } finally {
    favLoading.value = false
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
  } catch (e) {
    ElMessage.error(e.message || '加入购物车失败，请稍后再试')
  } finally {
    adding.value = false
  }
}

async function handleBuyNow () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再购买')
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
  buying.value = true
  try {
    const data = await cartApi.add(matchedSku.value.id, quantity.value)
    cartStore.cart = data
    cartStore.count = (data.shops || []).reduce(
      (sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0
    )
    const added = (data.shops || []).flatMap((s) => s.items || []).find((i) => i.skuId === matchedSku.value.id)
    router.push(added ? { path: '/checkout', query: { itemIds: String(added.id) } } : '/cart')
  } catch (e) {
    ElMessage.error(e.message || '购买失败，请稍后再试')
  } finally {
    buying.value = false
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
    <!-- PC 面包屑 -->
    <div v-if="!isMobile" class="back-row">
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

    <!-- 加载中：骨架屏 -->
    <div v-if="loading" class="state-card">
      <MmSkeleton type="detail" />
    </div>

    <!-- 加载失败：错误重试 -->
    <div v-else-if="error" class="state-card">
      <MmError title="商品加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="load" />
    </div>

    <!-- 商品不存在 -->
    <div v-else-if="notFound" class="state-card">
      <MmEmpty icon="warning" title="商品不存在或已下架" description="去逛逛其他好物吧">
        <MmButton type="primary" @click="router.push('/products')">去逛逛其他商品</MmButton>
      </MmEmpty>
    </div>

    <template v-else>
      <div class="detail-main">
        <!-- 图片区 -->
        <div class="gallery">
          <div class="gallery-main">
            <img v-if="activeImage" :src="resolveFileUrl(activeImage)" :alt="spu.name" />
            <div v-else class="gallery-placeholder" aria-hidden="true">🐱</div>
            <span v-if="isVirtual" class="virtual-badge">虚拟商品 · 自动发货</span>
          </div>
          <div class="thumbs" v-if="images.length > 1">
            <button
              v-for="(img, idx) in images"
              :key="idx"
              type="button"
              class="thumb"
              :class="{ active: activeImage === img }"
              @click="activeImage = img"
            >
              <img :src="resolveFileUrl(img)" alt="" loading="lazy" decoding="async" />
            </button>
          </div>
        </div>

        <!-- 信息区 -->
        <div class="info">
          <h1 class="p-name">{{ spu.name }}</h1>
          <div class="p-sub" v-if="spu.subtitle">{{ spu.subtitle }}</div>

          <div class="price-panel">
            <div class="price-line">
              <span class="price-label">价格</span>
              <MmPrice v-if="matchedSku" :value="matchedSku.price" size="lg" :original="originalPrice" />
              <span v-else-if="skus.length" class="price-range-text">{{ priceRangeText }}</span>
              <MmPrice v-else :value="null" size="sm" />
            </div>
            <div class="meta-line">
              <span>已售 {{ spu.salesCount || 0 }} 件</span>
              <span class="dot">·</span>
              <span v-if="isVirtual">虚拟发货 · {{ detail?.cardKey ? '卡密发货' : '系统发货' }}</span>
              <span v-else>实体商品 · 快递配送</span>
              <span class="dot">·</span>
              <span :class="{ 'out-of-stock': currentStock === 0 }">
                库存：{{ currentStock == null ? '请选择规格' : currentStock + ' 件' }}
              </span>
            </div>
          </div>

          <!-- 服务保障（淘宝风） -->
          <div class="service-row">
            <span><el-icon><CircleCheck /></el-icon>正品保障</span>
            <span><el-icon><CircleCheck /></el-icon>极速发货</span>
            <span v-if="!isVirtual"><el-icon><CircleCheck /></el-icon>7天无理由</span>
            <span v-else><el-icon><CircleCheck /></el-icon>虚拟商品 · 发货后不支持退换</span>
            <span><el-icon><CircleCheck /></el-icon>售后无忧</span>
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
              <van-stepper
                v-if="isMobile"
                v-model="quantity"
                :min="1"
                :max="Math.max(currentStock || 1, 1)"
                :disabled="!currentStock"
                button-size="36px"
                integer
              />
              <el-input-number
                v-else
                v-model="quantity"
                :min="1"
                :max="Math.max(currentStock || 1, 1)"
                :disabled="!currentStock"
                size="default"
              />
              <span class="qty-hint" v-if="currentStock">最多可买 {{ currentStock }} 件</span>
              <span class="qty-hint sold-out" v-else-if="currentStock === 0">该规格暂时售罄</span>
              <span class="qty-hint" v-else>请先选择规格</span>
            </div>
          </div>

          <!-- PC 操作按钮 -->
          <div v-if="!isMobile" class="actions">
            <MmButton
              type="primary"
              size="lg"
              class="btn-cart"
              :loading="adding"
              :disabled="!canAdd"
              @click="handleAddCart"
            >
              <el-icon class="btn-icon"><ShoppingCart /></el-icon>
              {{ currentStock === 0 ? '已售罄' : '加入购物车' }}
            </MmButton>
            <MmButton
              type="danger"
              size="lg"
              class="btn-buy"
              :loading="buying"
              :disabled="!canAdd"
              @click="handleBuyNow"
            >
              {{ currentStock === 0 ? '已售罄' : '立即购买' }}
            </MmButton>
            <div class="action-sub">
              <MmButton type="text" size="sm" :class="{ active: favorited }" class="btn-fav" :loading="favLoading" @click="toggleFavorite">
                {{ favorited ? '♥ 已收藏' : '♡ 收藏' }}
              </MmButton>
              <MmButton type="text" size="sm" class="btn-service" :disabled="!shop.id" @click="contactShop">
                <el-icon class="btn-icon"><Service /></el-icon>联系客服
              </MmButton>
            </div>
          </div>

          <div v-if="!isMobile" class="action-tip">
            <template v-if="!userStore.isLogin">登录后即可加入购物车，购物车会在多个设备间同步。</template>
            <template v-else>把心仪的商品加入购物车，凑单一起结算更省心。</template>
          </div>

          <!-- 运费试算 -->
          <div class="freight-box" v-if="!isVirtual && freightTemplate">
            <div class="freight-head">
              <span class="freight-title"><el-icon><Van /></el-icon> 运费说明 · {{ freightTemplate.name }}</span>
              <span class="freight-type">{{ guessTemplateType() }}</span>
            </div>
            <div class="freight-rules">
              <span v-if="String(freightTemplate.name || '').includes('包邮')" class="rule-chip free">全场包邮</span>
              <span v-else-if="freightTemplate.freeEnabled && freightTemplate.freeAmount != null" class="rule-chip free">满 ¥{{ Number(freightTemplate.freeAmount).toFixed(2) }} 包邮</span>
              <span v-for="(r, idx) in freightTemplate.rules" :key="idx" class="rule-chip">
                {{ r.regionCodes === 'ALL' ? '默认地区' : r.regionCodes }}：首{{ freightTemplate.chargeType === 'WEIGHT' ? (r.firstUnit >= 1000 ? (r.firstUnit / 1000) + 'kg' : r.firstUnit + 'g') : r.firstUnit + '件' }} ¥{{ Number(r.firstPrice).toFixed(2) }}，
                续{{ freightTemplate.chargeType === 'WEIGHT' ? (r.additionalUnit >= 1000 ? (r.additionalUnit / 1000) + 'kg' : r.additionalUnit + 'g') : r.additionalUnit + '件' }} ¥{{ Number(r.additionalPrice).toFixed(2) }}
              </span>
            </div>
            <div class="freight-calc">
              <span class="fc-label">运费试算：</span>
              <el-select v-model="regionCode" size="small" class="fc-select">
                <el-option v-for="r in regions" :key="r.code" :label="r.label" :value="r.code" />
              </el-select>
              <span class="fc-result" v-loading="freightLoading">
                <template v-if="freightResult">
                  预计运费 <b :class="{ free: Number(freightResult.freight) === 0 }">
                    {{ Number(freightResult.freight) === 0 ? '包邮' : '¥' + Number(freightResult.freight).toFixed(2) }}
                  </b>
                </template>
                <template v-else>{{ !regionCode ? '选择地区后试算运费' : (freightLoading ? '计算中…' : '请选择规格后试算') }}</template>
              </span>
            </div>
          </div>
          <div class="freight-box virtual-tip" v-if="isVirtual">
            <div class="freight-head">
              <span class="freight-title">虚拟商品说明</span>
            </div>
            <div class="virtual-desc">
              无需物流发货，{{ spu.autoDelivery ? '支付后将自动发放卡密/权益' : '支付后由商家手动发货' }}，请确保下单信息准确。
            </div>
          </div>
        </div>
      </div>

      <div class="detail-bottom">
        <!-- 描述 -->
        <div class="block-card desc-card">
          <div class="block-title">商品详情</div>
          <div class="desc-content" v-if="spu.description">{{ spu.description }}</div>
          <div class="desc-empty" v-else>商家暂未填写详细描述</div>
          <div class="desc-images" v-if="images.length > 1">
            <img
              v-for="(img, idx) in images.slice(1)"
              :key="idx"
              :src="resolveFileUrl(img)"
              alt=""
              loading="lazy"
              decoding="async"
            />
          </div>
        </div>

        <!-- 规格参数与评价 -->
        <div class="block-card param-card">
          <div class="block-title">规格参数</div>
          <div class="param-grid">
            <div class="param-item"><span>商品分类</span><b>{{ spu.categoryName || '未分类' }}</b></div>
            <div class="param-item"><span>品牌</span><b>{{ spu.brandName || '无品牌' }}</b></div>
            <div class="param-item"><span>商品类型</span><b>{{ isVirtual ? '虚拟商品' : '实体商品' }}</b></div>
            <div class="param-item"><span>所属店铺</span><b>{{ spu.shopName || shop.shopName || '—' }}</b></div>
            <div class="param-item" v-for="def in specDefs" :key="def.name"><span>{{ def.name }}</span><b>{{ def.values.join(' / ') }}</b></div>
          </div>
          <div class="block-title review-title">买家评价</div>
          <div v-if="detail?.reviews?.length" class="review-list">
            <div v-for="r in detail.reviews" :key="r.id" class="review-item">
              <div class="review-top"><b>{{ r.nickname || r.username || '匿名买家' }}</b><span>{{ r.rating || 5 }} 星</span></div>
              <p>{{ r.content || '默认好评' }}</p>
            </div>
          </div>
          <div v-else class="param-empty">暂无评价，购买后可在订单详情页评价商品</div>
        </div>

        <!-- 店铺卡片 -->
        <div class="block-card shop-side-card" v-if="shop.id">
          <div class="block-title">店铺信息</div>
          <div class="shop-head">
            <div class="shop-logo">
              <img v-if="shop.logoUrl" :src="resolveFileUrl(shop.logoUrl)" :alt="shop.shopName" loading="lazy" decoding="async" />
              <span v-else aria-hidden="true" class="shop-logo-fallback"><el-icon><Shop /></el-icon></span>
            </div>
            <div class="shop-meta">
              <div class="shop-name">
                {{ shop.shopName }}
                <span v-if="shop.shopType === 'SELF'" class="self-tag">自营</span>
              </div>
              <div class="shop-type">{{ shop.shopType === 'SELF' ? '平台官方店铺' : '第三方商家店铺' }}</div>
            </div>
          </div>
          <div class="shop-announce" v-if="shop.announcement">{{ shop.announcement }}</div>
          <div class="shop-desc" v-if="shop.description">{{ shop.description }}</div>
          <MmButton type="plain" block @click="router.push(`/shops/${shop.id}`)">进入店铺逛逛 →</MmButton>
        </div>
      </div>
    </template>

    <!-- 手机端底部操作栏 -->
    <div v-if="isMobile && !loading && !error && !notFound" class="mobile-action-bar">
      <button
        type="button"
        class="ma-service"
        :disabled="!shop.id"
        @click="contactShop"
      >
        <el-icon :size="20"><Service /></el-icon>
        <span>客服</span>
      </button>
      <button
        type="button"
        class="ma-service ma-fav"
        :class="{ active: favorited }"
        :disabled="favLoading"
        @click="toggleFavorite"
      >
        <span class="fav-symbol">{{ favorited ? '♥' : '♡' }}</span>
        <span>收藏</span>
      </button>
      <button
        type="button"
        class="ma-service"
        @click="router.push('/cart')"
      >
        <el-icon :size="20"><ShoppingCart /></el-icon>
        <span>购物车</span>
      </button>
      <MmButton type="primary" class="btn-cart" block :loading="adding" :disabled="!canAdd" @click="handleAddCart">加入购物车</MmButton>
      <MmButton type="danger" class="btn-buy" block :loading="buying" :disabled="!canAdd" @click="handleBuyNow">立即购买</MmButton>
    </div>
  </div>
</template>

<style scoped>
.detail-page {
  padding-top: var(--mm-space-4);
}

.back-row {
  display: flex;
  align-items: center;
  gap: var(--mm-space-4);
  margin-bottom: var(--mm-space-3);
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
  min-height: 300px;
}

/* ---------------- 主体 ---------------- */
.detail-main {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-4);
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  padding: var(--mm-space-4);
  box-shadow: var(--mm-shadow-1);
}

.gallery {
  min-width: 0;
}

.gallery-main {
  position: relative;
  aspect-ratio: 1 / 1;
  border-radius: var(--mm-radius-md);
  overflow: hidden;
  background: var(--mm-bg-subtle);
}

.gallery-main img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
}

.gallery-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 64px;
  color: var(--mm-text-3);
}

.virtual-badge {
  position: absolute;
  top: var(--mm-space-3);
  left: var(--mm-space-3);
  padding: 2px var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-accent);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  font-weight: 600;
}

.thumbs {
  display: flex;
  gap: var(--mm-space-2);
  margin-top: var(--mm-space-3);
  overflow-x: auto;
  padding-bottom: var(--mm-space-1);
}

.thumb {
  flex-shrink: 0;
  width: 56px;
  height: 56px;
  padding: 0;
  border: 2px solid var(--mm-border);
  border-radius: var(--mm-radius-sm);
  overflow: hidden;
  background: var(--mm-bg-subtle);
  cursor: pointer;
}

.thumb.active {
  border-color: var(--mm-color-primary);
}

.thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
}

.p-name {
  margin: 0;
  font-size: var(--mm-font-lg);
  font-weight: 700;
  line-height: 1.35;
  color: var(--mm-text-1);
}

.p-sub {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  margin-top: calc(var(--mm-space-2) * -1);
}

/* 价格区：淘宝风暖橙渐变，价格大字号突出，销量弱化 */
.price-panel {
  background: var(--mm-gradient-soft);
  border: 1px solid var(--mm-primary-8);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-3) var(--mm-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-1);
}

/* 服务保障 */
.service-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-2) var(--mm-space-4);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.service-row span {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  white-space: nowrap;
}

.service-row .el-icon {
  color: var(--mm-color-primary);
  font-size: 14px;
}

.price-line {
  display: flex;
  align-items: baseline;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
}

.price-label {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.price-range-text {
  font-size: var(--mm-font-xl);
  font-weight: 700;
  color: var(--mm-color-price);
  line-height: 1.1;
}

.meta-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.meta-line .dot {
  color: var(--mm-border-strong);
}

.meta-line .out-of-stock {
  color: var(--mm-color-error);
}

/* 规格 */
.spec-block {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
}

.spec-row,
.qty-row {
  display: flex;
  align-items: flex-start;
  gap: var(--mm-space-3);
}

.spec-label {
  width: 56px;
  flex-shrink: 0;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  line-height: var(--mm-control-h);
}

.spec-options {
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
  flex: 1;
  min-width: 0;
}

.spec-option {
  min-height: var(--mm-control-h);
  padding: 0 var(--mm-space-4);
  border: 1px solid var(--mm-border-strong);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-bg-card);
  color: var(--mm-text-1);
  font-size: var(--mm-font-sm);
  cursor: pointer;
  transition: border-color var(--mm-transition), color var(--mm-transition), background-color var(--mm-transition);
}

.spec-option:hover {
  border-color: var(--mm-color-primary);
  color: var(--mm-color-primary);
}

.spec-option.active {
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
  font-weight: 600;
}

.spec-option.disabled {
  border-color: var(--mm-border);
  background: var(--mm-bg-subtle);
  color: var(--mm-text-3);
  cursor: not-allowed;
  text-decoration: line-through;
}

.qty-control {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--mm-space-3);
}

.qty-hint {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.qty-hint.sold-out {
  color: var(--mm-color-error);
}

.actions {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: var(--mm-space-3);
  align-items: center;
}

.actions .btn-cart,
.actions .btn-buy {
  width: 100%;
  min-width: 0;
}

.action-sub {
  grid-column: 1 / -1;
  display: flex;
  align-items: center;
  gap: var(--mm-space-4);
  flex-wrap: wrap;
}

.actions .btn-fav {
  color: var(--mm-text-2);
  padding-left: 0;
}

.actions .btn-fav.active {
  color: #e5484d;
}

.ma-fav:not(.active) {
  color: var(--mm-text-2);
}

.actions .btn-service {
  justify-self: start;
  color: var(--mm-text-2);
  padding-left: 0;
  padding-right: var(--mm-space-2);
}

.ma-fav.active {
  color: var(--mm-color-primary);
}

.fav-symbol {
  font-size: 20px;
  line-height: 1;
}

.btn-cart {
  min-width: 172px;
}

.btn-buy {
  min-width: 140px;
  background: var(--mm-gradient-hot) !important;
  border-color: transparent !important;
  color: var(--mm-text-inverse) !important;
  box-shadow: 0 6px 16px rgba(var(--mm-color-primary-rgb), 0.26);
}

.btn-buy:hover {
  filter: brightness(1.05);
  color: var(--mm-text-inverse) !important;
}

.btn-cart:not(.van-button) {
  background: var(--mm-gradient-primary) !important;
  border-color: transparent !important;
  box-shadow: 0 6px 16px rgba(var(--mm-color-primary-rgb), 0.22);
}

.btn-icon {
  margin-right: var(--mm-space-1);
}

.action-tip {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

/* 运费盒 */
.freight-box {
  background: var(--mm-bg-subtle);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-3) var(--mm-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
  font-size: var(--mm-font-xs);
}

.freight-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-2);
}

.freight-title {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
}

.freight-type {
  color: var(--mm-text-3);
}

.freight-rules {
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
  color: var(--mm-text-2);
}

.rule-chip {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-sm);
  padding: 2px var(--mm-space-2);
}

.rule-chip.free {
  color: var(--mm-color-success);
  background: var(--mm-color-success-soft);
  font-weight: 600;
}

.freight-calc {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
  color: var(--mm-text-2);
}

.fc-select {
  width: 110px;
}

.fc-result b {
  color: var(--mm-text-1);
}

.fc-result b.free {
  color: var(--mm-color-success);
}

.virtual-desc {
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
}

/* ---------------- 详情底部 ---------------- */
.detail-bottom {
  display: grid;
  grid-template-columns: 1fr;
  gap: var(--mm-space-4);
  margin-top: var(--mm-space-4);
}

.block-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  padding: var(--mm-space-5);
  box-shadow: var(--mm-shadow-1);
  min-width: 0;
}

.block-title {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  font-size: var(--mm-font-md);
  font-weight: 800;
  color: var(--mm-text-1);
  margin-bottom: var(--mm-space-4);
  line-height: 1.2;
}

.block-title::before {
  content: "";
  width: 4px;
  height: 16px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
  flex-shrink: 0;
}

.desc-content {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  white-space: pre-wrap;
  word-break: break-word;
}

.desc-empty {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-3);
}

.desc-images {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
  margin-top: var(--mm-space-4);
}

.desc-images img {
  width: 100%;
  border-radius: var(--mm-radius-sm);
  display: block;
}

.shop-head {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-3);
}

.shop-logo {
  width: 48px;
  height: 48px;
  border-radius: var(--mm-radius-md);
  background: var(--mm-color-primary-softer);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  font-size: 24px;
  flex-shrink: 0;
}

.shop-logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.shop-meta {
  min-width: 0;
}

.shop-name {
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
}

.self-tag {
  padding: 0 var(--mm-space-1);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-accent);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  line-height: 1.6;
}

.shop-type {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.shop-announce {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
  background: var(--mm-color-gold-soft);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-2) var(--mm-space-3);
  margin-bottom: var(--mm-space-3);
}

.shop-desc {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  margin-bottom: var(--mm-space-3);
}

/* ---------------- 手机端 ---------------- */
@media (max-width: 767px) {
  .detail-page {
    padding-top: var(--mm-space-3);
    padding-bottom: calc(var(--mm-tabbar-h) + 72px + env(safe-area-inset-bottom));
  }

  .detail-main {
    padding: var(--mm-space-3);
    gap: var(--mm-space-3);
  }

  .p-name {
    font-size: var(--mm-font-md);
  }

  .spec-label {
    width: 44px;
  }

  .block-card {
    padding: var(--mm-space-4);
  }

  .mobile-action-bar {
    position: fixed;
    left: 0;
    right: 0;
    bottom: calc(var(--mm-tabbar-h) + env(safe-area-inset-bottom));
    z-index: 90;
    display: flex;
    align-items: center;
    gap: var(--mm-space-2);
    padding: var(--mm-space-2) var(--mm-space-3);
    background: var(--mm-bg-card);
    border-top: 1px solid var(--mm-border);
    box-shadow: 0 -2px 12px rgba(31, 31, 31, 0.06);
  }

  .mobile-action-bar > :deep(.mm-btn) {
    flex: 1;
    min-width: 0;
    padding-left: var(--mm-space-1);
    padding-right: var(--mm-space-1);
  }

  .mobile-action-bar .btn-cart {
    background: var(--mm-gradient-primary) !important;
    border-color: transparent !important;
    color: var(--mm-text-inverse) !important;
  }

  .mobile-action-bar .ma-service {
    min-width: 44px;
  }

  .ma-service {
    display: inline-flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    min-width: 48px;
    min-height: var(--mm-control-h);
    border: none;
    background: transparent;
    color: var(--mm-text-2);
    font-size: var(--mm-font-xs);
    cursor: pointer;
    flex-shrink: 0;
  }

  .ma-service:disabled {
    color: var(--mm-text-3);
    cursor: not-allowed;
  }
}

/* ---------------- PC ---------------- */
@media (min-width: 768px) {
  .detail-main {
    flex-direction: row;
    gap: var(--mm-space-5);
    padding: var(--mm-space-5);
  }

  .gallery {
    width: 420px;
    flex-shrink: 0;
  }

  .p-name {
    font-size: var(--mm-font-xl);
  }

  .detail-bottom {
    grid-template-columns: minmax(0, 1fr) 320px;
    align-items: start;
  }

  .shop-side-card {
    position: sticky;
    top: calc(var(--mm-header-h) + var(--mm-space-4));
  }
}

.back-row :deep(.el-breadcrumb__inner),
.back-row :deep(.el-breadcrumb__inner a) { font-weight: 400; color: var(--mm-text-3); }
.back-row :deep(.el-breadcrumb__item:last-child .el-breadcrumb__inner) { color: var(--mm-text-1); font-weight: 500; }
.actions .btn-cart { background: #fff2e8 !important; border-color: #ffd3ba !important; color: #b43d00 !important; box-shadow: none !important; }
.actions .btn-buy { background: linear-gradient(135deg, #f05a1a 0%, #d43b00 100%) !important; color: #fff !important; }
.param-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 24px; margin-bottom: 18px; }
.param-item { display: flex; gap: 14px; padding: 9px 0; border-bottom: 1px dashed var(--mm-border); font-size: 13px; }
.param-item span { width: 84px; flex-shrink: 0; color: var(--mm-text-3); }
.param-item b { font-weight: 500; color: var(--mm-text-1); word-break: break-word; }
.review-title { margin-top: 6px; }
.review-list { display: flex; flex-direction: column; gap: 10px; }
.review-item { padding: 10px 12px; border-radius: var(--mm-radius-md); background: var(--mm-bg-subtle); }
.review-top { display: flex; justify-content: space-between; font-size: 12px; color: var(--mm-text-3); margin-bottom: 4px; }
.review-top b { color: var(--mm-text-1); }
.review-item p { margin: 0; font-size: 13px; line-height: 1.6; color: var(--mm-text-2); }
.param-empty { padding: 16px; text-align: center; color: var(--mm-text-3); background: var(--mm-bg-subtle); border-radius: var(--mm-radius-md); font-size: 13px; }

</style>
