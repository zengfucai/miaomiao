<script setup>
import { computed } from 'vue'

/**
 * 价格组件：整数部分大、小数部分小、¥ 符号更小，突出价格本身。
 * size: sm(14) / md(16 手机、20 PC) / lg(24)，字号全部来自令牌。
 */
const props = defineProps({
  value: { type: [Number, String], default: null },
  size: { type: String, default: 'md' },
  suffix: { type: String, default: '' },
  original: { type: [Number, String], default: null },
  tone: { type: String, default: 'price' } // price | inherit
})

const parsed = computed(() => {
  if (props.value === null || props.value === undefined || props.value === '') return null
  const n = Number(props.value)
  if (Number.isNaN(n)) return null
  const [int, dec] = n.toFixed(2).split('.')
  return { int: int.replace(/\B(?=(\d{3})+(?!\d))/g, ','), dec }
})

const showOriginal = computed(() => {
  if (props.original === null || props.original === undefined || props.original === '') return false
  return Number(props.original) > Number(props.value)
})
</script>

<template>
  <span class="mm-price" :class="[`is-${size}`, `tone-${tone}`]">
    <template v-if="parsed">
      <span class="sym">¥</span>
      <span class="int">{{ parsed.int }}</span>
      <span class="dec">.{{ parsed.dec }}</span>
      <span v-if="suffix" class="suffix">{{ suffix }}</span>
      <del v-if="showOriginal" class="origin">¥{{ Number(original).toFixed(2) }}</del>
    </template>
    <span v-else class="none">暂无报价</span>
  </span>
</template>

<style scoped>
.mm-price {
  display: inline-flex;
  align-items: baseline;
  line-height: 1.1;
  font-weight: 700;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.tone-price {
  color: var(--mm-color-price);
}

.tone-inherit {
  color: inherit;
}

.sym {
  font-size: 0.7em;
  font-weight: 600;
  margin-right: 1px;
}

.int {
  font-size: 1em;
  font-weight: 700;
}

.dec {
  font-size: 0.7em;
  font-weight: 600;
}

.suffix {
  font-size: 0.6em;
  font-weight: 500;
  margin-left: 2px;
  color: var(--mm-text-2);
}

.origin {
  font-size: var(--mm-font-xs);
  font-weight: 400;
  color: var(--mm-text-3);
  margin-left: var(--mm-space-2);
  text-decoration: line-through;
}

.none {
  font-size: var(--mm-font-sm);
  font-weight: 500;
  color: var(--mm-text-3);
}

.is-sm {
  font-size: var(--mm-font-sm);
}

.is-md {
  font-size: var(--mm-font-md);
}

.is-lg {
  font-size: var(--mm-font-xl);
}

@media (min-width: 768px) {
  .is-md {
    font-size: var(--mm-font-lg);
  }
}
</style>