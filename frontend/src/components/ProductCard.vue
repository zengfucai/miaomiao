<script setup>
import { resolveFileUrl } from '../config'
import { computed } from 'vue'
import { useRouter } from 'vue-router'

const props = defineProps({
  product: { type: Object, required: true }
})

const router = useRouter()

const priceText = computed(() => {
  const min = props.product.minPrice ?? minOfSkus.value
  const max = props.product.maxPrice ?? maxOfSkus.value
  if (min == null) return '暂无报价'
  if (max == null || Number(max) === Number(min)) return `¥${Number(min).toFixed(2)}`
  return `¥${Number(min).toFixed(2)} 起`
})

const minOfSkus = computed(() => {
  const prices = (props.product.skus || []).map((s) => Number(s.price)).filter((n) => !Number.isNaN(n))
  return prices.length ? Math.min(...prices) : null
})
const maxOfSkus = computed(() => {
  const prices = (props.product.skus || []).map((s) => Number(s.price)).filter((n) => !Number.isNaN(n))
  return prices.length ? Math.max(...prices) : null
})

const isVirtual = computed(() => props.product.productType === 'VIRTUAL')

function goDetail () {
  router.push(`/products/${props.product.id}`)
}
</script>

<template>
  <div class="product-card" @click="goDetail">
    <div class="pc-cover">
      <img v-if="product.mainImage" :src="resolveFileUrl(product.mainImage)" :alt="product.name" loading="lazy" />
      <div v-else class="pc-cover-placeholder">🐱</div>
      <span v-if="isVirtual" class="pc-badge">虚拟</span>
    </div>
    <div class="pc-body">
      <div class="pc-name" :title="product.name">{{ product.name }}</div>
      <div class="pc-sub" :title="product.subtitle">{{ product.subtitle || '喵喵精选好物' }}</div>
      <div class="pc-footer">
        <span class="pc-price">{{ priceText }}</span>
        <span class="pc-sales">已售 {{ product.salesCount || 0 }}</span>
      </div>
      <div class="pc-shop" v-if="product.shopName">🏪 {{ product.shopName }}</div>
    </div>
  </div>
</template>

<style scoped>
.product-card {
  background: #fff;
  border-radius: 14px;
  overflow: hidden;
  box-shadow: 0 1px 4px rgba(31, 35, 41, 0.06);
  cursor: pointer;
  transition: transform 0.2s, box-shadow 0.2s;
  display: flex;
  flex-direction: column;
}

.product-card:hover {
  transform: translateY(-4px);
  box-shadow: 0 10px 24px rgba(255, 107, 53, 0.14);
}

.pc-cover {
  position: relative;
  aspect-ratio: 1 / 1;
  background: linear-gradient(135deg, #fff3ed 0%, #ffe6dc 100%);
  overflow: hidden;
}

.pc-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.pc-cover-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 56px;
  opacity: 0.55;
}

.pc-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  color: #fff;
  background: linear-gradient(135deg, #ff8f66, #ff6b35);
}

.pc-body {
  padding: 12px 14px 14px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1;
}

.pc-name {
  font-size: 14px;
  font-weight: 600;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 40px;
}

.pc-sub {
  font-size: 12px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.pc-footer {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-top: auto;
}

.pc-price {
  color: var(--mm-primary);
  font-weight: 700;
  font-size: 18px;
}

.pc-sales {
  font-size: 12px;
  color: var(--mm-text-secondary);
}

.pc-shop {
  font-size: 12px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>