<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { resolveFileUrl } from '../config'
import MmPrice from './ui/MmPrice.vue'

/**
 * 共享商品卡：
 * - 封面统一 1:1 比例，图片懒加载 loading="lazy"，加载失败或缺失时显示占位
 * - 价格用 MmPrice 突出，销量 / 店铺信息弱化为小号灰字
 */
const props = defineProps({
  product: { type: Object, required: true }
})

const router = useRouter()
const imgFailed = ref(false)

const minPrice = computed(() => {
  if (props.product.minPrice != null) return props.product.minPrice
  const prices = (props.product.skus || []).map((s) => Number(s.price)).filter((n) => !Number.isNaN(n))
  return prices.length ? Math.min(...prices) : null
})

const hasPriceRange = computed(() => {
  const max = props.product.maxPrice
  if (max == null || minPrice.value == null) return false
  return Number(max) > Number(minPrice.value)
})

const isVirtual = computed(() => props.product.productType === 'VIRTUAL')
const freightLabel = computed(() => {
  if (isVirtual.value) return '虚拟发货'
  return props.product.freightLabel || '运费待确认'
})
const hasImage = computed(() => props.product.mainImage && !imgFailed.value)

function goDetail () {
  router.push(`/products/${props.product.id}`)
}
</script>

<template>
  <article class="product-card" tabindex="0" role="link" @click="goDetail" @keyup.enter="goDetail">
    <div class="pc-cover">
      <img
        v-if="hasImage"
        :src="resolveFileUrl(product.mainImage)"
        :alt="product.name"
        loading="lazy"
        decoding="async"
        @error="imgFailed = true"
      />
      <div v-else class="pc-cover-placeholder" aria-hidden="true">🐱</div>
      <div class="pc-tags"><span class="pc-badge" :class="{ 'pc-badge--ship': freightLabel === '包邮' }">{{ freightLabel }}</span><span class="pc-badge pc-badge--safe">正品保障</span></div>
    </div>
    <div class="pc-body">
      <h3 class="pc-name" :title="product.name">{{ product.name }}</h3>
      <div class="pc-footer">
        <MmPrice
          :value="minPrice"
          size="md"
          :suffix="hasPriceRange ? '起' : ''"
        />
        <span class="pc-sales"><span v-if="product.goodRate != null" class="pc-rating">好评率 {{ Number(product.goodRate).toFixed(0) }}%</span> 已售 {{ product.salesCount || 0 }}</span>
      </div>
      <div v-if="product.shopName" class="pc-shop">{{ product.shopName }}</div>
    </div>
  </article>
</template>

<style scoped>
.product-card {
  position: relative;
  background: var(--mm-bg-card);
  border: 1px solid transparent;
  border-radius: var(--mm-radius-md);
  overflow: hidden;
  box-shadow: var(--mm-shadow-1);
  cursor: pointer;
  transition: transform var(--mm-transition), box-shadow var(--mm-transition), border-color var(--mm-transition);
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.product-card:focus-visible {
  outline: 2px solid var(--mm-color-primary);
  outline-offset: 2px;
}

@media (hover: hover) {
  .product-card:hover {
    transform: translateY(-3px);
    border-color: var(--mm-primary-7);
    box-shadow: var(--mm-shadow-hover);
  }

  .product-card:hover .pc-cover img {
    transform: scale(1.05);
  }

  .product-card:hover .pc-name {
    color: var(--mm-color-primary);
  }
}

.product-card:active {
  transform: scale(0.99);
}

.pc-cover {
  position: relative;
  aspect-ratio: 1 / 1;
  background: var(--mm-bg-subtle);
  overflow: hidden;
}

.pc-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.35s ease;
}

.pc-cover-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 48px;
  color: var(--mm-text-3);
}

.pc-tags {
  position: absolute;
  top: var(--mm-space-2);
  left: var(--mm-space-2);
  display: flex;
  gap: 4px;
}
.pc-badge {
  padding: 2px var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  line-height: 1.4;
  white-space: nowrap;
  flex: 0 0 auto;
  color: var(--mm-text-inverse);
  background: var(--mm-gradient-hot);
  box-shadow: 0 2px 6px rgba(var(--mm-color-primary-rgb), 0.3);
}
.pc-badge--ship { background: #0f7b55; box-shadow: none; }
.pc-badge--safe { background: rgba(255,255,255,.92); color: var(--mm-text-1); box-shadow: none; }
.pc-rating { color: var(--mm-color-up); font-weight: 600; }

.pc-body {
  padding: var(--mm-space-3);
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-1);
  flex: 1;
}

.pc-name {
  margin: 0;
  font-size: var(--mm-font-sm);
  font-weight: 500;
  line-height: 1.42;
  color: var(--mm-text-1);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: calc(var(--mm-font-sm) * 1.42 * 2);
  transition: color var(--mm-transition);
}

.pc-footer {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--mm-space-2);
  margin-top: var(--mm-space-1);
}

.pc-sales {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  white-space: nowrap;
  flex-shrink: 0;
}

.pc-shop {
  display: flex;
  align-items: center;
  gap: 3px;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  padding-top: var(--mm-space-1);
  border-top: 1px dashed var(--mm-border);
}

.pc-shop::before {
  content: '店';
  font-size: 11px;
  flex-shrink: 0;
}

@media (max-width: 767px) {
  .pc-body {
    padding: var(--mm-space-2) var(--mm-space-2) var(--mm-space-3);
  }

  .pc-name {
    font-size: var(--mm-font-xs);
    line-height: 1.45;
    min-height: calc(var(--mm-font-xs) * 1.45 * 2);
  }

  .pc-sales {
    font-size: 11px;
  }
}
</style>
