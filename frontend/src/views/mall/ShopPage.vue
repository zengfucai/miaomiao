<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { resolveFileUrl } from '../../config'
import { mallApi, chatApi, personalApi, reportApi } from '../../api'
import { useUserStore } from '../../stores/user'
import { useBreakpoint } from '../../composables/useBreakpoint'
import ProductCard from '../../components/ProductCard.vue'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { isMobile } = useBreakpoint()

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
const error = ref(false)
const notFound = ref(false)
const shopData = ref(null)
const following = ref(false)
const followers = ref(0)
const followLoading = ref(false)
const reportVisible = ref(false)
const reportSubmitting = ref(false)
const reportForm = reactive({ reason: '店铺售假', detail: '' })
const products = ref([])
const total = ref(0)
const page = ref(1)
const size = 12
const sort = ref('new')
const listLoading = ref(false)
const listError = ref(false)

const sortOptions = [
  { label: '全部商品', value: 'new' },
  { label: '销量优先', value: 'sales' },
  { label: '价格从低到高', value: 'priceAsc' },
  { label: '价格从高到低', value: 'priceDesc' }
]

const shop = computed(() => shopData.value?.shop || {})

async function loadFollowState () {
  followers.value = Number(shop.value.followers || 0)
  following.value = false
  if (!userStore.isLogin || !shop.value.id) return
  try {
    const data = await personalApi.shopFollowState(shop.value.id)
    following.value = !!data.following
    followers.value = Number(data.followers || 0)
  } catch (e) { /* 关注态失败不阻断店铺浏览 */ }
}

function openReport () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再举报')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  reportForm.reason = '店铺售假'
  reportForm.detail = ''
  reportVisible.value = true
}

async function submitReport () {
  reportSubmitting.value = true
  try {
    await reportApi.create({ targetType: 'SHOP', targetId: Number(route.params.id), reason: reportForm.reason, detail: reportForm.detail })
    ElMessage.success('举报已提交，平台会尽快核查')
    reportVisible.value = false
  } finally {
    reportSubmitting.value = false
  }
}

async function toggleFollow () {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再关注店铺')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (followLoading.value || !shop.value.id) return
  followLoading.value = true
  try {
    const data = following.value
      ? await personalApi.unfollowShop(shop.value.id)
      : await personalApi.followShop(shop.value.id)
    following.value = !!data.following
    followers.value = Number(data.followers || 0)
    ElMessage.success(following.value ? '已关注店铺，上新会优先看到' : '已取消关注')
  } catch (e) {
    ElMessage.error(e.message || '操作失败，请稍后重试')
  } finally {
    followLoading.value = false
  }
}

async function loadShop () {
  loading.value = true
  error.value = false
  notFound.value = false
  try {
    shopData.value = await mallApi.shop(route.params.id)
    await loadFollowState()
    await loadProducts()
  } catch (e) {
    const msg = e?.message || ''
    if (/不存在|暂停|下架|404/.test(msg)) notFound.value = true
    else error.value = true
  } finally {
    loading.value = false
  }
}

async function loadProducts () {
  listLoading.value = true
  listError.value = false
  try {
    const data = await mallApi.products({
      shopId: route.params.id,
      sort: sort.value,
      page: page.value,
      size
    })
    products.value = data.list || []
    total.value = data.total || 0
  } catch (e) {
    listError.value = true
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
    <!-- 加载中 -->
    <div v-if="loading" class="mm-page">
      <div class="state-card">
        <MmSkeleton type="grid" :count="10" />
      </div>
    </div>

    <!-- 加载失败 -->
    <div v-else-if="error" class="mm-page">
      <div class="state-card">
        <MmError title="店铺加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="loadShop" />
      </div>
    </div>

    <!-- 店铺不存在 -->
    <div v-else-if="notFound" class="mm-page">
      <div class="state-card">
        <MmEmpty icon="shop" title="店铺不存在或已暂停营业" description="去首页看看其他好店吧">
          <MmButton type="primary" @click="router.push('/')">返回首页</MmButton>
        </MmEmpty>
      </div>
    </div>

    <template v-else>
      <section class="shop-banner" :style="shop.bannerUrl ? { backgroundImage: `url(${resolveFileUrl(shop.bannerUrl)})` } : {}">
        <div class="banner-mask"></div>
        <div class="banner-inner">
          <div class="shop-logo">
            <img v-if="shop.logoUrl" :src="resolveFileUrl(shop.logoUrl)" :alt="shop.shopName" loading="lazy" decoding="async" />
            <span v-else aria-hidden="true"></span>
          </div>
          <div class="shop-main-info">
            <div class="shop-name-row">
              <h1>{{ shop.shopName }}</h1>
              <span v-if="shop.shopType === 'SELF'" class="self-tag">平台自营</span>
              <span v-else class="third-tag">第三方商家</span>
              <button
                type="button"
                class="follow-btn"
                :class="{ following }"
                :disabled="followLoading"
                @click="toggleFollow"
              >{{ following ? '已关注' : '+ 关注' }} <em>{{ followers }}</em></button>
              <el-button text size="small" @click="openReport">举报店铺</el-button>
            </div>
            <div class="shop-meta">
              <span>评分 {{ shop.rating || '暂无' }}</span>
              <span>· 已售 {{ shop.salesCount || 0 }} 件</span>
              <span>· 在售商品 {{ shop.productCount || 0 }} 件</span>
              <span v-if="shop.merchantName">· {{ shop.merchantName }}</span>
            </div>
            <div class="shop-announce" v-if="shop.announcement">公告：{{ shop.announcement }}</div>
            <MmButton type="plain" size="sm" class="contact-btn" @click="contactShop">联系客服</MmButton>
          </div>
        </div>
      </section>

      <div class="mm-page shop-body">
        <div class="shop-intro" v-if="shop.description">
          <div class="intro-title">店铺简介</div>
          <div class="intro-text">{{ shop.description }}</div>
        </div>

        <div class="list-card">
          <div class="list-head">
            <h2>店内商品</h2>
            <div class="sort-tabs">
              <button
                v-for="opt in sortOptions"
                :key="opt.value"
                type="button"
                class="sort-tab"
                :class="{ active: sort === opt.value }"
                @click="changeSort(opt.value)"
              >{{ opt.label }}</button>
            </div>
          </div>

          <!-- 列表加载中 -->
          <MmSkeleton v-if="listLoading && !products.length" type="grid" :count="10" />

          <!-- 列表加载失败 -->
          <div v-else-if="listError" class="list-state">
            <MmError title="商品加载失败了" description="点一下重新加载" :loading="listLoading" @retry="loadProducts" />
          </div>

          <!-- 空状态 -->
          <div v-else-if="!products.length" class="list-state">
            <MmEmpty icon="box" title="这家店铺还没有上架商品" description="换个店铺逛逛吧">
              <MmButton @click="router.push('/products')">去逛全部商品</MmButton>
            </MmEmpty>
          </div>

          <!-- 商品网格 -->
          <div v-else class="mm-product-grid" :class="{ 'is-refreshing': listLoading }">
            <ProductCard v-for="p in products" :key="p.id" :product="p" />
          </div>

          <div class="mm-pagination" v-if="total > size && !listError && products.length">
            <el-pagination
              background
              :small="isMobile"
              layout="prev, pager, next"
              :pager-count="isMobile ? 5 : 7"
              :total="total"
              :page-size="size"
              :current-page="page"
              :disabled="listLoading"
              @current-change="changePage"
            />
          </div>
        </div>
      </div>
    </template>
  </div>
    <el-dialog v-model="reportVisible" title="举报店铺" width="420px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="举报原因" required>
          <el-select v-model="reportForm.reason" style="width: 100%">
            <el-option label="店铺售假" value="店铺售假" />
            <el-option label="诈骗" value="诈骗" />
            <el-option label="违禁品" value="违禁品" />
            <el-option label="服务违规" value="服务违规" />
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
</template>

<style scoped>
.shop-page {
  background: var(--mm-bg-page);
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
  min-height: 320px;
}

/* ---------------- 店铺横幅 ---------------- */
.shop-banner {
  position: relative;
  min-height: 180px;
  background: linear-gradient(120deg, var(--mm-color-primary) 0%, var(--mm-color-primary-hover) 60%, var(--mm-color-gold) 130%);
  background-size: cover;
  background-position: center;
  color: var(--mm-text-inverse);
  overflow: hidden;
}

.banner-mask {
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, var(--mm-overlay-strong), var(--mm-overlay));
}

.banner-inner {
  position: relative;
  max-width: var(--mm-page-max);
  margin: 0 auto;
  padding: var(--mm-space-5) var(--mm-space-4);
  display: flex;
  align-items: center;
  gap: var(--mm-space-4);
}

.shop-logo {
  width: 84px;
  height: 84px;
  border-radius: var(--mm-radius-lg);
  background: var(--mm-bg-card);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 40px;
  overflow: hidden;
  flex-shrink: 0;
  border: 3px solid rgba(255, 255, 255, 0.85);
  box-shadow: var(--mm-shadow-2);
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
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-1);
}

.shop-name-row h1 {
  margin: 0;
  font-size: var(--mm-font-xl);
  font-weight: 800;
}

.follow-btn {
  margin-left: auto;
  border: 1px solid rgba(255, 255, 255, 0.75);
  background: rgba(255, 255, 255, 0.14);
  color: #fff;
  border-radius: 999px;
  padding: 3px 12px;
  font-size: var(--mm-font-xs);
  cursor: pointer;
  transition: background 0.2s, color 0.2s;
}

.follow-btn:hover {
  background: rgba(255, 255, 255, 0.26);
}

.follow-btn.following {
  background: #fff;
  color: var(--mm-color-primary);
}

.follow-btn em {
  font-style: normal;
  opacity: 0.8;
  margin-left: 2px;
}

.follow-btn:disabled {
  opacity: 0.6;
  cursor: wait;
}

.self-tag,
.third-tag {
  font-size: var(--mm-font-xs);
  padding: 2px var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  font-weight: 600;
}

.self-tag {
  background: var(--mm-bg-card);
  color: var(--mm-color-primary);
}

.third-tag {
  background: var(--mm-inverse-25);
  color: var(--mm-text-inverse);
}

.shop-meta {
  font-size: var(--mm-font-xs);
  opacity: 0.92;
  margin-bottom: var(--mm-space-2);
}

.shop-announce {
  display: inline-block;
  font-size: var(--mm-font-xs);
  background: var(--mm-inverse-20);
  padding: var(--mm-space-1) var(--mm-space-3);
  border-radius: var(--mm-radius-sm);
  max-width: 100%;
}

.contact-btn {
  margin-top: var(--mm-space-3);
  --el-button-bg-color: var(--mm-bg-card);
  --el-button-border-color: var(--mm-bg-card);
  --el-button-text-color: var(--mm-color-primary);
  --el-button-hover-bg-color: var(--mm-color-primary-soft);
  --el-button-hover-border-color: var(--mm-color-primary-soft);
  --el-button-hover-text-color: var(--mm-color-primary);
}

.shop-body {
  padding-top: var(--mm-space-4);
}

.shop-intro {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
  margin-bottom: var(--mm-space-4);
}

.intro-title {
  font-weight: 800;
  font-size: var(--mm-font-md);
  color: var(--mm-text-1);
  margin-bottom: var(--mm-space-2);
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
}

.intro-title::before {
  content: '';
  width: 4px;
  height: 14px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
}

.intro-text {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  line-height: 1.7;
  white-space: pre-wrap;
}

.list-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
}

.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.list-head h2 {
  margin: 0;
  font-size: var(--mm-font-md);
  font-weight: 700;
  color: var(--mm-text-1);
}

.sort-tabs {
  display: flex;
  gap: var(--mm-space-1);
  overflow-x: auto;
  scrollbar-width: none;
  max-width: 100%;
}

.sort-tabs::-webkit-scrollbar {
  display: none;
}

.sort-tab {
  flex-shrink: 0;
  border: none;
  background: transparent;
  padding: var(--mm-space-2) var(--mm-space-3);
  min-height: var(--mm-control-h-pc);
  border-radius: var(--mm-radius-sm);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  cursor: pointer;
  white-space: nowrap;
}

.sort-tab:hover {
  color: var(--mm-color-primary);
}

.sort-tab.active {
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  font-weight: 600;
  box-shadow: 0 3px 8px rgba(var(--mm-color-primary-rgb), 0.22);
}

.list-state {
  min-height: 220px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.list-state > * {
  width: 100%;
}

.is-refreshing {
  opacity: 0.6;
  pointer-events: none;
  transition: opacity var(--mm-transition);
}

@media (max-width: 767px) {
  .banner-inner {
    padding: var(--mm-space-4) var(--mm-space-3);
    gap: var(--mm-space-3);
  }

  .shop-logo {
    width: 60px;
    height: 60px;
    font-size: 28px;
  }

  .shop-name-row h1 {
    font-size: var(--mm-font-md);
  }

  .shop-body {
    padding-top: var(--mm-space-3);
  }

  .list-card {
    padding: var(--mm-space-3);
  }

  .sort-tab {
    min-height: var(--mm-control-h);
  }
}
</style>