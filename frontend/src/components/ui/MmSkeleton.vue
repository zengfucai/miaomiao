<script setup>
/**
 * 骨架屏：
 * type = grid（商品网格，手机 2 列 / PC 4-5 列）、detail（详情页）、list（横条列表）、home（首页）
 */
defineProps({
  type: { type: String, default: 'grid' },
  count: { type: Number, default: 10 }
})
</script>

<template>
  <div class="mm-skeleton" :class="`type-${type}`" aria-busy="true" aria-label="加载中">
    <!-- 商品网格骨架 -->
    <div v-if="type === 'grid' || type === 'home'" class="mm-product-grid">
      <div v-for="i in count" :key="i" class="sk-card">
        <div class="sk-block sk-cover"></div>
        <div class="sk-body">
          <div class="sk-line w90"></div>
          <div class="sk-line w60"></div>
          <div class="sk-line sk-price w40"></div>
        </div>
      </div>
    </div>

    <!-- 详情页骨架 -->
    <div v-if="type === 'detail'" class="sk-detail">
      <div class="sk-block sk-gallery"></div>
      <div class="sk-info">
        <div class="sk-line w80 h-lg"></div>
        <div class="sk-line w50"></div>
        <div class="sk-block sk-price-panel"></div>
        <div class="sk-line w70"></div>
        <div class="sk-line w60"></div>
        <div class="sk-line w40 h-btn"></div>
      </div>
    </div>

    <!-- 列表骨架 -->
    <div v-if="type === 'list'" class="sk-list">
      <div v-for="i in count" :key="i" class="sk-row">
        <div class="sk-block sk-avatar"></div>
        <div class="sk-row-body">
          <div class="sk-line w70"></div>
          <div class="sk-line w50"></div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.mm-skeleton {
  width: 100%;
}

.sk-block,
.sk-line {
  position: relative;
  overflow: hidden;
  background: var(--mm-bg-subtle);
}

.sk-block::after,
.sk-line::after {
  content: '';
  position: absolute;
  inset: 0;
  transform: translateX(-100%);
  background: linear-gradient(90deg, transparent 0%, var(--mm-bg-card) 50%, transparent 100%);
  animation: mm-shimmer 1.3s infinite;
}

@keyframes mm-shimmer {
  100% {
    transform: translateX(100%);
  }
}

.sk-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  overflow: hidden;
  box-shadow: var(--mm-shadow-1);
}

.sk-cover {
  aspect-ratio: 1 / 1;
  width: 100%;
}

.sk-body {
  padding: var(--mm-space-3);
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
}

.sk-line {
  height: var(--mm-font-sm);
  border-radius: var(--mm-radius-sm);
}

.sk-line.h-lg {
  height: var(--mm-font-lg);
}

.sk-line.h-btn {
  height: var(--mm-control-h);
  border-radius: var(--mm-radius-sm);
}

.sk-line.sk-price {
  height: var(--mm-font-lg);
  margin-top: var(--mm-space-1);
}

.w90 { width: 90%; }
.w80 { width: 80%; }
.w70 { width: 70%; }
.w60 { width: 60%; }
.w50 { width: 50%; }
.w40 { width: 40%; }

/* 详情 */
.sk-detail {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-4);
}

.sk-detail > * {
  min-width: 0;
}

.sk-gallery {
  width: 100%;
  aspect-ratio: 1 / 1;
  border-radius: var(--mm-radius-md);
}

.sk-info {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
}

.sk-price-panel {
  height: 72px;
  border-radius: var(--mm-radius-md);
}

@media (min-width: 768px) {
  .sk-detail {
    flex-direction: row;
    gap: var(--mm-space-5);
  }

  .sk-gallery {
    width: 420px;
    flex-shrink: 0;
  }
}

/* 列表 */
.sk-list {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
}

.sk-row {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  padding: var(--mm-space-4);
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
}

.sk-avatar {
  width: 48px;
  height: 48px;
  border-radius: var(--mm-radius-sm);
  flex-shrink: 0;
}

.sk-row-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
}
</style>