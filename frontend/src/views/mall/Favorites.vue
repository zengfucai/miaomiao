<script setup>
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { personalApi } from '../../api'
import ProductCard from '../../components/ProductCard.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'
import { useBreakpoint } from '../../composables/useBreakpoint'

const { isMobile } = useBreakpoint()
const tab = ref('favorites')
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = 12
const loading = ref(false)
const error = ref(false)

const tabs = [
  { key: 'favorites', label: '我的收藏', icon: '♥' },
  { key: 'history', label: '浏览足迹', icon: '◷' }
]

function fmt (v) {
  return v ? String(v).replace('T', ' ').slice(0, 16) : ''
}

async function load () {
  loading.value = true
  error.value = false
  try {
    const res = tab.value === 'favorites'
      ? await personalApi.favorites({ page: page.value, size })
      : await personalApi.history({ page: page.value, size })
    list.value = res.list || []
    total.value = res.total || 0
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

function switchTab (key) {
  if (tab.value === key) return
  tab.value = key
  page.value = 1
  load()
}

function changePage (p) {
  page.value = p
  load()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function removeFavorite (p) {
  try {
    await personalApi.unfavorite(p.id)
    list.value = list.value.filter((x) => x.id !== p.id)
    total.value = Math.max(0, total.value - 1)
    ElMessage.success('已取消收藏')
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function clearHistory () {
  if (!list.value.length) return
  try {
    await ElMessageBox.confirm('确定清空全部浏览足迹吗？', '提示', { type: 'warning' })
  } catch (e) { return }
  try {
    await personalApi.clearHistory()
    list.value = []
    total.value = 0
    ElMessage.success('浏览足迹已清空')
  } catch (e) {
    ElMessage.error(e.message || '清空失败')
  }
}

watch(tab, () => {})
onMounted(load)
</script>

<template>
  <div class="mm-page favorites-page">
    <div class="head-row">
      <h1 class="page-title">收藏与足迹</h1>
      <MmButton
        v-if="tab === 'history' && list.length"
        size="sm"
        :disabled="loading"
        @click="clearHistory"
      >清空足迹</MmButton>
    </div>

    <div class="tabs" role="tablist">
      <button
        v-for="t in tabs"
        :key="t.key"
        type="button"
        class="tab-btn"
        :class="{ active: tab === t.key }"
        @click="switchTab(t.key)"
      >
        <span class="tab-icon" aria-hidden="true">{{ t.icon }}</span>{{ t.label }}
        <span v-if="tab === t.key && total" class="tab-count">{{ total }}</span>
      </button>
    </div>

    <MmSkeleton v-if="loading && !list.length" type="grid" :count="8" />

    <div v-else-if="error" class="state-card">
      <MmError title="加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="load" />
    </div>

    <div v-else-if="!list.length" class="state-card">
      <MmEmpty
        v-if="tab === 'favorites'"
        icon="♡"
        title="还没有收藏商品"
        description="看到喜欢的商品，点一下收藏，下次逛的时候更方便"
      >
        <MmButton type="primary" @click="$router.push('/products')">去逛逛商品</MmButton>
      </MmEmpty>
      <MmEmpty
        v-else
        icon="box"
        title="还没有浏览足迹"
        description="浏览商品后会自动记录在这里，最多保留最近 200 条"
      >
        <MmButton type="primary" @click="$router.push('/products')">去逛逛商品</MmButton>
      </MmEmpty>
    </div>

    <template v-else>
      <div class="mm-product-grid fav-grid" :class="{ refreshing: loading }">
        <div v-for="p in list" :key="p.id" class="fav-item">
          <ProductCard :product="p" />
          <button
            v-if="tab === 'favorites'"
            type="button"
            class="remove-btn"
            aria-label="取消收藏"
            @click.stop="removeFavorite(p)"
          >×</button>
          <span v-else class="viewed-at">{{ fmt(p.viewedAt) }}</span>
        </div>
      </div>

      <div v-if="total > size" class="pager">
        <el-pagination
          background
          layout="prev, pager, next"
          :small="isMobile"
          :pager-count="isMobile ? 5 : 7"
          :total="total"
          :page-size="size"
          :current-page="page"
          :disabled="loading"
          @current-change="changePage"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.favorites-page {
  padding-top: var(--mm-space-4);
}

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-3);
}

.page-title {
  margin: 0;
  font-size: var(--mm-font-xl);
  color: var(--mm-text-1);
}

.tabs {
  display: flex;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-4);
  background: var(--mm-bg-card);
  padding: var(--mm-space-2);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
}

.tab-btn {
  flex: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: var(--mm-control-h);
  border: none;
  border-radius: var(--mm-radius-sm);
  background: transparent;
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  cursor: pointer;
  transition: all var(--mm-transition);
}

.tab-btn.active {
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  box-shadow: 0 4px 12px rgba(var(--mm-color-primary-rgb), 0.22);
}

.tab-icon {
  font-size: 16px;
}

.tab-count {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: var(--mm-radius-pill);
  background: rgba(255, 255, 255, 0.26);
  color: #fff;
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  min-height: 260px;
}

.fav-grid {
  transition: opacity var(--mm-transition);
}

.fav-grid.refreshing {
  opacity: 0.6;
}

.fav-item {
  position: relative;
  min-width: 0;
}

.remove-btn {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 2;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: none;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
}

.remove-btn:hover {
  background: var(--mm-color-primary);
}

.viewed-at {
  position: absolute;
  right: 8px;
  top: 8px;
  bottom: auto;
  padding: 2px 6px;
  border-radius: 6px;
  background: rgba(0, 0, 0, .55);
  color: #fff;
  z-index: 2;
  padding: 2px 8px;
  border-radius: var(--mm-radius-pill);
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 11px;
  pointer-events: none;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: var(--mm-space-5);
}
@media (max-width: 767px) {
  .favorites-page { padding-top: var(--mm-space-3); }
  .head-row { margin-bottom: var(--mm-space-3); }
  .page-title { font-size: var(--mm-font-lg); }
  .tabs { border-radius: var(--mm-radius-lg); margin-bottom: var(--mm-space-3); }
  .tab-btn { min-height: var(--mm-control-h); font-size: var(--mm-font-sm); }
  .fav-grid { gap: var(--mm-space-2); }
  .remove-btn { width: 32px; height: 32px; top: 6px; right: 6px; }
  .viewed-at { top: 6px; right: 6px; }
  .pager { margin-top: var(--mm-space-4); }
}
</style>
