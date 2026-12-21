<script setup>
/**
 * 空状态：图标 + 标题 + 说明 + 操作按钮插槽
 */
defineProps({
  icon: { type: String, default: '🛍️' },
  title: { type: String, default: '这里空空如也' },
  description: { type: String, default: '' }
})
</script>

<template>
  <div class="mm-empty-state">
    <div class="es-icon" aria-hidden="true">{{ icon }}</div>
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