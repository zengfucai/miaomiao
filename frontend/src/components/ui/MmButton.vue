<script setup>
import { useBreakpoint } from '../../composables/useBreakpoint'

/**
 * 统一按钮：
 * - 手机端渲染 Vant 的 van-button，PC 端渲染 Element Plus 的 el-button
 * - 尺寸、颜色、圆角全部走令牌；手机端最小高度 44px
 * type: primary 主按钮 / default 默认 / plain 描边主色 / danger 危险 / text 文字按钮
 */
const props = defineProps({
  type: { type: String, default: 'default' },
  size: { type: String, default: 'md' }, // sm | md | lg
  block: { type: Boolean, default: false },
  round: { type: Boolean, default: false },
  disabled: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  /** 仅 PC 端生效的 Element Plus 图标组件 */
  icon: { type: [Object, Function], default: null }
})

const emit = defineEmits(['click'])
const { isMobile } = useBreakpoint()

function onClick (e) {
  if (props.disabled || props.loading) return
  emit('click', e)
}
</script>

<template>
  <template v-if="isMobile">
    <van-button
      class="mm-btn mm-btn--mobile"
      :class="[`kind-${type}`, `size-${size}`, { 'is-block': block, 'is-round': round }]"
      :type="type === 'danger' ? 'danger' : type === 'primary' ? 'primary' : 'default'"
      :plain="type === 'plain' || type === 'text'"
      :size="size === 'sm' ? 'small' : size === 'lg' ? 'large' : 'normal'"
      :round="round"
      :block="block"
      :disabled="disabled"
      :loading="loading"
      loading-text="处理中..."
      @click="onClick"
    >
      <slot />
    </van-button>
  </template>
  <template v-else>
    <el-button
      class="mm-btn mm-btn--pc"
      :class="[`kind-${type}`, `size-${size}`, { 'is-block': block }]"
      :type="type === 'danger' ? 'danger' : (type === 'primary' || type === 'plain') ? 'primary' : 'default'"
      :plain="type === 'plain'"
      :text="type === 'text'"
      :round="round"
      :size="size === 'sm' ? 'small' : size === 'lg' ? 'large' : 'default'"
      :icon="icon || undefined"
      :disabled="disabled"
      :loading="loading"
      @click="onClick"
    >
      <slot />
    </el-button>
  </template>
</template>

<style scoped>
.mm-btn {
  font-weight: 600;
}

.is-block {
  width: 100%;
}

.mm-btn--pc.is-block {
  display: flex;
}

/* 移动端：文字按钮去掉边框与底色 */
.mm-btn--mobile.kind-text {
  --van-button-plain-background: transparent;
  --van-button-plain-border-color: transparent;
  color: var(--mm-color-primary);
  padding-left: var(--mm-space-2);
  padding-right: var(--mm-space-2);
}

/* 移动端：手机端所有按钮高度不低于 44px（小号紧凑按钮除外也保证 36 以上） */
.mm-btn--mobile {
  min-height: var(--mm-control-h);
  font-size: var(--mm-font-md);
}

.mm-btn--mobile.size-sm {
  min-height: var(--mm-control-h-sm);
  font-size: var(--mm-font-sm);
}

.mm-btn--mobile.size-lg {
  min-height: var(--mm-control-h);
  font-size: var(--mm-font-md);
}

/* PC：主色按钮加一点品牌色，克制不发光 */
.mm-btn--pc.kind-primary {
  --el-button-bg-color: var(--mm-color-primary);
  --el-button-border-color: var(--mm-color-primary);
  --el-button-hover-bg-color: var(--mm-color-primary-hover);
  --el-button-hover-border-color: var(--mm-color-primary-hover);
  --el-button-active-bg-color: var(--mm-color-primary-active);
  --el-button-active-border-color: var(--mm-color-primary-active);
}
</style>