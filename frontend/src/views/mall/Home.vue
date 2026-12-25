<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Grid, Goods, PriceTag, ArrowRight, Shop } from '@element-plus/icons-vue'
import { resolveFileUrl } from '../../config'
import { ElMessage } from 'element-plus/es/components/message/index'
import { mallApi, personalApi, operationApi } from '../../api'
import ProductCard from '../../components/ProductCard.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'
import { useUserStore } from '../../stores/user'
import { useBreakpoint } from '../../composables/useBreakpoint'

const router = useRouter()

function activityTypeText (type) {
  return ({ COUPON: '领券活动', DISCOUNT: '限时折扣', FULL_REDUCTION: '满减活动', NEW_USER: '新人专享' })[type] || '平台活动'
}
async function openBanner (b) {
  if (!b?.link) return
  if (b.link.startsWith('/coupons') && !store.user) {
    ElMessage.info('登录后可查看并领取优惠券')
    router.push({ path: '/login', query: { redirect: '/coupons' } })
    return
  }
  if (b.link.startsWith('/coupons')) {
    try {
      const coupons = await operationApi.availableCoupons()
      if (!Array.isArray(coupons) || !coupons.length) {
        ElMessage.info('当前暂无可领取优惠券，补券后会在这里开放')
        return
      }
    } catch (e) { /* 查询失败时按正常入口进入 */ }
  }
  router.push(b.link)
}

async function openActivity (act) {
  if (act.type === 'COUPON' || act.type === 'NEW_USER') {
    try {
      const coupons = await operationApi.availableCoupons()
      const list = Array.isArray(coupons) ? coupons : []
      if (act.type === 'NEW_USER' && !list.some((c) => c.newUserOnly)) {
        ElMessage.info('新人专享券仅限首单前的新用户领取，你当前已不满足领取条件')
        return
      }
      if (!list.length) {
        ElMessage.info('当前暂无可领取优惠券，活动补券后会在这里开放')
        return
      }
    } catch (e) { /* 查询失败时仍允许进入领券中心 */ }
    router.push('/coupons')
    return
  }
  if (act.shopId) router.push(`/shops/${act.shopId}`)
  else router.push({ path: '/products', query: { sort: 'sales' } })
}
const store = useUserStore()
const { isMobile } = useBreakpoint()

const loading = ref(true)
const error = ref(false)
const home = ref(null)
const keyword = ref('')
const searchHistory = ref([])

const categories = computed(() => {
  const roots = home.value?.categories || []
  return roots.map((c) => ({ ...c, children: c.children || [] }))
})
const hotProducts = computed(() => (home.value?.hotProducts || []))
const newProducts = computed(() => {
  const hotIds = new Set(hotProducts.value.map((p) => p.id))
  return (home.value?.newProducts || []).filter((p) => !hotIds.has(p.id))
})
const shops = computed(() => (home.value?.shops || []))
const bannerCards = computed(() => (home.value?.bannerCards || []).slice(0, 6).map((b) => {
  // 领券入口统一写“领券中心”，避免首页承诺新人券、进入后新用户券已领完/不满足条件造成入口与实际不一致
  if (String(b.link || '').startsWith('/coupons')) {
    return { ...b, title: '领券中心', subtitle: b.subtitle && b.subtitle.includes('新人') ? b.subtitle : '新人券与店铺券，按需领取' }
  }
  return b
}))

function search (kw) {
  const q = (kw ?? keyword.value).trim()
  router.push({ path: '/products', query: q ? { keyword: q } : {} })
}

function goCategory (cat) {
  router.push({ path: '/products', query: { categoryId: cat.id } })
}

async function loadSearchHistory () {
  if (!store.isLogin) {
    searchHistory.value = []
    return
  }
  try {
    searchHistory.value = (await personalApi.searchHistory()) || []
  } catch (e) {
    searchHistory.value = []
  }
}

async function clearSearchHistory () {
  try {
    await personalApi.clearSearchHistory()
    searchHistory.value = []
  } catch (e) {}
}

async function loadHome () {
  loading.value = true
  error.value = false
  try {
    home.value = await mallApi.home()
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadHome()
  loadSearchHistory()
})
</script>

<template>
  <div class="home">
    <!-- 顶部横幅 -->
    <section class="hero">
      <div class="hero-inner">
        <div class="hero-copy">
          <div class="hero-badge">🐱 {{ home?.siteNameEn || 'MiaoMiao Shopping' }}</div>
          <h1>{{ home?.bannerTitle || '好物与好店，都在喵喵购物' }}</h1>
          <p>{{ home?.bannerSubtitle || '平台自营 + 第三方商家 · 实体商品与虚拟卡密一站式购齐' }}</p>
          <div v-if="bannerCards.length" class="hero-cards">
            <router-link
              v-for="(b, i) in bannerCards"
              :key="i"
              :to="b.link"
              class="hero-card"
              @click.prevent="openBanner(b)"
              :style="{ borderColor: b.color || '#ff7a45' }"
            >
              <b>{{ b.title }}</b>
              <span v-if="b.subtitle">{{ b.subtitle }}</span>
            </router-link>
          </div>
          <div class="hot-words" v-if="(home?.hotKeywords || []).length">
            <span class="hw-label">热门搜索：</span>
            <button
              v-for="kw in home.hotKeywords"
              :key="kw"
              type="button"
              class="sh-chip"
              @click="search(kw)"
            >{{ kw }}</button>
          </div>
          <div class="search-history" v-if="searchHistory.length">
            <span class="hw-label">最近搜索：</span>
            <button
              v-for="h in searchHistory"
              :key="h.keyword"
              type="button"
              class="sh-chip"
              @click="search(h.keyword)"
            >{{ h.keyword }}</button>
            <button type="button" class="sh-clear" @click="clearSearchHistory">清空</button>
          </div>
          
        </div>
        <div v-if="!isMobile" class="hero-activity">
          <div class="ha-tag">平台活动</div>
          <h3>喵币支付 · 一站购齐</h3>
          <p>{{ home?.notice || '平台自营 + 第三方商家，实体商品与虚拟卡密统一购物车' }}</p>
          <button type="button" class="ha-btn" @click="router.push({ path: '/products', query: { sort: 'new' } })">
            去看看新品 <el-icon><ArrowRight /></el-icon>
          </button>
        </div>
      </div>
    </section>

    <div class="mm-page home-body">
      <div class="notice-bar" v-if="home?.notice">
        <span class="notice-tag">公告</span>
        <span class="notice-text">{{ home.notice }}</span>
      </div>

      <!-- 加载中：骨架屏 -->
      <div v-if="loading" class="state-block">
        <div class="section">
          <div class="section-head">
            <h2>全部分类</h2>
          </div>
          <MmSkeleton type="grid" :count="10" />
        </div>
      </div>

      <!-- 加载失败：错误重试 -->
      <div v-else-if="error" class="section state-block">
        <MmError
          title="首页加载失败了"
          description="没连上服务器，检查一下网络再试试"
          :loading="loading"
          @retry="loadHome"
        />
      </div>

      <template v-else>
        <!-- 服务保障 -->
        <div class="perks" role="list">
          <span class="perk" role="listitem"><i aria-hidden="true">✓</i>正品保障</span>
          <span class="perk" role="listitem"><i aria-hidden="true">✓</i>极速发货</span>
          <span class="perk" role="listitem"><i aria-hidden="true">✓</i>7天无理由</span>
          <span class="perk" role="listitem"><i aria-hidden="true">✓</i>喵币支付</span>
        </div>

        <!-- 分类导航（金刚区） -->
        <section class="section">
          <div class="section-head">
            <h2>全部分类</h2>
            <router-link to="/products" class="more-link">查看全部商品 →</router-link>
          </div>
          <div class="category-grid" v-if="categories.length">
            <button
              v-for="cat in categories"
              :key="cat.id"
              type="button"
              class="category-item"
              @click="goCategory(cat)"
            >
              <span class="cat-emoji" aria-hidden="true"><el-icon><Grid /></el-icon></span>
              <span class="cat-name">{{ cat.name }}</span>
              <span class="cat-count">{{ cat.productCount != null ? cat.productCount + ' 件' : (cat.children.length ? cat.children.length + ' 个子分类' : '精选好物') }}</span>
            </button>
          </div>
          <MmEmpty v-else icon="box" title="暂无分类" description="分类整理中，先去全部商品逛逛吧">
            <MmButton type="primary" @click="router.push('/products')">去逛逛全部商品</MmButton>
          </MmEmpty>
        </section>

        <!-- 热销好物 -->
        <section class="section">
          <div class="section-head">
            <h2>热销好物</h2>
            <router-link :to="{ path: '/products', query: { sort: 'sales' } }" class="more-link">更多热销 →</router-link>
          </div>
          <div v-if="hotProducts.length" class="mm-product-grid">
            <ProductCard v-for="p in hotProducts" :key="p.id" :product="p" />
          </div>
          <MmEmpty
            v-else
            icon="shop"
            title="还没有上架的商品"
            description="好物正在筹备上架中，先去其他分类看看吧"
          >
            <MmButton type="primary" @click="router.push('/products')">去逛逛全部商品</MmButton>
          </MmEmpty>
        </section>

        <!-- 新品尝鲜 -->
        <section class="section" v-if="newProducts.length">
          <div class="section-head">
            <h2>新品尝鲜</h2>
            <router-link :to="{ path: '/products', query: { sort: 'new' } }" class="more-link">更多新品 →</router-link>
          </div>
          <div class="mm-product-grid">
            <ProductCard v-for="p in newProducts" :key="p.id" :product="p" />
          </div>
        </section>

        <!-- 平台活动：后台配了什么，首页就展示什么；无进行中活动时整块不渲染 -->
        <section class="section" v-if="(home?.activities || []).length">
          <div class="section-head">
            <h2>平台活动</h2>
            <span class="mm-muted">进行中 {{ home.activities.length }} 个</span>
          </div>
          <div class="activity-grid">
            <button
              v-for="act in home.activities"
              :key="act.id"
              type="button"
              class="activity-card"
              @click="openActivity(act)"
            >
              <span class="activity-type">{{ activityTypeText(act.type) }}</span>
              <span class="activity-title">{{ act.title }}</span>
              <span class="activity-time">{{ String(act.endAt || '').replace('T', ' ').slice(5, 16) }} 结束</span>
              <span class="activity-arrow">去看看 →</span>
            </button>
          </div>
        </section>

        <!-- 品质好店 -->
        <section class="section">
          <div class="section-head">
            <h2>品质好店</h2>
            <span class="mm-muted">共 {{ shops.length }} 家营业中且有在售商品的店铺</span>
            <router-link class="section-more" to="/shops">查看全部店铺 →</router-link>
          </div>
          <div class="shop-grid" v-if="shops.length">
            <button
              v-for="s in shops"
              :key="s.id"
              type="button"
              class="shop-card"
              @click="router.push(`/shops/${s.id}`)"
            >
              <span class="shop-logo">
                <img v-if="s.logoUrl" :src="resolveFileUrl(s.logoUrl)" :alt="s.shopName" loading="lazy" decoding="async" />
                <span v-else aria-hidden="true" class="shop-logo-fallback"><el-icon><Shop /></el-icon></span>
              </span>
              <span class="shop-info">
                <span class="shop-name">
                  {{ s.shopName }}
                  <span v-if="s.shopType === 'SELF'" class="self-tag">自营</span>
                </span>
                <span class="shop-desc">{{ s.description || s.announcement || '欢迎光临本店' }}</span>
                <span class="shop-meta">评分 {{ s.rating ? Number(s.rating).toFixed(1) : '暂无' }} · 已售 {{ s.salesCount || 0 }} 件 · {{ s.productCount }} 件在售</span>
              </span>
              <span class="shop-arrow" aria-hidden="true">→</span>
            </button>
          </div>
          <MmEmpty v-else icon="shop" title="暂无营业中的店铺" description="店铺正在筹备中，稍后再来看看">
            <MmButton @click="router.push('/products')">看看商品</MmButton>
          </MmEmpty>
        </section>
      </template>

    </div>
  </div>
</template>

<style scoped>
.home {
  background: var(--mm-bg-page);
}

/* ---------------- 横幅 ---------------- */
.hero {
  padding: var(--mm-space-4) var(--mm-space-4) 0;
  background: var(--mm-bg-page);
}

.hero-inner {
  position: relative;
  max-width: var(--mm-page-max);
  margin: 0 auto;
  padding: var(--mm-space-5) var(--mm-space-5);
  display: flex;
  align-items: center;
  gap: var(--mm-space-5);
  border-radius: var(--mm-radius-lg);
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  overflow: hidden;
}

/* 淘宝风装饰光斑 */
.hero-inner::before,
.hero-inner::after {
  content: '';
  position: absolute;
  border-radius: var(--mm-radius-circle);
  pointer-events: none;
}

.hero-inner::before {
  width: 260px;
  height: 260px;
  right: -50px;
  top: -110px;
  background: rgba(255, 255, 255, 0.14);
}

.hero-inner::after {
  width: 180px;
  height: 180px;
  right: 220px;
  bottom: -100px;
  background: rgba(255, 255, 255, 0.1);
}

.hero-copy {
  position: relative;
  z-index: 1;
  flex: 1;
  min-width: 0;
}

.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px var(--mm-space-3);
  border-radius: var(--mm-radius-pill);
  background: rgba(255, 255, 255, 0.22);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  margin-bottom: var(--mm-space-3);
  backdrop-filter: blur(4px);
}

.hero h1 {
  margin: 0 0 var(--mm-space-2);
  font-size: 28px;
  line-height: 1.28;
  font-weight: 800;
  letter-spacing: 0.5px;
  text-shadow: 0 2px 8px rgba(180, 50, 0, 0.18);
}

.hero p {
  margin: 0 0 var(--mm-space-4);
  font-size: var(--mm-font-sm);
  opacity: 0.95;
}

.hero-search {
  max-width: 560px;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-pill);
  box-shadow: 0 6px 18px rgba(120, 40, 0, 0.18);
}

.hero-search :deep(.el-input__wrapper) {
  box-shadow: none !important;
}

.hot-words {
  margin-top: var(--mm-space-3);
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
  align-items: center;
  font-size: var(--mm-font-xs);
}

.hw-label {
  opacity: 0.85;
}

.hw-item {
  border: none;
  padding: 3px var(--mm-space-3);
  border-radius: var(--mm-radius-pill);
  background: rgba(255, 255, 255, 0.2);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  cursor: pointer;
  min-height: 26px;
  transition: background-color var(--mm-transition), transform var(--mm-transition);
}

.hw-item:hover {
  background: rgba(255, 255, 255, 0.34);
  transform: translateY(-1px);
}

.hero-art {
  position: relative;
  z-index: 1;
  width: 280px;
  height: 180px;
  flex-shrink: 0;
}

.art-main {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  width: 112px;
  height: 112px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-bg-card);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 60px;
  box-shadow: 0 12px 28px rgba(120, 40, 0, 0.22);
}

.art-card {
  position: absolute;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: var(--mm-space-2) var(--mm-space-3);
  border-radius: var(--mm-radius-md);
  background: rgba(255, 255, 255, 0.94);
  color: var(--mm-text-1);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  box-shadow: 0 6px 16px rgba(120, 40, 0, 0.16);
  line-height: 1.2;
}

.art-card span {
  font-size: var(--mm-font-xs);
}

.art-1 { left: 0; top: 8px; }
.art-2 { right: 0; top: 0; }
.art-3 { right: 12px; bottom: 6px; }

.home-body {
  position: relative;
  padding-top: var(--mm-space-4);
}

/* ---------------- 服务保障条 ---------------- */
.perks {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--mm-space-2);
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-3) var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
  box-shadow: var(--mm-shadow-1);
}

.perk {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  font-size: var(--mm-font-xs);
  font-weight: 500;
  color: var(--mm-text-2);
  white-space: nowrap;
}

.perk i {
  width: 16px;
  height: 16px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  font-style: normal;
  font-size: 10px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

/* ---------------- 公告 ---------------- */
.notice-bar {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  padding: var(--mm-space-3) var(--mm-space-4);
  background: var(--mm-color-gold-soft);
  border-radius: var(--mm-radius-md);
  margin-bottom: var(--mm-space-4);
  font-size: var(--mm-font-sm);
  box-shadow: var(--mm-shadow-1);
}

.notice-tag {
  flex-shrink: 0;
  padding: 0 var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-gold);
  color: var(--mm-text-1);
  font-size: var(--mm-font-xs);
  font-weight: 700;
  line-height: 1.7;
}

.notice-text {
  color: var(--mm-text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* ---------------- 区块 ---------------- */
.section {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-4);
  box-shadow: var(--mm-shadow-1);
}

.section + .section {
  margin-top: var(--mm-space-4);
}

.state-block {
  min-height: 320px;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.section-head h2 {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin: 0;
  font-size: var(--mm-font-md);
  font-weight: 800;
  color: var(--mm-text-1);
}

.section-more {
  margin-left: auto;
  font-size: 13px;
  color: var(--mm-color-primary);
  text-decoration: none;
  white-space: nowrap;
}

.section-head h2::before {
  content: '';
  width: 4px;
  height: 16px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
  flex-shrink: 0;
}

.more-link {
  display: inline-flex;
  align-items: center;
  height: 28px;
  padding: 0 var(--mm-space-3);
  border-radius: var(--mm-radius-pill);
  background: var(--mm-color-primary-softer);
  font-size: var(--mm-font-xs);
  font-weight: 500;
  color: var(--mm-color-primary);
  white-space: nowrap;
  transition: background-color var(--mm-transition);
}

.more-link:hover {
  background: var(--mm-color-primary-soft);
}

/* ---------------- 分类金刚区 ---------------- */
.category-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: var(--mm-space-3) var(--mm-space-2);
}

.category-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--mm-space-2);
  padding: var(--mm-space-1) 0;
  border: none;
  background: transparent;
  cursor: pointer;
  min-width: 0;
}

.cat-emoji {
  width: 48px;
  height: 48px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-gradient-soft);
  border: 1px solid #ffe1cf;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 23px;
  transition: transform var(--mm-transition), box-shadow var(--mm-transition), background-color var(--mm-transition);
}

.category-item:nth-child(4n + 2) .cat-emoji {
  background: linear-gradient(135deg, #fff9e8 0%, #fff0c7 100%);
  border-color: #ffe7ae;
}

.category-item:nth-child(4n + 3) .cat-emoji {
  background: linear-gradient(135deg, #eef7ff 0%, #dcebff 100%);
  border-color: #cfe3ff;
}

.category-item:nth-child(4n + 4) .cat-emoji {
  background: linear-gradient(135deg, #effbf5 0%, #d9f5e8 100%);
  border-color: #c6eedc;
}

.category-item:hover .cat-emoji {
  transform: translateY(-2px) scale(1.04);
  box-shadow: 0 6px 14px rgba(var(--mm-color-primary-rgb), 0.16);
}

.cat-name {
  font-size: var(--mm-font-xs);
  font-weight: 500;
  color: var(--mm-text-1);
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.category-item.child .cat-emoji {
  width: 40px;
  height: 40px;
  font-size: 19px;
  background: var(--mm-bg-subtle);
  border-color: var(--mm-border);
}

.category-item.child .cat-name {
  color: var(--mm-text-2);
  font-weight: 400;
}

/* ---------------- 精选店铺 ---------------- */
.shop-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: var(--mm-space-3);
}

.shop-card {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  width: 100%;
  padding: var(--mm-space-3);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-md);
  background: var(--mm-bg-card);
  text-align: left;
  cursor: pointer;
  transition: border-color var(--mm-transition), box-shadow var(--mm-transition);
}

.shop-card:hover {
  border-color: var(--mm-primary-7);
  box-shadow: var(--mm-shadow-1);
}

.shop-logo {
  width: 48px;
  height: 48px;
  border-radius: var(--mm-radius-sm);
  background: var(--mm-bg-subtle);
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

.shop-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.shop-name {
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.self-tag {
  flex-shrink: 0;
  padding: 0 var(--mm-space-1);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-accent);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  line-height: 1.6;
}

.shop-desc {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.shop-meta {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.shop-arrow {
  color: var(--mm-text-3);
  font-size: var(--mm-font-md);
  flex-shrink: 0;
}

/* ---------------- PC 适配 ---------------- */
@media (min-width: 768px) {
  .hero-inner {
    padding: 32px 36px;
  }

  .hero h1 {
    font-size: 30px;
  }

  .category-grid {
    grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
    gap: var(--mm-space-4) var(--mm-space-3);
  }

  .cat-emoji {
    width: 54px;
    height: 54px;
    font-size: 26px;
  }

  .cat-name {
    font-size: var(--mm-font-sm);
  }

  .shop-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .section {
    padding: var(--mm-space-5);
  }

  .section-head h2 {
    font-size: var(--mm-font-lg);
  }
}

/* ---------------- 手机适配 ---------------- */
@media (max-width: 767px) {
  .hero {
    padding: var(--mm-space-3) var(--mm-space-3) 0;
  }

  .hero-inner {
    padding: var(--mm-space-4);
    border-radius: var(--mm-radius-md);
  }

  .hero h1 {
    font-size: var(--mm-font-lg);
    margin-bottom: var(--mm-space-1);
  }

  .hero p {
    margin-bottom: 0;
    font-size: var(--mm-font-xs);
  }

  .hero-badge {
    margin-bottom: var(--mm-space-2);
  }

  .perks {
    padding: var(--mm-space-2);
    gap: var(--mm-space-1);
    margin-bottom: var(--mm-space-3);
  }

  .perk {
    font-size: 11px;
    gap: 3px;
  }

  .perk i {
    width: 14px;
    height: 14px;
    font-size: 9px;
  }

  .section-head {
    margin-bottom: var(--mm-space-3);
  }

  .section-head h2::before {
    height: 14px;
  }

  .notice-bar {
    margin-bottom: var(--mm-space-3);
  }

  .hero-inner {
    border-radius: var(--mm-radius-lg);
    min-height: 120px;
  }

  .hero-badge {
    background: rgba(255, 255, 255, 0.22);
  }

  .section {
    border-radius: var(--mm-radius-lg);
    padding: var(--mm-space-3);
  }

  .section + .section {
    margin-top: var(--mm-space-3);
  }

  .category-grid {
    gap: 10px 4px;
  }

  .cat-emoji {
    width: 44px;
    height: 44px;
    font-size: 20px;
  }

  .category-item.child .cat-emoji {
    width: 38px;
    height: 38px;
    font-size: 17px;
  }

  .cat-name {
    font-size: 11px;
  }

  .shop-grid {
    gap: var(--mm-space-2);
  }
}

.hero-cards { display: flex; gap: 10px; flex-wrap: wrap; margin-top: 18px; }
.hero-card { display: flex; flex-direction: column; gap: 4px; min-width: 160px; max-width: 240px; padding: 10px 14px; border-radius: 12px; border: 1.5px solid; background: rgba(255,255,255,.82); text-decoration: none; color: inherit; transition: transform .15s ease, box-shadow .15s ease; }
.hero-card:hover { transform: translateY(-2px); box-shadow: 0 8px 20px rgba(0,0,0,.08); }
.hero-card b { font-size: 14px; }
.hero-card span { font-size: 12px; color: var(--mm-text-2); }

.search-history {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
  font-size: 12px;
}

.sh-chip {
  border: 1px solid rgba(255, 255, 255, 0.35);
  background: rgba(255, 255, 255, 0.14);
  color: inherit;
  border-radius: 999px;
  padding: 4px 10px;
  cursor: pointer;
}

.sh-clear {
  border: none;
  background: transparent;
  color: inherit;
  opacity: 0.8;
  cursor: pointer;
  text-decoration: underline;
  padding: 4px;
}

.hero-activity {
  width: 300px;
  flex-shrink: 0;
  border-radius: var(--mm-radius-lg);
  background: rgba(255, 255, 255, 0.16);
  border: 1px solid rgba(255, 255, 255, 0.35);
  padding: 18px;
  backdrop-filter: blur(4px);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.hero-activity .ha-tag {
  align-self: flex-start;
  font-size: 11px;
  font-weight: 700;
  padding: 3px 9px;
  border-radius: var(--mm-radius-pill);
  background: #fff;
  color: var(--mm-color-primary);
}
.hero-activity h3 { margin: 0; font-size: 18px; line-height: 1.4; }
.hero-activity p { margin: 0; font-size: 12px; line-height: 1.6; color: rgba(255,255,255,.88); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.hero-activity .ha-btn {
  align-self: flex-start;
  margin-top: 4px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: 0;
  border-radius: var(--mm-radius-pill);
  padding: 7px 14px;
  background: #fff;
  color: var(--mm-color-primary);
  font-weight: 600;
  cursor: pointer;
}
.cat-count { font-size: 11px; color: var(--mm-text-3); }
.category-item .cat-emoji :deep(.el-icon) { font-size: 22px; }


.shop-logo-fallback :deep(.el-icon) { font-size: 28px; color: var(--mm-color-primary); }


.activity-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 12px; }
.activity-card { position: relative; text-align: left; border: 1px solid var(--mm-border); background: linear-gradient(135deg, #fff7f0, #fff); border-radius: var(--mm-radius-lg); padding: 16px; cursor: pointer; display: flex; flex-direction: column; gap: 6px; transition: transform .15s, box-shadow .15s; }
.activity-card:hover { transform: translateY(-2px); box-shadow: var(--mm-shadow-2); }
.activity-type { align-self: flex-start; font-size: 11px; color: #b43d00; background: #ffe8d8; padding: 2px 8px; border-radius: 999px; }
.activity-title { font-size: 15px; font-weight: 700; color: var(--mm-text-1); }
.activity-time { font-size: 12px; color: var(--mm-text-3); }
.activity-arrow { font-size: 12px; color: var(--mm-primary); margin-top: 4px; }
.home-footer { margin-top: 36px; padding: 20px 0 8px; border-top: 1px solid var(--mm-border); text-align: center; }
.footer-links { display: flex; justify-content: center; gap: 18px; flex-wrap: wrap; font-size: 13px; }
.footer-links a { color: var(--mm-text-2); text-decoration: none; }
.footer-links a:hover { color: var(--mm-primary); }
.footer-copy { margin-top: 10px; font-size: 12px; color: var(--mm-text-3); }
</style>
