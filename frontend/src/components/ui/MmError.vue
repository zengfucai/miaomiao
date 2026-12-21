<script setup>
import MmButton from './MmButton.vue'

/**
 * 错误重试状态：加载失败时展示，点击按钮重新加载
 */
defineProps({
  title: { type: String, default: '加载失败了' },
  description: { type: String, default: '网络好像开小差了，点一下再试试' },
  loading: { type: Boolean, default: false }
})

defineEmits(['retry'])
</script>

<template>
  <div class="mm-error-state" role="alert">
    <div class="er-icon" aria-hidden="true">😿</div>
    <div class="er-title">{{ title }}</div>
    <div v-if="description" class="er-desc">{{ description }}</div>
    <div class="er-actions">
      <MmButton type="primary" :loading="loading" @click="$emit('retry')">重新加载</MmButton>
    </div>
  </div>
</template>

<style scoped>
.mm-error-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: var(--mm-space-5) var(--mm-space-4);
  gap: var(--mm-space-2);
}

.er-icon {
  width: 96px;
  height: 96px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-color-error-soft);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 44px;
  line-height: 1;
  margin-bottom: var(--mm-space-2);
}

.er-title {
  font-size: var(--mm-font-md);
  font-weight: 600;
  color: var(--mm-text-1);
}

.er-desc {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-3);
}

.er-actions {
  margin-top: var(--mm-space-3);
}
</style>