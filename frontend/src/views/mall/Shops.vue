<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { mallApi } from '../../api'
import { resolveFileUrl } from '../../config'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmError from '../../components/ui/MmError.vue'

const router = useRouter()
const { isMobile } = useBreakpoint()
const loading = ref(true)
const error = ref(false)
const shops = ref([])

const list = computed(() => shops.value || [])

async function load () {
  loading.value = true
  error.value = false
  try {
    shops.value = (await mallApi.shops()) || []
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>

<template>
  <div class="shops-page" :class="{ mobile: isMobile }">
    <div class="page-head">
      <div>
        <h1 class="mm-title">品质好店</h1>
        <p class="mm-muted">按在售商品与销量精选的营业中店铺，点进店铺查看全部商品</p>
      </div>
      <span class="count">共 {{ list.length }} 家</span>
    </div>

    <div v-if="loading" class="mm-card"><MmSkeleton type="list" :count="6" /></div>
    <MmError v-else-if="error" title="店铺列表加载失败" @retry="load" />
    <el-empty v-else-if="!list.length" description="暂无营业中的店铺" />
    <div v-else class="shop-grid">
      <button v-for="s in list" :key="s.id" type="button" class="shop-card" @click="router.push(`/shops/${s.id}`)">
        <div class="shop-cover" :style="s.bannerUrl ? { backgroundImage: `url(${resolveFileUrl(s.bannerUrl)})` } : {}">
          <img v-if="!s.bannerUrl && s.logoUrl" :src="resolveFileUrl(s.logoUrl)" :alt="s.shopName" />
          <span v-else-if="!s.bannerUrl && !s.logoUrl">🐱</span>
        </div>
        <div class="shop-body">
          <div class="shop-name">
            <span class="logo" v-if="s.logoUrl"><img :src="resolveFileUrl(s.logoUrl)" alt="" /></span>
            <b>{{ s.shopName }}</b>
            <el-tag v-if="s.shopType === 'SELF'" size="small" type="danger" effect="plain" round>自营</el-tag>
          </div>
          <p class="desc">{{ s.description || s.announcement || '这家店铺还没有填写简介' }}</p>
          <div class="meta">
            <span>{{ s.productCount || 0 }} 件在售</span>
            <span>已售 {{ s.salesCount || 0 }}</span>
            <span v-if="Number(s.rating || 0) > 0">评分 {{ Number(s.rating).toFixed(1) }}</span>
          </div>
        </div>
      </button>
    </div>
  </div>
</template>

<style scoped>
.shops-page { padding: 20px 0 36px; }
.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 12px; margin-bottom: 16px; }
.page-head h1 { margin: 0 0 4px; }
.page-head p { margin: 0; font-size: 13px; }
.count { color: var(--mm-text-3); font-size: 13px; white-space: nowrap; }
.shop-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
.shop-card { display: flex; flex-direction: column; text-align: left; padding: 0; border: 1px solid var(--mm-border); border-radius: 14px; background: var(--mm-bg-card); overflow: hidden; cursor: pointer; transition: transform .18s ease, box-shadow .18s ease; }
.shop-card:hover { transform: translateY(-2px); box-shadow: var(--mm-shadow-hover); }
.shop-cover { height: 92px; background: linear-gradient(120deg, #fff3ea, #ffe1cf); display: flex; align-items: center; justify-content: center; font-size: 34px; background-size: cover; background-position: center; }
.shop-cover img { width: 54px; height: 54px; border-radius: 12px; object-fit: cover; background: #fff; }
.shop-body { padding: 12px 14px 14px; display: flex; flex-direction: column; gap: 7px; }
.shop-name { display: flex; align-items: center; gap: 7px; min-width: 0; }
.shop-name b { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.shop-name .logo img { width: 24px; height: 24px; border-radius: 7px; object-fit: cover; }
.desc { margin: 0; font-size: 12px; color: var(--mm-text-3); overflow: hidden; text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; min-height: 34px; }
.meta { display: flex; gap: 12px; flex-wrap: wrap; font-size: 12px; color: var(--mm-text-3); }
.mobile .shop-grid { grid-template-columns: 1fr; }
.mobile .shop-cover { height: 78px; }
</style>
