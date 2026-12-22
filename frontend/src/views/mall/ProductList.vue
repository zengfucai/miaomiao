<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { mallApi, catalogApi, personalApi } from '../../api'
import ProductCard from '../../components/ProductCard.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'
import { useBreakpoint } from '../../composables/useBreakpoint'

const route = useRoute()
const router = useRouter()
const { isMobile } = useBreakpoint()

const categories = ref([])
const shops = ref([])
const list = ref([])
const total = ref(0)
const loading = ref(false)
const error = ref(false)
const drawerOpen = ref(false)
const expandedCats = ref(new Set())
let loadSeq = 0

const filters = reactive({
  keyword: '',
  categoryId: '',
  sort: 'new',
  minPrice: '',
  maxPrice: '',
  shopId: '',
  inStock: false,
  page: 1,
  size: 12
})

const sortTabs = [
  { label: '综合', value: 'new' },
  { label: '销量', value: 'sales' }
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

function categoryCount (cat) {
  if (cat.productCount != null) return cat.productCount
  if (cat.children?.length) return cat.children.length
  return 0
}
function toggleCat (id) {
  const next = new Set(expandedCats.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedCats.value = next
}

const activeCategoryName = computed(() => {
  if (!filters.categoryId) return ''
  const c = flatCategories.value.find((x) => String(x.id) === String(filters.categoryId))
  return c ? c.name : ''
})

const hasActiveFilters = computed(() => {
  return Boolean(filters.keyword || filters.categoryId || filters.shopId || filters.inStock || filters.minPrice !== '' || filters.maxPrice !== '')
})

const activeFilterCount = computed(() => {
  let n = 0
  if (filters.keyword) n++
  if (filters.categoryId) n++
  if (filters.shopId) n++
  if (filters.inStock) n++
  if (filters.minPrice !== '' || filters.maxPrice !== '') n++
  return n
})

const priceSortMode = computed(() => {
  if (filters.sort === 'priceAsc') return 'asc'
  if (filters.sort === 'priceDesc') return 'desc'
  return ''
})

function syncFromRoute () {
  const q = route.query
  filters.keyword = typeof q.keyword === 'string' ? q.keyword : ''
  filters.categoryId = q.categoryId ? String(q.categoryId) : ''
  filters.sort = typeof q.sort === 'string' && q.sort ? q.sort : 'new'
  filters.minPrice = q.minPrice ? String(q.minPrice) : ''
  filters.maxPrice = q.maxPrice ? String(q.maxPrice) : ''
  filters.page = Number(q.page) > 0 ? Number(q.page) : 1
  filters.shopId = q.shopId ? String(q.shopId) : ''
  filters.inStock = q.inStock === '1'
}

function pushQuery (patch = {}) {
  const next = {
    ...(filters.keyword ? { keyword: filters.keyword } : {}),
    ...(filters.categoryId ? { categoryId: filters.categoryId } : {}),
    ...(filters.sort && filters.sort !== 'new' ? { sort: filters.sort } : {}),
    ...(filters.minPrice !== '' ? { minPrice: filters.minPrice } : {}),
    ...(filters.maxPrice !== '' ? { maxPrice: filters.maxPrice } : {}),
    ...(filters.shopId ? { shopId: filters.shopId } : {}),
    ...(filters.inStock ? { inStock: '1' } : {}),
    ...(filters.page > 1 ? { page: filters.page } : {}),
    ...patch
  }
  router.replace({ path: '/products', query: next })
}

async function load () {
  const seq = ++loadSeq
  loading.value = true
  error.value = false
  try {
    const params = { page: filters.page, size: filters.size }
    if (filters.keyword) params.keyword = filters.keyword
    if (filters.categoryId) params.categoryId = filters.categoryId
    if (filters.sort) params.sort = filters.sort
    if (filters.minPrice !== '') params.minPrice = filters.minPrice
    if (filters.maxPrice !== '') params.maxPrice = filters.maxPrice
    if (filters.shopId) params.shopId = filters.shopId
    if (filters.inStock) params.inStock = true
    const data = await mallApi.products(params)
    if (filters.keyword) personalApi.logSearch(filters.keyword).catch(() => {})
    if (seq !== loadSeq) return
    const raw = data.list || []
    const filtered = raw.filter((p) => !String(p.name || '').includes('测试'))
    list.value = filtered
    total.value = Math.max(0, Number(data.total || 0) - (raw.length - filtered.length))
  } catch (e) {
    if (seq === loadSeq) error.value = true
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

function normalizePrice () {
  if (filters.minPrice !== '' && (Number.isNaN(Number(filters.minPrice)) || Number(filters.minPrice) < 0)) {
    filters.minPrice = ''
  }
  if (filters.maxPrice !== '' && (Number.isNaN(Number(filters.maxPrice)) || Number(filters.maxPrice) < 0)) {
    filters.maxPrice = ''
  }
  if (filters.minPrice !== '' && filters.maxPrice !== '' && Number(filters.minPrice) > Number(filters.maxPrice)) {
    ElMessage.warning('最低价不能高于最高价，请调整价格区间')
    return false
  }
  return true
}

function applyPrice () {
  if (!normalizePrice()) return
  filters.page = 1
  pushQuery({
    page: undefined,
    minPrice: filters.minPrice !== '' ? filters.minPrice : undefined,
    maxPrice: filters.maxPrice !== '' ? filters.maxPrice : undefined
  })
}

function pickPrice (min, max) {
  filters.minPrice = min === null ? '' : String(min)
  filters.maxPrice = max === null ? '' : String(max)
  applyPrice()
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

function togglePriceSort () {
  selectSort(filters.sort === 'priceAsc' ? 'priceDesc' : 'priceAsc')
}

function changePage (p) {
  filters.page = p
  pushQuery({ page: p > 1 ? p : undefined })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function clearPrice () {
  filters.minPrice = ''
  filters.maxPrice = ''
  filters.page = 1
  pushQuery({ minPrice: undefined, maxPrice: undefined, page: undefined })
}

function clearKeyword () {
  filters.keyword = ''
  filters.page = 1
  pushQuery({ keyword: undefined, page: undefined })
}

function resetAll () {
  filters.keyword = ''
  filters.categoryId = ''
  filters.sort = 'new'
  filters.minPrice = ''
  filters.maxPrice = ''
  filters.shopId = ''
  filters.inStock = false
  filters.page = 1
  router.replace({ path: '/products' })
}

function confirmDrawer () {
  if (!normalizePrice()) return
  filters.page = 1
  pushQuery({
    page: undefined,
    categoryId: filters.categoryId || undefined,
    minPrice: filters.minPrice !== '' ? filters.minPrice : undefined,
    maxPrice: filters.maxPrice !== '' ? filters.maxPrice : undefined,
    shopId: filters.shopId || undefined,
    inStock: filters.inStock ? '1' : undefined
  })
  drawerOpen.value = false
}

function resetDrawer () {
  filters.categoryId = ''
  filters.minPrice = ''
  filters.maxPrice = ''
  filters.shopId = ''
  filters.inStock = false
  filters.page = 1
  pushQuery({ categoryId: undefined, minPrice: undefined, maxPrice: undefined, shopId: undefined, inStock: undefined, page: undefined })
  drawerOpen.value = false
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
  try {
    shops.value = await mallApi.shops()
  } catch (e) {
    shops.value = []
  }
  if (filters.keyword) personalApi.logSearch(filters.keyword).catch(() => {})
})
</script>

<template>
  <div class="mm-page product-list-page">
    <!-- 手机端排序条 + 筛选入口 -->
    <div v-if="isMobile" class="mobile-topbar">
      <div class="sort-tabs" role="tablist">
        <button
          v-for="tab in sortTabs"
          :key="tab.value"
          type="button"
          class="sort-tab"
          :class="{ active: filters.sort === tab.value }"
          @click="selectSort(tab.value)"
        >{{ tab.label }}</button>
        <button
          type="button"
          class="sort-tab"
          :class="{ active: priceSortMode }"
          @click="togglePriceSort"
        >
          价格
          <span class="sort-arrows" aria-hidden="true">
            <i :class="{ on: priceSortMode === 'asc' }">▲</i>
            <i :class="{ on: priceSortMode === 'desc' }">▼</i>
          </span>
        </button>
      </div>
      <button type="button" class="filter-entry" @click="drawerOpen = true">
        <van-icon name="filter-o" />
        <span>筛选</span>
        <span v-if="activeFilterCount" class="filter-count">{{ activeFilterCount }}</span>
      </button>
    </div>

    <div class="list-layout">
      <!-- PC 端侧边筛选 -->
      <aside v-if="!isMobile" class="filter-side">
        <div class="side-card">
          <div class="side-title">商品分类</div>
          <div class="cat-list">
            <button
              type="button"
              class="cat-row"
              :class="{ active: !filters.categoryId }"
              @click="selectCategory('')"
            >全部分类</button>
            <template v-for="root in categories" :key="root.id">
              <div class="cat-root-row">
                <button
                  type="button"
                  class="cat-row root"
                  :class="{ active: String(root.id) === filters.categoryId }"
                  @click="selectCategory(root.id)"
                >{{ root.name }}</button>
                <span class="cat-count">{{ categoryCount(root) }}</span>
                <button
                  v-if="(root.children || []).length"
                  type="button"
                  class="cat-toggle"
                  :class="{ open: expandedCats.has(root.id) }"
                  :aria-expanded="expandedCats.has(root.id)"
                  @click="toggleCat(root.id)"
                ><van-icon name="arrow-down" size="12" /></button>
              </div>
              <template v-if="expandedCats.has(root.id)">
                <button
                  v-for="child in root.children || []"
                  :key="child.id"
                  type="button"
                  class="cat-row child"
                  :class="{ active: String(child.id) === filters.categoryId }"
                  @click="selectCategory(child.id)"
                >{{ child.name }}<span class="cat-count">{{ categoryCount(child) }}</span></button>
              </template>
            </template>
          </div>
        </div>

        <div class="side-card">
          <div class="side-title">价格区间（元）</div>
          <div class="price-range">
            <el-input v-model="filters.minPrice" placeholder="最低价" @keyup.enter="applyPrice" />
            <span class="range-dash">—</span>
            <el-input v-model="filters.maxPrice" placeholder="最高价" @keyup.enter="applyPrice" />
          </div>
          <MmButton type="primary" block :disabled="loading" @click="applyPrice">确定</MmButton>
          <div class="price-quick">
            <button type="button" class="quick-chip" @click="pickPrice(0, 50)">0-50</button>
            <button type="button" class="quick-chip" @click="pickPrice(50, 100)">50-100</button>
            <button type="button" class="quick-chip" @click="pickPrice(100, 300)">100-300</button>
            <button type="button" class="quick-chip" @click="pickPrice(300, null)">300以上</button>
          </div>
        </div>

        <div class="side-card">
          <div class="side-title">店铺与库存</div>
          <el-select
            v-model="filters.shopId"
            clearable
            placeholder="全部店铺"
            style="width: 100%"
            @change="filters.page = 1; pushQuery({ shopId: filters.shopId || undefined, page: undefined })"
          >
            <el-option v-for="s in shops" :key="s.id" :label="s.shopName" :value="String(s.id)" />
          </el-select>
          <button
            type="button"
            class="stock-toggle"
            :class="{ active: filters.inStock }"
            @click="filters.inStock = !filters.inStock; filters.page = 1; pushQuery({ inStock: filters.inStock ? '1' : undefined, page: undefined })"
          >
            <span class="stock-check">{{ filters.inStock ? '✓' : '' }}</span>
            仅看有货商品
          </button>
        </div>
      </aside>

      <!-- 主区域 -->
      <div class="list-main">
        <!-- PC 端排序条 -->
        <div v-if="!isMobile" class="list-toolbar">
          <div class="sort-tabs" role="tablist">
            <button
              v-for="tab in sortTabs"
              :key="tab.value"
              type="button"
              class="sort-tab"
              :class="{ active: filters.sort === tab.value }"
              @click="selectSort(tab.value)"
            >{{ tab.label }}</button>
            <button
              type="button"
              class="sort-tab"
              :class="{ active: priceSortMode }"
              @click="togglePriceSort"
            >
              价格
              <span class="sort-arrows" aria-hidden="true">
                <i :class="{ on: priceSortMode === 'asc' }">▲</i>
                <i :class="{ on: priceSortMode === 'desc' }">▼</i>
              </span>
            </button>
          </div>
          <div v-if="!loading" class="result-info">
            共 <b>{{ total }}</b> 件商品
            <span v-if="filters.keyword">（关键词“{{ filters.keyword }}”）</span>
          </div>
        </div>

        <!-- 已选筛选 -->
        <div v-if="hasActiveFilters" class="active-filters">
          <span class="af-label">已选：</span>
          <button v-if="filters.keyword" type="button" class="af-chip" @click="clearKeyword">
            关键词：{{ filters.keyword }} <span aria-hidden="true">×</span>
          </button>
          <button v-if="filters.categoryId" type="button" class="af-chip" @click="selectCategory('')">
            分类：{{ activeCategoryName || filters.categoryId }} <span aria-hidden="true">×</span>
          </button>
          <button v-if="filters.minPrice !== '' || filters.maxPrice !== ''" type="button" class="af-chip" @click="clearPrice">
            价格：{{ filters.minPrice || '不限' }} ~ {{ filters.maxPrice || '不限' }} <span aria-hidden="true">×</span>
          </button>
          <button v-if="filters.shopId" type="button" class="af-chip" @click="filters.shopId = ''; filters.page = 1; pushQuery({ shopId: undefined, page: undefined })">
            店铺：{{ shops.find(s => String(s.id) === filters.shopId)?.shopName || filters.shopId }} <span aria-hidden="true">×</span>
          </button>
          <button v-if="filters.inStock" type="button" class="af-chip" @click="filters.inStock = false; filters.page = 1; pushQuery({ inStock: undefined, page: undefined })">
            仅看有货 <span aria-hidden="true">×</span>
          </button>
          <button type="button" class="af-clear" @click="resetAll">清空筛选</button>
        </div>

        <div v-if="isMobile && !loading" class="result-info mobile-result">
          共 <b>{{ total }}</b> 件商品
          <span v-if="filters.keyword">（关键词“{{ filters.keyword }}”）</span>
        </div>

        <!-- 加载中：骨架屏 -->
        <MmSkeleton v-if="loading" type="grid" :count="10" />

        <!-- 加载失败：错误重试 -->
        <div v-else-if="error" class="state-card">
          <MmError :loading="loading" @retry="load" />
        </div>

        <!-- 正常 / 空状态 -->
        <template v-else>
          <div v-if="list.length" class="mm-product-grid" :class="{ 'is-refreshing': loading }">
            <ProductCard v-for="p in list" :key="p.id" :product="p" />
          </div>
          <div v-else class="state-card">
            <MmEmpty
              icon="search"
              title="没有找到符合条件的商品"
              description="换个关键词，或者清空筛选条件再看看"
            >
              <MmButton type="primary" @click="resetAll">查看全部商品</MmButton>
            </MmEmpty>
          </div>

          <div class="mm-pagination" v-if="total > filters.size">
            <el-pagination
              background
              :small="isMobile"
              layout="prev, pager, next"
              :pager-count="isMobile ? 5 : 7"
              :total="total"
              :page-size="filters.size"
              :current-page="filters.page"
              :disabled="loading"
              @current-change="changePage"
            />
          </div>
        </template>
      </div>
    </div>

    <!-- 手机端筛选抽屉（Vant 底部弹层） -->
    <van-popup
      v-model:show="drawerOpen"
      position="bottom"
      round
      teleport="body"
      class="filter-popup"
      :style="{ maxHeight: '82vh' }"
    >
      <div class="fp-head">
        <span class="fp-title">筛选</span>
        <button type="button" class="fp-close" aria-label="关闭筛选" @click="drawerOpen = false">
          <van-icon name="cross" size="20" />
        </button>
      </div>

      <div class="fp-body">
        <div class="fp-section-title">商品分类</div>
        <div class="fp-chips">
          <button
            type="button"
            class="fp-chip"
            :class="{ active: !filters.categoryId }"
            @click="filters.categoryId = ''"
          >全部</button>
          <button
            v-for="cat in flatCategories"
            :key="cat.id"
            type="button"
            class="fp-chip"
            :class="{ active: String(cat.id) === filters.categoryId, child: cat.child }"
            @click="filters.categoryId = String(cat.id)"
          >{{ cat.name }}</button>
        </div>

        <div class="fp-section-title">店铺</div>
        <div class="fp-chips">
          <button type="button" class="fp-chip" :class="{ active: !filters.shopId }" @click="filters.shopId = ''">全部店铺</button>
          <button
            v-for="s in shops"
            :key="s.id"
            type="button"
            class="fp-chip"
            :class="{ active: String(s.id) === filters.shopId }"
            @click="filters.shopId = String(s.id)"
          >{{ s.shopName }}</button>
        </div>

        <div class="fp-section-title">库存</div>
        <div class="fp-chips">
          <button type="button" class="fp-chip" :class="{ active: !filters.inStock }" @click="filters.inStock = false">全部</button>
          <button type="button" class="fp-chip" :class="{ active: filters.inStock }" @click="filters.inStock = true">仅看有货</button>
        </div>

        <div class="fp-section-title">价格区间（元）</div>
        <div class="fp-price">
          <van-field
            v-model="filters.minPrice"
            type="digit"
            placeholder="最低价"
            input-align="center"
          />
          <span class="range-dash">—</span>
          <van-field
            v-model="filters.maxPrice"
            type="digit"
            placeholder="最高价"
            input-align="center"
          />
        </div>
      </div>

      <div class="fp-foot">
        <MmButton block @click="resetDrawer">重置</MmButton>
        <MmButton type="primary" block :disabled="loading" @click="confirmDrawer">确定</MmButton>
      </div>
    </van-popup>
  </div>
</template>

<style scoped>
.product-list-page {
  padding-top: var(--mm-space-4);
}

.mobile-topbar {
  position: sticky;
  top: 96px;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-3);
}

.list-layout {
  display: flex;
  gap: var(--mm-space-4);
  align-items: flex-start;
}

/* ---------------- PC 侧边筛选 ---------------- */
.filter-side {
  width: 208px;
  flex-shrink: 0;
  position: sticky;
  top: calc(var(--mm-header-h) + var(--mm-space-4));
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
}

.side-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-4);
  box-shadow: var(--mm-shadow-1);
}

.side-title {
  font-size: var(--mm-font-sm);
  font-weight: 700;
  color: var(--mm-text-1);
  padding-bottom: var(--mm-space-2);
  border-bottom: 1px solid var(--mm-border);
  margin-bottom: var(--mm-space-2);
}

.cat-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cat-row {
  border: none;
  background: transparent;
  text-align: left;
  width: 100%;
  padding: var(--mm-space-2) var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  cursor: pointer;
  min-height: var(--mm-control-h-pc);
  transition: color var(--mm-transition), background-color var(--mm-transition);
}

.cat-row:hover {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.cat-row.active {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  font-weight: 600;
}

.cat-row.root {
  color: var(--mm-text-1);
  font-weight: 600;
}

.cat-row.child {
  padding-left: var(--mm-space-5);
  font-size: var(--mm-font-xs);
}

.price-range {
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  margin-bottom: var(--mm-space-2);
}

.range-dash {
  color: var(--mm-text-3);
  flex-shrink: 0;
}

.price-quick {
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-1);
  margin-top: var(--mm-space-3);
}

.quick-chip {
  border: 1px solid var(--mm-border);
  background: var(--mm-bg-card);
  color: var(--mm-text-2);
  font-size: var(--mm-font-xs);
  padding: 2px var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  cursor: pointer;
  min-height: var(--mm-control-h-sm);
}

.quick-chip:hover {
  border-color: var(--mm-color-primary);
  color: var(--mm-color-primary);
}

/* ---------------- 主区域 ---------------- */
.list-main {
  flex: 1;
  min-width: 0;
}

.list-toolbar {
  position: sticky;
  top: var(--mm-header-h);
  z-index: 8;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-2) var(--mm-space-4);
  margin-bottom: var(--mm-space-3);
  box-shadow: var(--mm-shadow-1);
}

.sort-tabs {
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  flex: 1;
  min-width: 0;
}

.sort-tab {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 2px;
  border: none;
  background: transparent;
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  font-weight: 500;
  padding: var(--mm-space-2) var(--mm-space-3);
  min-height: var(--mm-control-h-pc);
  border-radius: var(--mm-radius-sm);
  cursor: pointer;
  white-space: nowrap;
}

.sort-tab.active {
  color: var(--mm-color-primary);
  font-weight: 600;
  background: var(--mm-color-primary-soft);
}

.sort-arrows {
  display: inline-flex;
  flex-direction: column;
  line-height: 0.7;
  font-size: 8px;
}

.sort-arrows i {
  font-style: normal;
  color: var(--mm-text-3);
}

.sort-arrows i.on {
  color: var(--mm-color-primary);
}

.result-info {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  white-space: nowrap;
}

.result-info b {
  color: var(--mm-color-primary);
  font-size: var(--mm-font-sm);
}

.mobile-result {
  margin-bottom: var(--mm-space-3);
  padding: 0 var(--mm-space-1);
}

/* 已选筛选 */
.active-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-3);
  font-size: var(--mm-font-xs);
}

.af-label {
  color: var(--mm-text-3);
}

.af-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-1);
  border: none;
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
  font-size: var(--mm-font-xs);
  padding: var(--mm-space-1) var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  cursor: pointer;
}

.af-clear {
  border: none;
  background: transparent;
  color: var(--mm-text-3);
  font-size: var(--mm-font-xs);
  cursor: pointer;
  padding: var(--mm-space-1) var(--mm-space-2);
  text-decoration: underline;
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
}

.is-refreshing {
  opacity: 0.6;
  pointer-events: none;
  transition: opacity var(--mm-transition);
}

/* ---------------- 手机端 ---------------- */
.filter-entry {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-1);
  height: var(--mm-control-h);
  padding: 0 var(--mm-space-3);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-bg-card);
  color: var(--mm-text-1);
  font-size: var(--mm-font-sm);
  font-weight: 500;
  flex-shrink: 0;
  cursor: pointer;
  position: relative;
}

.filter-entry:active {
  background: var(--mm-bg-subtle);
}

.filter-count {
  min-width: 18px;
  height: 18px;
  padding: 0 var(--mm-space-1);
  border-radius: var(--mm-radius-pill);
  background: var(--mm-color-primary);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  line-height: 18px;
  text-align: center;
}

@media (max-width: 767px) {
  .mobile-topbar {
    top: 100px;
    background: var(--mm-bg-page);
    padding: var(--mm-space-1) 0;
  }

  .mobile-topbar .sort-tabs {
    background: var(--mm-bg-card);
    border-radius: var(--mm-radius-sm);
    padding: var(--mm-space-1);
    box-shadow: var(--mm-shadow-1);
  }

  .mobile-topbar .sort-tab {
    flex: 1;
    min-height: var(--mm-control-h);
    padding: var(--mm-space-1) var(--mm-space-2);
    font-size: var(--mm-font-sm);
  }
}

/* 筛选抽屉 */
:global(.filter-popup) {
  display: flex;
  flex-direction: column;
}

.fp-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--mm-space-4) var(--mm-space-4) var(--mm-space-2);
  border-bottom: 1px solid var(--mm-border);
}

.fp-title {
  font-size: var(--mm-font-md);
  font-weight: 700;
  color: var(--mm-text-1);
}

.fp-close {
  width: var(--mm-control-h);
  height: var(--mm-control-h);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: none;
  background: transparent;
  color: var(--mm-text-2);
  cursor: pointer;
}

.fp-body {
  flex: 1;
  overflow-y: auto;
  padding: var(--mm-space-4);
}

.fp-section-title {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
  margin-bottom: var(--mm-space-2);
}

.fp-section-title:not(:first-child) {
  margin-top: var(--mm-space-5);
}

.fp-chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
}

.fp-chip {
  border: 1px solid var(--mm-border);
  background: var(--mm-bg-subtle);
  color: var(--mm-text-1);
  font-size: var(--mm-font-sm);
  padding: 0 var(--mm-space-4);
  min-height: var(--mm-control-h);
  border-radius: var(--mm-radius-sm);
  cursor: pointer;
}

.fp-chip.child {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.fp-chip.active {
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
  font-weight: 600;
}

.fp-price {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
}

.fp-price :deep(.van-field) {
  background: var(--mm-bg-subtle);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-2) var(--mm-space-3);
  min-height: var(--mm-control-h);
}

.fp-foot {
  display: flex;
  gap: var(--mm-space-3);
  padding: var(--mm-space-3) var(--mm-space-4) calc(var(--mm-space-4) + env(safe-area-inset-bottom));
  border-top: 1px solid var(--mm-border);
}

.fp-foot > * {
  flex: 1;
}

.shop-filter-select {
  width: 100%;
}

.stock-toggle {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin-top: var(--mm-space-3);
  width: 100%;
  min-height: var(--mm-control-h-pc);
  padding: var(--mm-space-2);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-bg-card);
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  cursor: pointer;
}

.stock-toggle.active {
  color: var(--mm-color-primary);
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.stock-check {
  width: 18px;
  height: 18px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid currentColor;
  border-radius: 4px;
  font-size: 12px;
  line-height: 1;
}

.cat-root-row { display: flex; align-items: center; gap: 4px; }
.cat-root-row .cat-row { flex: 1; min-width: 0; }
.cat-count { font-size: 11px; color: var(--mm-text-3); flex-shrink: 0; }
.cat-toggle { border: 0; background: transparent; color: var(--mm-text-3); width: 24px; height: 24px; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; transition: transform .2s; }
.cat-toggle.open { transform: rotate(180deg); }
.cat-row.root { font-weight: 700; }
.cat-row.child { display: flex; align-items: center; justify-content: space-between; padding-left: 26px; }

</style>
