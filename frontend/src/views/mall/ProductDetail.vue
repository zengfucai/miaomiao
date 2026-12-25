<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { ArrowLeft, ShoppingCart, Van, Service, CircleCheck, Shop, ZoomIn, Share } from '@element-plus/icons-vue'
import { resolveFileUrl } from '../../config'
import { mallApi, freightApi, cartApi, chatApi, personalApi, operationApi, reportApi, qaApi } from '../../api'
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
    const q = new URLSearchParams({
      peerId: String(c.userId),
      name: String(c.nickname || ''),
      shopId: String(shop.value.id),
      productId: String(spu.value?.id || route.params.id)
    })
    router.replace(`/chat?${q.toString()}`)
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
const followingShop = ref(false)
const shopFollowers = ref(0)
const followLoading = ref(false)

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
const activeImageIndex = computed(() => {
  const idx = images.value.indexOf(activeImage.value)
  return idx < 0 ? 0 : idx
})
const shop = computed(() => detail.value?.shop || {})
const freightTemplate = computed(() => detail.value?.freightTemplate || null)
const isVirtual = computed(() => spu.value.productType === 'VIRTUAL')
const virtualDeliveryText = computed(() => {
  if (!isVirtual.value) return ''
  const type = spu.value.virtualDeliveryType
  if (type === 'CARD_KEY') return '卡密发货'
  if (type === 'REDEEM_CODE') return '兑换码发货'
  if (type === 'MEMBERSHIP') return '会员自动开通'
  if (type === 'DIGITAL_FILE') return '数字文件自动发货'
  return '自动发货'
})

const coupons = ref([])
const couponGroups = computed(() => {
  const all = coupons.value || []
  return [
    { key: 'platform', title: '平台优惠券', sub: '平台券可与店铺券叠加，结算时自动抵扣', list: all.filter((c) => String(c.type || 'PLATFORM') !== 'SHOP') },
    { key: 'shop', title: '店铺优惠券', sub: '仅限本店铺商品使用，结算时自动抵扣', list: all.filter((c) => String(c.type || '') === 'SHOP') }
  ].filter((g) => g.list.length)
})
const couponLoading = ref(false)
const claimingCouponId = ref(null)
const claimedTemplateIds = ref(new Set())
const reviewList = ref([])
const reviewTotal = ref(0)
const reviewPage = ref(1)
const reportVisible = ref(false)
const reportSubmitting = ref(false)
const reportForm = reactive({ reason: '商品信息虚假', detail: '' })
function openReport () {
  reportForm.reason = '商品信息虚假'
  reportForm.detail = ''
  reportVisible.value = true
}
async function submitReport () {
  const detailText = reportForm.detail.trim()
  if (detailText.length < 2) {
    ElMessage.warning('请填写至少 2 个字的举报说明')
    return
  }
  if (reportSubmitting.value) return
  reportSubmitting.value = true
  try {
    await reportApi.create({
      targetType: 'PRODUCT',
      targetId: Number(spu.value?.id || route.params.id),
      reason: reportForm.reason,
      detail: detailText
    })
    reportVisible.value = false
    ElMessage.success('举报已提交，平台会核查处理，结果可在消息中心查看')
  } catch (e) {
    ElMessage.error(e?.message || '举报提交失败，请稍后再试')
  } finally {
    reportSubmitting.value = false
  }
}
const reviewSize = 5
const reviewLoading = ref(false)
const reviewFilter = ref('all')
const reviewAvg = ref(null)
const reviewTabs = [
  { label: '全部', value: 'all' },
  { label: '好评', value: 'good' },
  { label: '中评', value: 'mid' },
  { label: '差评', value: 'bad' },
  { label: '有图', value: 'images' }
]
const qaList = ref([])
const goodRate = computed(() => reviewTotal.value && reviewAvg.value ? Math.round((reviewAvg.value / 5) * 100) : 0)
const qaTotal = ref(0)
const qaPage = ref(1)
const qaLoading = ref(false)
const qaSubmitting = ref(false)
const qaText = ref('')
const qaSize = 5
const deliveryEta = computed(() => {
  if (isVirtual.value) return virtualDeliveryText.value
  const place = spu.value.shipAddress ? `从 ${spu.value.shipAddress} 发出` : '商家仓库发出'
  return `${place} · 预计 48 小时内发货，3-5 天送达`
})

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
  if (matchedSku.value?.imageUrl) activeImage.value = matchedSku.value.imageUrl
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

async function shareProduct () {
  const url = window.location.href
  try {
    if (navigator.share) {
      await navigator.share({ title: spu.value.name || '喵喵购物商品', url })
      return
    }
    await navigator.clipboard.writeText(url)
    ElMessage.success('商品链接已复制，可发给好友')
  } catch (e) {
    if (e?.name === 'AbortError') return
    ElMessage.warning('分享失败，请复制浏览器地址分享')
  }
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

async function loadCoupons () {
  if (!shop.value?.id) return
  couponLoading.value = true
  try {
    const [available, mine] = await Promise.all([
      operationApi.availableCoupons(shop.value.id),
      userStore.isLogin ? operationApi.myCoupons().catch(() => []) : Promise.resolve([])
    ])
    coupons.value = available || []
    claimedTemplateIds.value = new Set((mine || []).map((c) => Number(c.templateId)))
  } catch (e) {
    coupons.value = []
  } finally {
    couponLoading.value = false
  }
}

async function claimCoupon (coupon) {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再领取优惠券')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (claimingCouponId.value) return
  claimingCouponId.value = coupon.id
  try {
    await operationApi.claimCoupon(coupon.id)
    const next = new Set(claimedTemplateIds.value)
    next.add(Number(coupon.id))
    claimedTemplateIds.value = next
    ElMessage.success('优惠券已领取，可在结算时使用')
  } catch (e) {
    ElMessage.error(e?.message || '领取失败，请稍后再试')
  } finally {
    claimingCouponId.value = null
  }
}

function reviewQuery () {
  if (reviewFilter.value === 'good') return { ratingMin: 4 }
  if (reviewFilter.value === 'mid') return { ratingMin: 3, ratingMax: 3 }
  if (reviewFilter.value === 'bad') return { ratingMax: 2 }
  if (reviewFilter.value === 'images') return { hasImages: true }
  return {}
}

async function loadQa (reset = true) {
  if (!route.params.id) return
  if (reset) qaPage.value = 1
  qaLoading.value = true
  try {
    const res = await qaApi.list(route.params.id, { page: qaPage.value, size: qaSize })
    const rows = res?.list || res?.records || []
    qaList.value = reset ? rows : qaList.value.concat(rows)
    qaTotal.value = Number(res?.total || qaList.value.length)
  } catch (e) {
    if (reset) { qaList.value = []; qaTotal.value = 0 }
  } finally {
    qaLoading.value = false
  }
}

function loadMoreQa () {
  if (qaLoading.value || qaList.value.length >= qaTotal.value) return
  qaPage.value += 1
  loadQa(false)
}

async function submitQa () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再提问')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  const text = qaText.value.trim()
  if (text.length < 5) { ElMessage.warning('问题至少填写 5 个字'); return }
  if (qaSubmitting.value) return
  qaSubmitting.value = true
  try {
    const res = await qaApi.ask(route.params.id, { question: text })
    qaText.value = ''
    await loadQa(true)
    if (res?.hidden) ElMessage.warning(res.message || '问题已提交，等待平台复核')
    else ElMessage.success('提问已发布')
  } catch (e) {
    ElMessage.error(e.message || '提问失败，请稍后再试')
  } finally {
    qaSubmitting.value = false
  }
}

async function appendReview (r) {
  try {
    const { value } = await ElMessageBox.prompt('补充使用后的真实感受，追评发布后不可修改（最多 500 字）', '追加评价', {
      inputType: 'textarea',
      inputPlaceholder: '例如：用了一周，质量比预期好，物流也快。',
      inputValidator: (v) => (v && v.trim() ? true : '请填写追评内容'),
      confirmButtonText: '发布追评',
      cancelButtonText: '取消'
    })
    await operationApi.appendReview(r.id, value.trim())
    ElMessage.success('追评已发布')
    await loadReviews(true)
  } catch (e) {
    if (e !== 'cancel' && e?.message) ElMessage.error(e.message)
  }
}

async function loadReviews (reset = false) {
  if (reset) reviewPage.value = 1
  reviewLoading.value = true
  try {
    const res = await operationApi.productReviews(route.params.id, {
      page: reviewPage.value,
      size: reviewSize,
      ...reviewQuery()
    })
    const rows = res?.list || []
    reviewList.value = reset ? rows : reviewList.value.concat(rows)
    reviewTotal.value = Number(res?.total || 0)
    reviewAvg.value = Number(res?.avgRating || 0) || (rows.length
      ? rows.reduce((sum, r) => sum + Number(r.rating || 5), 0) / rows.length
      : 0)
  } catch (e) {
    if (reset) {
      reviewList.value = detail.value?.reviews || []
      reviewTotal.value = reviewList.value.length
      reviewAvg.value = 0
    }
  } finally {
    reviewLoading.value = false
  }
}

function changeReviewFilter (value) {
  if (reviewFilter.value === value) return
  reviewFilter.value = value
  loadReviews(true)
}

function loadMoreReviews () {
  if (reviewLoading.value || reviewList.value.length >= reviewTotal.value) return
  reviewPage.value += 1
  loadReviews(false)
}

async function load () {
  loading.value = true
  notFound.value = false
  error.value = false
  try {
    detail.value = await mallApi.product(route.params.id)
    initSelection()
    loadFreight()
    loadCoupons()
    loadReviews(true)
    loadQa(true)
    loadShopFollow()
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

async function loadShopFollow () {
  shopFollowers.value = Number(shop.value?.followers || 0)
  followingShop.value = false
  if (!userStore.isLogin || !shop.value?.id) return
  try {
    const data = await personalApi.shopFollowState(shop.value.id)
    followingShop.value = !!data.following
    shopFollowers.value = Number(data.followers || 0)
  } catch (e) { /* 不阻断商品浏览 */ }
}

async function toggleShopFollow () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再关注店铺')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (followLoading.value || !shop.value?.id) return
  followLoading.value = true
  try {
    const data = followingShop.value
      ? await personalApi.unfollowShop(shop.value.id)
      : await personalApi.followShop(shop.value.id)
    followingShop.value = !!data.following
    shopFollowers.value = Number(data.followers || 0)
    ElMessage.success(followingShop.value ? '已关注店铺' : '已取消关注')
  } catch (e) {
    ElMessage.error(e.message || '操作失败，请稍后再试')
  } finally {
    followLoading.value = false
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
            <el-image
              v-if="activeImage"
              :src="resolveFileUrl(activeImage)"
              :alt="spu.name"
              fit="contain"
              :preview-src-list="images.map(resolveFileUrl)"
              :initial-index="activeImageIndex"
              preview-teleported
              hide-on-click-modal
              class="gallery-preview"
            />
            <div v-else class="gallery-placeholder" aria-hidden="true">🐱</div>
            <span v-if="activeImage" class="zoom-hint"><el-icon><ZoomIn /></el-icon> 点击图片放大</span>
            <span v-if="isVirtual" class="virtual-badge">虚拟商品 · {{ virtualDeliveryText }}</span>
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
          <div class="p-title-row">
            <h1 class="p-name">{{ spu.name }}</h1>
            <button type="button" class="share-btn" @click="shareProduct">
              <el-icon><Share /></el-icon> 分享
            </button>
          </div>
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
              <span v-if="isVirtual">虚拟发货 · {{ virtualDeliveryText }}</span>
              <span v-else>实体商品 · 快递配送</span>
              <span class="dot">·</span>
              <span :class="{ 'out-of-stock': currentStock === 0 }">
                库存：{{ currentStock == null ? '请选择规格' : currentStock + ' 件' }}
              </span>
            </div>
            <div class="delivery-eta-line">
              <el-icon><Van /></el-icon>
              <span>{{ deliveryEta }}</span>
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

          <!-- 领券 -->
          <div v-if="couponGroups.length" class="coupon-box" v-loading="couponLoading">
            <div v-for="g in couponGroups" :key="g.key" class="coupon-group">
              <div class="coupon-head">
                <span class="coupon-title">{{ g.title }}</span>
                <span class="coupon-sub">{{ g.sub }}</span>
              </div>
              <div class="coupon-list">
                <div v-for="c in g.list" :key="c.id" class="coupon-card">
                  <div class="coupon-value">¥<b>{{ Number(c.amount || 0).toFixed(0) }}</b></div>
                  <div class="coupon-info">
                    <div class="coupon-name">{{ c.name }}</div>
                    <div class="coupon-rule">满 ¥{{ Number(c.minAmount || 0).toFixed(2) }} 可用 · 至 {{ String(c.endAt || '').slice(0, 10) }}</div>
                  </div>
                  <el-button
                    size="small"
                    type="danger"
                    plain
                    round
                    :loading="claimingCouponId === c.id"
                    :disabled="claimedTemplateIds.has(Number(c.id))"
                    @click="claimCoupon(c)"
                  >{{ claimedTemplateIds.has(Number(c.id)) ? '已领取' : '领取' }}</el-button>
                </div>
              </div>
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

          <div class="report-row">
            <el-button text size="small" @click="openReport">举报该商品</el-button>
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
              无需物流发货，{{ virtualDeliveryText }}，支付成功后自动完成，请确保下单信息准确。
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
          <div class="review-summary">
            <span class="review-score">{{ reviewAvg ? reviewAvg.toFixed(1) : '暂无评价' }}</span>
            <span class="review-total">共 {{ reviewTotal }} 条评价<template v-if="goodRate"> · 好评率 {{ goodRate }}%</template></span>
          </div>
          <div class="review-tabs">
            <button
              v-for="t in reviewTabs"
              :key="t.value"
              type="button"
              class="review-tab"
              :class="{ active: reviewFilter === t.value }"
              @click="changeReviewFilter(t.value)"
            >{{ t.label }}</button>
          </div>
          <div v-if="reviewLoading && !reviewList.length" class="review-loading">评价加载中…</div>
          <div v-else-if="reviewList.length" class="review-list">
            <div v-for="r in reviewList" :key="r.id" class="review-item">
              <div class="review-top">
                <b>{{ r.userName || r.nickname || r.username || '匿名买家' }}</b>
                <span>{{ r.rating || 5 }} 星 · {{ String(r.createdAt || '').replace('T', ' ').slice(0, 16) }}</span>
              </div>
              <p>{{ r.content || '默认好评' }}</p>
              <div v-if="r.images?.length" class="review-images">
                <el-image
                  v-for="(img, idx) in r.images"
                  :key="idx"
                  :src="resolveFileUrl(img)"
                  :preview-src-list="r.images.map(resolveFileUrl)"
                  :initial-index="idx"
                  fit="cover"
                  preview-teleported
                  hide-on-click-modal
                />
              </div>
              <div v-if="r.appendContent" class="review-append">
                <span class="append-tag">追评</span>
                <span>{{ r.appendContent }}</span>
                <span class="append-time">{{ String(r.appendedAt || '').replace('T', ' ').slice(0, 16) }}</span>
              </div>
              <div v-if="r.isMine && !r.appendContent" class="review-append-action">
                <el-button link type="primary" @click="appendReview(r)">追加评价</el-button>
                <span class="mm-muted">分享一下使用后的真实感受</span>
              </div>
              <div v-if="r.reply" class="review-reply">商家回复：{{ r.reply }}</div>
            </div>
            <div v-if="reviewList.length < reviewTotal" class="review-more">
              <el-button text :loading="reviewLoading" @click="loadMoreReviews">加载更多评价（{{ reviewList.length }}/{{ reviewTotal }}）</el-button>
            </div>
          </div>
          <div v-else class="param-empty">当前筛选条件下暂无评价，购买后可在订单详情页评价商品</div>

          <div class="block-title review-title">商品问答 <span class="qa-count">共 {{ qaTotal }} 条</span></div>
          <div class="qa-ask">
            <el-input
              v-model="qaText"
              maxlength="500"
              show-word-limit
              type="textarea"
              :rows="2"
              placeholder="对商品有疑问？写下来问商家（至少 5 个字）"
            />
            <el-button type="primary" :loading="qaSubmitting" @click="submitQa">提问</el-button>
          </div>
          <div v-if="qaLoading && !qaList.length" class="review-loading">问答加载中…</div>
          <div v-else-if="qaList.length" class="qa-list">
            <div v-for="q in qaList" :key="q.id" class="qa-item">
              <div class="qa-q"><b>问</b><span>{{ q.question }}</span></div>
              <div v-if="q.answer" class="qa-a"><b>答</b><span>{{ q.answer }}</span></div>
              <div v-else class="qa-wait">商家还未回复</div>
              <div class="qa-meta">{{ q.userName || '买家' }} · {{ q.createdAt }}</div>
            </div>
            <div v-if="qaList.length < qaTotal" class="review-more">
              <el-button text :loading="qaLoading" @click="loadMoreQa">加载更多问答（{{ qaList.length }}/{{ qaTotal }}）</el-button>
            </div>
          </div>
          <div v-else class="param-empty">还没有人提问，来问第一个问题吧</div>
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
              <div class="shop-stat">评分 {{ shop.rating || '暂无' }} · {{ shopFollowers }} 人关注</div>
            </div>
          </div>
          <div class="shop-announce" v-if="shop.announcement">{{ shop.announcement }}</div>
          <div class="shop-desc" v-if="shop.description">{{ shop.description }}</div>
          <div class="shop-actions">
            <MmButton type="plain" block @click="router.push(`/shops/${shop.id}`)">进入店铺逛逛 →</MmButton>
            <MmButton :type="followingShop ? 'plain' : 'primary'" block :loading="followLoading" @click="toggleShopFollow">
              {{ followingShop ? '已关注店铺' : '+ 关注店铺' }}
            </MmButton>
          </div>
        </div>
      </div>
    </template>

    <!-- 手机端底部操作栏 -->
    <el-dialog v-model="reportVisible" title="举报商品" width="420px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="举报原因" required>
          <el-select v-model="reportForm.reason" style="width: 100%">
            <el-option label="商品信息虚假" value="商品信息虚假" />
            <el-option label="假冒品牌" value="假冒品牌" />
            <el-option label="违禁品" value="违禁品" />
            <el-option label="诈骗" value="诈骗" />
            <el-option label="其他违规" value="其他违规" />
          </el-select>
        </el-form-item>
        <el-form-item label="补充说明">
          <el-input v-model="reportForm.detail" type="textarea" :rows="3" maxlength="300" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reportVisible = false">取消</el-button>
        <el-button type="primary" :loading="reportSubmitting" @click="submitReport">提交举报</el-button>
      </template>
    </el-dialog>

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

.gallery-preview {
  width: 100%;
  height: 100%;
  cursor: zoom-in;
}

.zoom-hint {
  position: absolute;
  right: var(--mm-space-3);
  bottom: var(--mm-space-3);
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 9px;
  border-radius: 999px;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 12px;
  pointer-events: none;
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

.delivery-eta-line {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-top: var(--mm-space-2);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.delivery-eta-line .el-icon {
  color: var(--mm-color-primary);
}

.coupon-box {
  border: 1px dashed var(--mm-primary-8);
  background: var(--mm-gradient-soft);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-3);
}

.coupon-group + .coupon-group { margin-top: 14px; padding-top: 12px; border-top: 1px dashed var(--mm-border); }
.coupon-head {
  display: flex;
  align-items: baseline;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-2);
}

.coupon-title {
  font-size: var(--mm-font-sm);
  font-weight: 700;
  color: var(--mm-text-1);
}

.coupon-sub {
  font-size: 12px;
  color: var(--mm-text-3);
}

.coupon-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.coupon-card {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  padding: 8px 10px;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-sm);
  border: 1px solid var(--mm-border);
}

.coupon-value {
  min-width: 52px;
  color: var(--mm-color-price);
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}

.coupon-value b {
  font-size: 22px;
}

.coupon-info {
  flex: 1;
  min-width: 0;
}

.coupon-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--mm-text-1);
}

.coupon-rule {
  font-size: 11px;
  color: var(--mm-text-3);
  margin-top: 2px;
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

.shop-stat {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  margin-top: 2px;
}

.shop-actions {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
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
.review-summary { display: flex; align-items: baseline; gap: 10px; margin: 4px 0 8px; }
.review-score { font-size: 26px; font-weight: 700; color: var(--mm-color-price); line-height: 1; }
.review-total { font-size: 12px; color: var(--mm-text-3); }
.review-tabs { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
.review-tab { border: 1px solid var(--mm-border); background: var(--mm-bg-card); color: var(--mm-text-2); border-radius: 999px; padding: 4px 12px; font-size: 12px; cursor: pointer; transition: all .15s; }
.review-tab:hover { border-color: var(--mm-color-primary); color: var(--mm-color-primary); }
.review-tab.active { background: var(--mm-gradient-primary); border-color: transparent; color: #fff; }
.review-loading { padding: 16px; text-align: center; color: var(--mm-text-3); font-size: 13px; }
.review-images { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.review-images .el-image { width: 76px; height: 76px; border-radius: var(--mm-radius-sm); overflow: hidden; background: var(--mm-bg-card); cursor: zoom-in; }
.review-reply { margin-top: 8px; padding: 6px 8px; border-radius: var(--mm-radius-sm); background: var(--mm-bg-card); font-size: 12px; color: var(--mm-text-2); }
.review-more { text-align: center; padding: 4px 0; }
.review-list { display: flex; flex-direction: column; gap: 10px; }
.review-item { padding: 10px 12px; border-radius: var(--mm-radius-md); background: var(--mm-bg-subtle); }
.review-top { display: flex; justify-content: space-between; font-size: 12px; color: var(--mm-text-3); margin-bottom: 4px; }
.review-top b { color: var(--mm-text-1); }
.review-item p { margin: 0; font-size: 13px; line-height: 1.6; color: var(--mm-text-2); }
.param-empty { padding: 16px; text-align: center; color: var(--mm-text-3); background: var(--mm-bg-subtle); border-radius: var(--mm-radius-md); font-size: 13px; }
.qa-count { font-size: 12px; font-weight: 400; color: var(--mm-text-3); margin-left: 6px; }
.qa-ask { display: flex; align-items: flex-end; gap: 8px; margin: 4px 0 12px; }
.qa-ask .el-textarea { flex: 1; }
.qa-list { display: flex; flex-direction: column; gap: 10px; }
.qa-item { padding: 10px 12px; border-radius: var(--mm-radius-md); background: var(--mm-bg-subtle); }
.qa-q, .qa-a { display: flex; gap: 8px; font-size: 13px; line-height: 1.6; color: var(--mm-text-1); }
.qa-q b, .qa-a b { flex: 0 0 auto; width: 20px; height: 20px; border-radius: 50%; display: inline-flex; align-items: center; justify-content: center; font-size: 11px; color: #fff; background: var(--mm-color-primary); }
.qa-a { margin-top: 6px; color: var(--mm-text-2); }
.qa-a b { background: var(--mm-text-3); }
.qa-wait { margin-top: 5px; font-size: 12px; color: var(--mm-text-3); }
.qa-meta { margin-top: 6px; font-size: 11px; color: var(--mm-text-3); }

</style>

<style scoped>
.p-title-row { display: flex; align-items: flex-start; gap: 12px; }
.p-title-row .p-name { flex: 1; min-width: 0; }
.share-btn { flex: none; display: inline-flex; align-items: center; gap: 3px; border: 1px solid var(--mm-border); background: var(--mm-bg-card); color: var(--mm-text-2); border-radius: 14px; padding: 4px 10px; font-size: 12px; cursor: pointer; }
.share-btn:hover { color: var(--mm-color-primary); border-color: var(--mm-color-primary); }
</style>

<style scoped>
.review-append { margin-top: 8px; padding: 8px 10px; background: var(--mm-color-primary-softer); border-radius: var(--mm-radius-sm); font-size: 13px; color: var(--mm-text-2); line-height: 1.6; }
.append-tag { display: inline-block; margin-right: 6px; padding: 0 5px; border-radius: 4px; background: var(--mm-color-primary); color: #fff; font-size: 11px; }
.append-time { display: block; margin-top: 3px; font-size: 11px; color: var(--mm-text-3); }
.review-append-action { margin-top: 6px; display: flex; align-items: center; gap: 8px; font-size: 12px; }
</style>
