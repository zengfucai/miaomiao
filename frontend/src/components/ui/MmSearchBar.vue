<script setup>
import { watch } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { useBreakpoint } from '../../composables/useBreakpoint'

/**
 * 统一搜索栏：
 * - 手机端：Vant van-search（胶囊圆角）
 * - PC 端：Element Plus 输入框 + 主色搜索按钮
 */
const props = defineProps({
  modelValue: { type: String, default: '' },
  placeholder: { type: String, default: '搜索商品 / 品牌 / 店铺好物' },
  /** 回车或点击搜索后跳转的路径，传空字符串则只触发事件不跳转 */
  to: { type: String, default: '/products' }
})

const emit = defineEmits(['update:modelValue', 'search'])
const router = useRouter()
const { isMobile } = useBreakpoint()

watch(() => props.modelValue, () => {})

function onInput (val) {
  emit('update:modelValue', val)
}

function submit () {
  const kw = (props.modelValue || '').trim()
  emit('search', kw)
  if (props.to) router.push({ path: props.to, query: kw ? { keyword: kw } : {} })
}
</script>

<template>
  <div class="mm-search-bar" :class="isMobile ? 'is-mobile' : 'is-pc'">
    <template v-if="isMobile">
      <van-search
        :model-value="modelValue"
        :placeholder="placeholder"
        shape="round"
        @update:model-value="onInput"
        @search="submit"
        @clear="onInput('')"
      />
    </template>
    <template v-else>
      <el-input
        :model-value="modelValue"
        :placeholder="placeholder"
        clearable
        class="mm-search-input"
        @update:model-value="onInput"
        @keyup.enter="submit"
      >
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
        <template #append>
          <el-button class="mm-search-btn" @click="submit">搜索</el-button>
        </template>
      </el-input>
    </template>
  </div>
</template>

<style scoped>
.mm-search-bar {
  width: 100%;
}

.mm-search-bar.is-mobile :deep(.van-search) {
  padding: var(--mm-space-2) var(--mm-space-3);
}

.mm-search-bar.is-mobile :deep(.van-search__content) {
  background: var(--mm-bg-subtle);
  border-radius: var(--mm-radius-pill);
}

.mm-search-bar.is-mobile :deep(.van-field__control) {
  font-size: var(--mm-font-sm);
}

.mm-search-input :deep(.el-input__wrapper) {
  border-radius: var(--mm-radius-pill) 0 0 var(--mm-radius-pill);
  padding-left: var(--mm-space-4);
  height: 42px;
  box-shadow: 0 0 0 2px var(--mm-color-primary) inset;
  background: var(--mm-bg-card);
}

.mm-search-input :deep(.el-input__inner) {
  font-size: var(--mm-font-sm);
}

.mm-search-input :deep(.el-input-group__append) {
  border-radius: 0 var(--mm-radius-pill) var(--mm-radius-pill) 0;
  background: var(--mm-gradient-primary);
  box-shadow: none;
  padding: 0;
  overflow: hidden;
  min-width: 84px;
}

.mm-search-input :deep(.mm-search-btn) {
  width: 100%;
  height: 42px;
  padding: 0 var(--mm-space-4) !important;
  color: var(--mm-text-inverse) !important;
  font-size: var(--mm-font-md);
  font-weight: 700;
  letter-spacing: 1px;
  background: transparent !important;
  border: none;
  flex-shrink: 0;
  white-space: nowrap;
}

.mm-search-input :deep(.mm-search-btn:hover),
.mm-search-input :deep(.mm-search-btn:focus) {
  background: rgba(255, 255, 255, 0.14) !important;
  color: var(--mm-text-inverse) !important;
}
</style>