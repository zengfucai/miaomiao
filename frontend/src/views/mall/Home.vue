<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { mallApi } from '../../api'
import ProductCard from '../../components/ProductCard.vue'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const store = useUserStore()

const loading = ref(true)
const home = ref(null)
const keyword = ref('')

const categoryEmojis = {
  1: '📱', 2: '👗', 3: '🏠', 4: '🍜', 5: '🎁',
  101: '📱', 102: '💻', 201: '👨', 202: '👩', 301: '🧴',
  401: '🍿', 501: '🎫', 502: '💳', 503: '🛍️'
}

const categories = computed(() => {
  const roots = home.value?.categories || []
  const result = []
  for (const c of roots) {
    result.push({ ...c, emoji: c.icon || categoryEmojis[c.id] || '🛒' })
    for (const child of c.children || []) {
      result.push({ ...child, emoji: child.icon || categoryEmojis[child.id] || '✨', child: true })
    }
  }
  return result
})

const hotProducts = computed(() => home.value?.hotProducts || [])
const newProducts = computed(() => home.value?.newProducts || [])
const shops = computed(() => home.value?.shops || [])

function search (kw) {
  const q = (kw ?? keyword.value).trim()
  router.push({ path: '/products', query: q ? { keyword: q } : {} })
}

function goCategory (cat) {
  router.push({ path: '/products', query: { categoryId: cat.id } })
}

onMounted(async () => {
  try {
    home.value = await mallApi.home()
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="home">
    <section class="hero">
      <div class="hero-inner">
        <div class="hero-copy">
          <div class="hero-badge">🐱 {{ home?.siteNameEn || 'MiaoMiao Shopping' }}</div>
          <h1>{{ home?.bannerTitle || '好物与好店，都在喵喵购物' }}</h1>
          <p>{{ home?.bannerSubtitle || '平台自营 + 第三方商家 · 实体商品与虚拟卡密一站式购齐' }}</p>
          <div class="hero-search">
            <el-input
              v-model="keyword"
              size="large"
              placeholder="想找点什么？试试搜索商品名称"
              clearable
              @keyup.enter="search()"
            >
              <template #prefix><el-icon><Search /></el-icon></template>
              <template #append>
                <el-button size="large" type="primary" @click="search()">搜索</el-button>
              </template>
            </el-input>
          </div>
          <div class="hot-words" v-if="home?.hotKeywords?.length">
            <span class="hw-label">热门：</span>
            <span
              v-for="w in home.hotKeywords"
              :key="w"
              class="hw-item"
              @click="search(w)"
            >{{ w }}</span>
          </div>
        </div>
        <div class="hero-art">
          <div class="art-card art-1">🏪<span>多店铺</span></div>
          <div class="art-card art-2">🛒<span>统一购物车</span></div>
          <div class="art-card art-3">🎫<span>虚拟卡密</span></div>
          <div class="art-main">🐱</div>
        </div>
      </div>
    </section>

    <div class="mm-page home-body">
      <div class="notice-bar" v-if="home?.notice">
        <span class="notice-tag">📢 公告</span>
        <span class="notice-text">{{ home.notice }}</span>
      </div>

      <!-- 分类导航 -->
      <section class="home-section">
        <div class="section-head">
          <h2>全部分类</h2>
          <router-link to="/products" class="more-link">查看全部商品 →</router-link>
        </div>
        <div class="category-grid" v-if="categories.length">
          <div
            v-for="cat in categories"
            :key="cat.id"
            class="category-item"
            :class="{ child: cat.child }"
            @click="goCategory(cat)"
          >
            <div class="cat-emoji">{{ cat.emoji }}</div>
            <div class="cat-name">{{ cat.name }}</div>
          </div>
        </div>
        <div v-else class="mm-empty">暂无分类</div>
      </section>

      <!-- 热销好物 -->
      <section class="home-section">
        <div class="section-head">
          <h2>🔥 热销好物</h2>
          <router-link :to="{ path: '/products', query: { sort: 'sales' } }" class="more-link">更多热销 →</router-link>
        </div>
        <div v-if="hotProducts.length" class="product-grid">
          <ProductCard v-for="p in hotProducts" :key="p.id" :product="p" />
        </div>
        <div v-else class="mm-card empty-guide">
          <div class="empty-icon">🛍️</div>
          <div class="empty-title">还没有上架的商品</div>
          <div class="mm-muted">商家可在工作台上架商品；平台管理员可在自营店铺直接发布商品</div>
          <div class="empty-actions">
            <el-button type="primary" round @click="router.push(store.isLogin ? '/merchant/shops' : '/login')">
              {{ store.isLogin ? '去商家工作台' : '登录后上架商品' }}
            </el-button>
          </div>
        </div>
      </section>

      <!-- 新品尝鲜 -->
      <section class="home-section" v-if="newProducts.length">
        <div class="section-head">
          <h2>✨ 新品尝鲜</h2>
          <router-link :to="{ path: '/products', query: { sort: 'new' } }" class="more-link">更多新品 →</router-link>
        </div>
        <div class="product-grid">
          <ProductCard v-for="p in newProducts" :key="p.id" :product="p" />
        </div>
      </section>

      <!-- 精选店铺 -->
      <section class="home-section">
        <div class="section-head">
          <h2>🏪 精选店铺</h2>
          <span class="mm-muted">共 {{ shops.length }} 家营业中店铺</span>
        </div>
        <div class="shop-grid" v-if="shops.length">
          <div v-for="s in shops" :key="s.id" class="shop-card" @click="router.push(`/shops/${s.id}`)">
            <div class="shop-logo">
              <img v-if="s.logoUrl" :src="resolveFileUrl(s.logoUrl)" :alt="s.shopName" />
              <span v-else>🏪</span>
            </div>
            <div class="shop-info">
              <div class="shop-name">
                {{ s.shopName }}
                <span v-if="s.shopType === 'SELF'" class="self-tag">自营</span>
              </div>
              <div class="shop-desc">{{ s.description || s.announcement || '欢迎光临本店' }}</div>
              <div class="shop-meta">{{ s.productCount }} 件在售商品</div>
            </div>
            <span class="shop-arrow">→</span>
          </div>
        </div>
        <div v-else class="mm-empty">暂无营业中的店铺</div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.home {
  background: var(--mm-bg);
}

.hero {
  position: relative;
  background:
    radial-gradient(circle at 82% 18%, rgba(255, 255, 255, 0.36) 0, transparent 38%),
    linear-gradient(125deg, #ff7a45 0%, #ff6b35 48%, #ff9a5c 100%);
  color: #fff;
  overflow: hidden;
}

.hero-inner {
  max-width: 1200px;
  margin: 0 auto;
  padding: 44px 16px 48px;
  display: flex;
  align-items: center;
  gap: 32px;
}

.hero-copy {
  flex: 1;
  min-width: 0;
}

.hero-badge {
  display: inline-block;
  padding: 4px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.22);
  font-size: 13px;
  letter-spacing: 0.5px;
  margin-bottom: 14px;
}

.hero h1 {
  margin: 0 0 12px;
  font-size: 36px;
  line-height: 1.25;
  font-weight: 800;
  letter-spacing: 0.5px;
}

.hero p {
  margin: 0 0 22px;
  font-size: 15px;
  opacity: 0.95;
}

.hero-search {
  max-width: 560px;
}

.hero-search :deep(.el-input__wrapper) {
  border-radius: 999px 0 0 999px;
  padding-left: 18px;
  box-shadow: none;
  height: 48px;
}

.hero-search :deep(.el-input__inner) {
  font-size: 15px;
}

.hero-search :deep(.el-input-group__append) {
  border-radius: 0 999px 999px 0;
  overflow: hidden;
  background: #1f2329;
  box-shadow: -1px 0 0 0 #1f2329;
  border: none;
  padding: 0;
}

.hero-search :deep(.el-input-group__append .el-button) {
  height: 48px;
  padding: 0 28px;
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  background: transparent;
  border: none;
}

.hot-words {
  margin-top: 14px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  font-size: 13px;
}

.hw-label {
  opacity: 0.85;
}

.hw-item {
  padding: 3px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.2);
  cursor: pointer;
  transition: background 0.2s;
}

.hw-item:hover {
  background: rgba(255, 255, 255, 0.36);
}

.hero-art {
  position: relative;
  width: 300px;
  height: 210px;
  flex-shrink: 0;
}

.art-main {
  position: absolute;
  right: 70px;
  top: 30px;
  width: 150px;
  height: 150px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.92);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 84px;
  box-shadow: 0 16px 40px rgba(180, 60, 0, 0.25);
}

.art-card {
  position: absolute;
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 8px 12px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.95);
  color: #1f2329;
  font-size: 13px;
  font-weight: 600;
  box-shadow: 0 8px 20px rgba(180, 60, 0, 0.2);
  animation: float 3.6s ease-in-out infinite;
}

.art-1 {
  left: 0;
  top: 24px;
}

.art-2 {
  left: 14px;
  bottom: 18px;
  animation-delay: 0.8s;
}

.art-3 {
  right: 0;
  bottom: 30px;
  animation-delay: 1.6s;
}

@keyframes float {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-8px); }
}

.home-body {
  padding-top: 20px;
}

.notice-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
  border-radius: 12px;
  background: #fff7e8;
  border: 1px solid #ffe2b8;
  font-size: 13px;
  color: #8a5a00;
  margin-bottom: 8px;
}

.notice-tag {
  font-weight: 700;
  white-space: nowrap;
}

.notice-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.home-section {
  margin-top: 26px;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.section-head h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.01em;
}

.more-link {
  font-size: 13px;
  color: var(--mm-primary);
  font-weight: 500;
}

.more-link:hover {
  text-decoration: underline;
}

.category-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(104px, 1fr));
  gap: 12px;
}

.category-item {
  background: #fff;
  border-radius: 14px;
  padding: 16px 8px 12px;
  text-align: center;
  cursor: pointer;
  transition: transform 0.2s, box-shadow 0.2s;
  box-shadow: 0 1px 4px rgba(31, 35, 41, 0.05);
}

.category-item:hover {
  transform: translateY(-3px);
  box-shadow: 0 8px 18px rgba(255, 107, 53, 0.14);
}

.category-item.child {
  background: #fffaf7;
  border: 1px dashed #ffd6c7;
  box-shadow: none;
}

.cat-emoji {
  font-size: 28px;
  line-height: 1;
  margin-bottom: 8px;
}

.cat-name {
  font-size: 13px;
  color: var(--mm-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(215px, 1fr));
  gap: 16px;
}

.empty-guide {
  text-align: center;
  padding: 40px 20px;
}

.empty-icon {
  font-size: 48px;
  margin-bottom: 10px;
}

.empty-title {
  font-size: 16px;
  font-weight: 600;
  margin-bottom: 6px;
}

.empty-actions {
  margin-top: 16px;
}

.shop-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 14px;
}

.shop-card {
  display: flex;
  align-items: center;
  gap: 14px;
  background: #fff;
  border-radius: 14px;
  padding: 16px;
  cursor: pointer;
  box-shadow: 0 1px 4px rgba(31, 35, 41, 0.05);
  transition: transform 0.2s, box-shadow 0.2s;
}

.shop-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 8px 18px rgba(255, 107, 53, 0.12);
}

.shop-logo {
  width: 52px;
  height: 52px;
  border-radius: 14px;
  background: linear-gradient(135deg, #fff3ed, #ffe0d1);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  overflow: hidden;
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
}

.shop-name {
  font-weight: 600;
  font-size: 15px;
  margin-bottom: 4px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.self-tag {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--mm-primary);
  color: #fff;
  font-weight: 500;
}

.shop-desc {
  font-size: 13px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-bottom: 4px;
}

.shop-meta {
  font-size: 12px;
  color: var(--mm-primary);
}

.shop-arrow {
  color: var(--mm-text-secondary);
  font-size: 16px;
}

@media (max-width: 900px) {
  .hero-art {
    display: none;
  }

  .hero h1 {
    font-size: 28px;
  }
}

@media (max-width: 768px) {
  .hero-inner {
    padding: 20px 16px 24px;
  }

  .hero-badge {
    font-size: 12px;
    margin-bottom: 10px;
  }

  .hero h1 {
    font-size: 23px;
    line-height: 1.3;
    margin-bottom: 8px;
  }

  .hero p {
    font-size: 13px;
    line-height: 1.6;
    margin-bottom: 16px;
  }

  .hero-search :deep(.el-input__wrapper) {
    height: 44px;
    padding-left: 14px;
  }

  .hero-search :deep(.el-input-group__append .el-button) {
    height: 44px;
    padding: 0 18px;
    font-size: 14px;
  }

  .hot-words {
    margin-top: 10px;
    gap: 6px;
    font-size: 12px;
  }

  .hw-item {
    padding: 3px 10px;
  }

  .home-body {
    padding-top: 14px;
  }

  .notice-bar {
    align-items: flex-start;
    padding: 10px 12px;
    font-size: 12px;
    line-height: 1.6;
    gap: 8px;
  }

  .notice-text {
    white-space: normal;
  }

  .home-section {
    margin-top: 22px;
  }

  .section-head {
    margin-bottom: 10px;
  }

  .section-head h2 {
    font-size: 18px;
  }

  .category-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 8px;
  }

  .category-item {
    padding: 12px 5px 10px;
    border-radius: 14px;
  }

  .cat-emoji {
    font-size: 24px;
    margin-bottom: 5px;
  }

  .cat-name {
    font-size: 12px;
  }

  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .shop-grid {
    grid-template-columns: 1fr;
    gap: 10px;
  }

  .shop-card {
    padding: 14px;
    border-radius: 14px;
  }
}
</style>