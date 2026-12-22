<script setup>
/**
 * 空状态：图标 + 标题 + 说明 + 操作按钮插槽
 */
import { computed } from 'vue'
import { ShoppingCart, User, Coin, Box, Shop, House, Search, Warning, Document, Bell, ChatDotRound, Location, Star, Ticket, Tools } from '@element-plus/icons-vue'

const iconMap = { cart: ShoppingCart, user: User, coin: Coin, box: Box, shop: Shop, home: House, search: Search, warning: Warning, document: Document, bell: Bell, chat: ChatDotRound, location: Location, star: Star, ticket: Ticket, tools: Tools }
const props = defineProps({
  icon: { type: String, default: 'home' },
  title: { type: String, default: '这里空空如也' },
  description: { type: String, default: '' }
})
const namedIcon = computed(() => iconMap[props.icon] || null)
</script>

<template>
  <div class="mm-empty-state">
    <div class="es-icon" aria-hidden="true">
      <el-icon v-if="namedIcon" class="es-el-icon"><component :is="namedIcon" /></el-icon>
      <template v-else>{{ icon }}</template>
    </div>
    <div class="es-title">{{ title }}</div>
    <div v-if="description" class="es-desc">{{ description }}</div>
    <div v-if="$slots.default" class="es-actions">
      <slot />
    </div>
  </div>
</template>

<style scoped>
.mm-empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: var(--mm-space-5) var(--mm-space-4);
  gap: var(--mm-space-2);
}

.es-icon {
  width: 96px;
  height: 96px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-bg-subtle);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 44px;
  line-height: 1;
  margin-bottom: var(--mm-space-2);
}
.es-el-icon { font-size: 44px; color: var(--mm-text-3); }

.es-title {
  font-size: var(--mm-font-md);
  font-weight: 600;
  color: var(--mm-text-1);
}

.es-desc {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-3);
  max-width: 320px;
}

.es-actions {
  margin-top: var(--mm-space-3);
  display: flex;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
  justify-content: center;
}
</style>