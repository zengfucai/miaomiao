<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { mallApi, catalogApi } from '../../api'
import ProductCard from '../../components/ProductCard.vue'

const route = useRoute()
const router = useRouter()

const categories = ref([])
const list = ref([])
const total = ref(0)
const loading = ref(false)

const filters = reactive({
  keyword: '',
  categoryId: '',
  sort: 'new',
  minPrice: '',
  maxPrice: '',
  page: 1,
  size: 12
})

const sortOptions = [
  { label: '综合', value: 'new' },
  { label: '销量优先', value: 'sales' },
  { label: '价格从低到高', value: 'priceAsc' },
  { label: '价格从高到低', value: 'priceDesc' }
]

const flatCategories = computed(() => {
  const result = []
  for (const root of categories.value) {
    result.push(root)
    for (const child of root.children || []) {
      result.push({ ...child, child: true })
    }
  }
  return result
})

const activeCategoryName = computed(() => {
  if (!filters.categoryId) return ''
  const c = flatCategories.value.find((x) => String(x.id) === String(filters.categoryId))
  return c ? c.name : ''
})

const currentShopName = ref('')

function syncFromRoute () {
  const q = route.query
  filters.keyword = typeof q.keyword === 'string' ? q.keyword : ''
  filters.categoryId = q.categoryId ? String(q.categoryId) : ''
  filters.sort = typeof q.sort === 'string' && q.sort ? q.sort : 'new'
  filters.minPrice = q.minPrice ? String(q.minPrice) : ''
  filters.maxPrice = q.maxPrice ? String(q.maxPrice) : ''
  filters.page = Number(q.page) > 0 ? Number(q.page) : 1
  filters.shopId = q.shopId ? String(q.shopId) : ''
}

function pushQuery (patch = {}) {
  const next = {
    ...(filters.keyword ? { keyword: filters.keyword } : {}),
    ...(filters.categoryId ? { categoryId: filters.categoryId } : {}),
    ...(filters.sort && filters.sort !== 'new' ? { sort: filters.sort } : {}),
    ...(filters.minPrice !== '' ? { minPrice: filters.minPrice } : {}),
    ...(filters.maxPrice !== '' ? { maxPrice: filters.maxPrice } : {}),
    ...(filters.shopId ? { shopId: filters.shopId } : {}),
    ...(filters.page > 1 ? { page: filters.page } : {}),
    ...patch
  }
  router.replace({ path: '/products', query: next })
}

async function load () {
  loading.value = true
  try {
    const params = { page: filters.page, size: filters.size }
    if (filters.keyword) params.keyword = filters.keyword
    if (filters.categoryId) params.categoryId = filters.categoryId
    if (filters.sort) params.sort = filters.sort
    if (filters.minPrice !== '') params.minPrice = filters.minPrice
    if (filters.maxPrice !== '') params.maxPrice = filters.maxPrice
    if (filters.shopId) params.shopId = filters.shopId
    const data = await mallApi.products(params)
    list.value = data.list || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}

function applyPrice () {
  const min = filters.minPrice === '' ? null : Number(filters.minPrice)
  const max = filters.maxPrice === '' ? null : Number(filters.maxPrice)
  if (min != null && (Number.isNaN(min) || min < 0)) {
    filters.minPrice = ''
  }
  if (max != null && (Number.isNaN(max) || max < 0)) {
    filters.maxPrice = ''
  }
  if (filters.minPrice !== '' && filters.maxPrice !== '' && Number(filters.minPrice) > Number(filters.maxPrice)) {
    const t = filters.minPrice
    filters.minPrice = filters.maxPrice
    filters.maxPrice = t
  }
  filters.page = 1
  pushQuery({ page: undefined })
}

function selectCategory (id) {
  filters.categoryId = id ? String(id) : ''
  filters.page = 1
  pushQuery({ categoryId: id || undefined, page: undefined })
}

function selectSort (sort) {
  filters.sort = sort
  filters.page = 1
  pushQuery({ sort: sort === 'new' ? undefined : sort, page: undefined })
}

function changePage (p) {
  filters.page = p
  pushQuery({ page: p > 1 ? p : undefined })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function resetAll () {
  filters.keyword = ''
  filters.categoryId = ''
  filters.sort = 'new'
  filters.minPrice = ''
  filters.maxPrice = ''
  filters.page = 1
  router.replace({ path: '/products' })
}

watch(() => route.query, () => {
  if (route.path !== '/products') return
  syncFromRoute()
  load()
}, { deep: true })

onMounted(async () => {
  syncFromRoute()
  load()
  try {
    categories.value = await catalogApi.publicCategories()
  } catch (e) {
    categories.value = []
  }
})
</script>

<template>
  <div class="mm-page product-list-page">
    <div class="list-layout">
      <!-- 分类侧栏 -->
      <aside class="cat-side">
        <div class="side-title">商品分类</div>
        <div class="cat-list">
          <div class="cat-row" :class="{ active: !filters.categoryId }" @click="selectCategory('')">
            全部分类
          </div>
          <template v-for="root in categories" :key="root.id">
            <div class="cat-row root" :class="{ active: String(root.id) === filters.categoryId }" @click="selectCategory(root.id)">
              {{ root.name }}
            </div>
            <div
              v-for="child in root.children || []"
              :key="child.id"
              class="cat-row child"
              :class="{ active: String(child.id) === filters.categoryId }"
              @click="selectCategory(child.id)"
            >
              {{ child.name }}
            </div>
          </template>
        </div>
      </aside>

      <!-- 主区域 -->
      <div class="list-main">
        <div class="mm-card filter-card">
          <div class="sort-bar">
            <span
              v-for="opt in sortOptions"
              :key="opt.value"
              class="sort-item"
              :class="{ active: filters.sort === opt.value }"
              @click="selectSort(opt.value)"
            >{{ opt.label }}</span>
            <div class="price-filter">
              <el-input v-model="filters.minPrice" placeholder="最低价" size="small" class="price-input" />
              <span class="dash">-</span>
              <el-input v-model="filters.maxPrice" placeholder="最高价" size="small" class="price-input" />
              <el-button size="small" type="primary" plain @click="applyPrice">确定</el-button>
            </div>
          </div>
          <div class="active-filters" v-if="filters.keyword || filters.categoryId || filters.minPrice !== '' || filters.maxPrice !== ''">
            <span class="af-label">当前筛选：</span>
            <el-tag v-if="filters.keyword" closable @close="filters.keyword = ''; filters.page = 1; pushQuery({ keyword: undefined, page: undefined })">
              关键词：{{ filters.keyword }}
            </el-tag>
            <el-tag v-if="filters.categoryId" closable @close="selectCategory('')">
              分类：{{ activeCategoryName || filters.categoryId }}
            </el-tag>
            <el-tag v-if="filters.minPrice !== '' || filters.maxPrice !== ''" closable @close="filters.minPrice = ''; filters.maxPrice = ''; filters.page = 1; pushQuery({ minPrice: undefined, maxPrice: undefined, page: undefined })">
              价格：{{ filters.minPrice || '不限' }} ~ {{ filters.maxPrice || '不限' }}
            </el-tag>
            <el-button text size="small" @click="resetAll">清空筛选</el-button>
          </div>
        </div>

        <!-- 移动端分类横向滚动 -->
        <div class="mobile-cats">
          <span class="mc-item" :class="{ active: !filters.categoryId }" @click="selectCategory('')">全部</span>
          <span
            v-for="root in categories"
            :key="root.id"
            class="mc-item"
            :class="{ active: String(root.id) === filters.categoryId }"
            @click="selectCategory(root.id)"
          >{{ root.name }}</span>
        </div>

        <div class="result-info">
          共找到 <b>{{ total }}</b> 件商品
          <span v-if="filters.keyword">（关键词“{{ filters.keyword }}”）</span>
        </div>

        <div v-loading="loading" class="result-area">
          <div v-if="list.length" class="product-grid">
            <ProductCard v-for="p in list" :key="p.id" :product="p" />
          </div>
          <div v-else-if="!loading" class="mm-card mm-empty">
            <div class="empty-emoji">🔍</div>
            <div>没有找到符合条件的商品</div>
            <el-button class="empty-btn" round @click="resetAll">查看全部商品</el-button>
          </div>
        </div>

        <div class="mm-pagination" v-if="total > filters.size">
          <el-pagination
            background
            layout="prev, pager, next, total"
            :total="total"
            :page-size="filters.size"
            :current-page="filters.page"
            @current-change="changePage"
          />
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.list-layout {
  display: flex;
  gap: 20px;
  align-items: flex-start;
}

.cat-side {
  width: 200px;
  flex-shrink: 0;
  background: #fff;
  border-radius: var(--mm-radius);
  padding: 16px 12px;
  box-shadow: 0 1px 4px rgba(31, 35, 41, 0.06);
  position: sticky;
  top: 84px;
}

.side-title {
  font-weight: 700;
  font-size: 15px;
  padding: 0 8px 10px;
  border-bottom: 1px solid var(--mm-border);
  margin-bottom: 8px;
}

.cat-row {
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 14px;
  color: var(--mm-text-secondary);
  cursor: pointer;
  transition: all 0.15s;
}

.cat-row:hover {
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
}

.cat-row.active {
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
  font-weight: 600;
}

.cat-row.root {
  color: var(--mm-text);
  font-weight: 600;
}

.cat-row.child {
  padding-left: 24px;
  font-size: 13px;
}

.list-main {
  flex: 1;
  min-width: 0;
}

.filter-card {
  padding: 14px 16px;
}

.sort-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.sort-item {
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 13px;
  color: var(--mm-text-secondary);
  cursor: pointer;
  transition: all 0.15s;
}

.sort-item:hover {
  color: var(--mm-primary);
}

.sort-item.active {
  color: #fff;
  background: var(--mm-primary);
  font-weight: 600;
}

.price-filter {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
}

.price-input {
  width: 86px;
}

.dash {
  color: var(--mm-text-secondary);
}

.active-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--mm-border);
}

.af-label {
  font-size: 13px;
  color: var(--mm-text-secondary);
}

.mobile-cats {
  display: none;
}

.result-info {
  margin: 14px 2px 10px;
  font-size: 13px;
  color: var(--mm-text-secondary);
}

.result-info b {
  color: var(--mm-primary);
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(210px, 1fr));
  gap: 16px;
}

.result-area {
  min-height: 220px;
}

.empty-emoji {
  font-size: 44px;
  margin-bottom: 8px;
}

.empty-btn {
  margin-top: 14px;
}

@media (max-width: 900px) {
  .cat-side {
    display: none;
  }

  .mobile-cats {
    display: flex;
    gap: 8px;
    margin: 0 -12px;
    padding: 12px 12px 2px;
    overflow-x: auto;
    white-space: nowrap;
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .mobile-cats::-webkit-scrollbar {
    display: none;
  }

  .mc-item {
    padding: 7px 14px;
    border-radius: 999px;
    background: #fff;
    font-size: 13px;
    color: var(--mm-text-secondary);
    cursor: pointer;
    flex-shrink: 0;
    border: 1px solid var(--mm-border);
    transition: all 0.18s ease;
  }

  .mc-item.active {
    color: var(--mm-primary);
    border-color: var(--mm-primary);
    background: var(--mm-primary-soft);
    font-weight: 600;
  }
}

@media (max-width: 768px) {
  .list-layout {
    flex-direction: column;
    align-items: stretch;
  }

  .list-main {
    width: 100%;
    flex: none;
  }

  .filter-card {
    padding: 12px;
    border-radius: 14px;
  }

  .sort-bar {
    gap: 6px;
  }

  .sort-item {
    padding: 6px 11px;
    font-size: 12px;
  }

  .price-filter {
    margin-left: 0;
    margin-top: 2px;
    width: 100%;
  }

  .price-input {
    flex: 1;
    width: auto;
  }

  .result-info {
    margin: 12px 2px 8px;
  }

  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }
}

@media (max-width: 480px) {
  .mobile-cats {
    margin-left: -10px;
    margin-right: -10px;
    padding-left: 10px;
    padding-right: 10px;
  }
}
</style>