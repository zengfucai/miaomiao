<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { mallApi, chatApi } from '../../api'
import { useUserStore } from '../../stores/user'
import ProductCard from '../../components/ProductCard.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

async function contactShop () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再联系客服')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  try {
    const c = await chatApi.shopContact(route.params.id)
    router.push({ path: '/chat', query: { peerId: c.userId, name: c.nickname, shopId: route.params.id } })
  } catch (e) { ElMessage.error(e.message || '暂时无法联系客服') }
}


const loading = ref(true)
const notFound = ref(false)
const shopData = ref(null)
const products = ref([])
const total = ref(0)
const page = ref(1)
const size = 12
const sort = ref('new')
const listLoading = ref(false)

const sortOptions = [
  { label: '全部商品', value: 'new' },
  { label: '销量优先', value: 'sales' },
  { label: '价格从低到高', value: 'priceAsc' },
  { label: '价格从高到低', value: 'priceDesc' }
]

const shop = computed(() => shopData.value?.shop || {})

async function loadShop () {
  loading.value = true
  notFound.value = false
  try {
    shopData.value = await mallApi.shop(route.params.id)
    await loadProducts()
  } catch (e) {
    notFound.value = true
  } finally {
    loading.value = false
  }
}

async function loadProducts () {
  listLoading.value = true
  try {
    const data = await mallApi.products({
      shopId: route.params.id,
      sort: sort.value,
      page: page.value,
      size
    })
    products.value = data.list || []
    total.value = data.total || 0
  } finally {
    listLoading.value = false
  }
}

function changeSort (val) {
  if (sort.value === val) return
  sort.value = val
  page.value = 1
  loadProducts()
}

function changePage (p) {
  page.value = p
  loadProducts()
  window.scrollTo({ top: 260, behavior: 'smooth' })
}

watch(() => route.params.id, () => {
  if (route.name === 'shopPage') {
    page.value = 1
    sort.value = 'new'
    loadShop()
  }
})

onMounted(loadShop)
</script>

<template>
  <div class="shop-page">
    <div v-if="loading" class="mm-page">
      <div class="mm-card" style="min-height: 240px" v-loading="true"></div>
    </div>

    <div v-else-if="notFound" class="mm-page">
      <div class="mm-card mm-empty nf-card">
        <div class="nf-emoji">🏚️</div>
        <div class="nf-title">店铺不存在或已暂停营业</div>
        <el-button type="primary" round @click="router.push('/')">返回首页</el-button>
      </div>
    </div>

    <template v-else>
      <section class="shop-banner" :style="shop.bannerUrl ? { backgroundImage: `url(${shop.bannerUrl})` } : {}">
        <div class="banner-mask"></div>
        <div class="banner-inner">
          <div class="shop-logo">
            <img v-if="shop.logoUrl" :src="resolveFileUrl(shop.logoUrl)" :alt="shop.shopName" />
            <span v-else>🏪</span>
          </div>
          <div class="shop-main-info">
            <div class="shop-name-row">
              <h1>{{ shop.shopName }}</h1>
              <span v-if="shop.shopType === 'SELF'" class="self-tag">平台自营</span>
              <span v-else class="third-tag">第三方商家</span>
            </div>
            <div class="shop-meta">
              <span>在售商品 {{ shop.productCount || 0 }} 件</span>
              <span v-if="shop.merchantName">· {{ shop.merchantName }}</span>
            </div>
            <div class="shop-announce" v-if="shop.announcement">📢 {{ shop.announcement }}</div>
            <el-button type="primary" plain round size="small" style="margin-top: 10px" @click="contactShop">联系客服</el-button>
          </div>
        </div>
      </section>

      <div class="mm-page shop-body">
        <div class="mm-card shop-intro" v-if="shop.description">
          <div class="intro-title">店铺简介</div>
          <div class="intro-text">{{ shop.description }}</div>
        </div>

        <div class="mm-card list-card">
          <div class="list-head">
            <h2>店内商品</h2>
            <div class="sort-tabs">
              <span
                v-for="opt in sortOptions"
                :key="opt.value"
                class="sort-tab"
                :class="{ active: sort === opt.value }"
                @click="changeSort(opt.value)"
              >{{ opt.label }}</span>
            </div>
          </div>

          <div v-loading="listLoading" class="list-area">
            <div v-if="products.length" class="product-grid">
              <ProductCard v-for="p in products" :key="p.id" :product="p" />
            </div>
            <div v-else-if="!listLoading" class="mm-empty">
              <div class="empty-emoji">📦</div>
              <div>这家店铺还没有上架商品</div>
            </div>
          </div>

          <div class="mm-pagination" v-if="total > size">
            <el-pagination
              background
              layout="prev, pager, next, total"
              :total="total"
              :page-size="size"
              :current-page="page"
              @current-change="changePage"
            />
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.shop-banner {
  position: relative;
  min-height: 190px;
  background: linear-gradient(120deg, #ff7a45 0%, #ff6b35 55%, #ffa26b 100%);
  background-size: cover;
  background-position: center;
  color: #fff;
  overflow: hidden;
}

.banner-mask {
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, rgba(120, 40, 0, 0.55), rgba(120, 40, 0, 0.25));
}

.banner-inner {
  position: relative;
  max-width: 1200px;
  margin: 0 auto;
  padding: 34px 16px;
  display: flex;
  align-items: center;
  gap: 20px;
}

.shop-logo {
  width: 88px;
  height: 88px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.95);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 44px;
  overflow: hidden;
  flex-shrink: 0;
  box-shadow: 0 10px 24px rgba(0, 0, 0, 0.18);
}

.shop-logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.shop-main-info {
  flex: 1;
  min-width: 0;
}

.shop-name-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 8px;
}

.shop-name-row h1 {
  margin: 0;
  font-size: 26px;
  font-weight: 800;
}

.self-tag,
.third-tag {
  font-size: 12px;
  padding: 2px 10px;
  border-radius: 999px;
  font-weight: 600;
}

.self-tag {
  background: #fff;
  color: var(--mm-primary);
}

.third-tag {
  background: rgba(255, 255, 255, 0.24);
  color: #fff;
}

.shop-meta {
  font-size: 13px;
  opacity: 0.92;
  margin-bottom: 8px;
}

.shop-announce {
  display: inline-block;
  font-size: 13px;
  background: rgba(255, 255, 255, 0.2);
  padding: 5px 12px;
  border-radius: 8px;
  max-width: 100%;
}

.shop-body {
  padding-top: 18px;
}

.shop-intro {
  margin-bottom: 16px;
}

.intro-title {
  font-weight: 700;
  font-size: 15px;
  margin-bottom: 8px;
}

.intro-text {
  font-size: 14px;
  color: var(--mm-text-secondary);
  line-height: 1.8;
  white-space: pre-wrap;
}

.list-card {
  padding: 18px 20px 20px;
}

.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.list-head h2 {
  margin: 0;
  font-size: 19px;
}

.sort-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.sort-tab {
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 13px;
  color: var(--mm-text-secondary);
  cursor: pointer;
}

.sort-tab:hover {
  color: var(--mm-primary);
}

.sort-tab.active {
  background: var(--mm-primary);
  color: #fff;
  font-weight: 600;
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(210px, 1fr));
  gap: 16px;
}

.list-area {
  min-height: 200px;
}

.empty-emoji {
  font-size: 44px;
  margin-bottom: 8px;
}

.nf-card {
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

@media (max-width: 768px) {
  .banner-inner {
    padding: 24px 16px;
    gap: 14px;
  }

  .shop-logo {
    width: 64px;
    height: 64px;
    font-size: 32px;
    border-radius: 16px;
  }

  .shop-name-row h1 {
    font-size: 20px;
  }

  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .list-card {
    padding: 14px;
  }
}
</style>