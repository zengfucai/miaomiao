<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { useBreakpoint } from '../../composables/useBreakpoint'
import { mallApi } from '../../api'

/**
 * 统一搜索栏：
 * - 手机端：Vant van-search（胶囊圆角）
 * - PC 端：Element Plus 输入框 + 主色搜索按钮
 * - 输入时展示商品 / 店铺 / 品牌 / 热搜联想，无结果时给出纠错词
 */
const props = defineProps({
  modelValue: { type: String, default: '' },
  placeholder: { type: String, default: '搜索商品 / 品牌 / 店铺好物' },
  /** 回车或点击搜索后跳转的路径，传空字符串则只触发事件不跳转 */
  to: { type: String, default: '/products' },
  suggest: { type: Boolean, default: true }
})

const emit = defineEmits(['update:modelValue', 'search'])
const router = useRouter()
const { isMobile } = useBreakpoint()

const suggestions = ref([])
const corrected = ref('')
const focused = ref(false)
const open = ref(false)
const loading = ref(false)
let timer = null
let seq = 0

const panelVisible = computed(() => {
  if (!props.suggest || !focused.value) return false
  return open.value && (loading.value || suggestions.value.length > 0 || Boolean(corrected.value))
})

function onInput (val) {
  emit('update:modelValue', val)
  schedule(val)
}

function onFocus () {
  focused.value = true
  if ((props.modelValue || '').trim()) schedule(props.modelValue, 0)
}

function onBlur () {
  window.setTimeout(() => {
    focused.value = false
    open.value = false
  }, 180)
}

function schedule (val, delay = 220) {
  if (timer) window.clearTimeout(timer)
  const kw = (val || '').trim()
  if (!props.suggest || !kw) {
    suggestions.value = []
    corrected.value = ''
    open.value = false
    loading.value = false
    return
  }
  timer = window.setTimeout(() => fetchSuggestions(kw), delay)
}

async function fetchSuggestions (kw) {
  const mySeq = ++seq
  loading.value = true
  open.value = true
  try {
    const data = await mallApi.searchSuggest({ keyword: kw, limit: 8 })
    if (mySeq !== seq) return
    suggestions.value = Array.isArray(data?.suggestions) ? data.suggestions : []
    corrected.value = data?.corrected || ''
    open.value = true
  } catch (e) {
    if (mySeq === seq) {
      suggestions.value = []
      corrected.value = ''
      open.value = false
    }
  } finally {
    if (mySeq === seq) loading.value = false
  }
}

function choose (text) {
  const kw = (text || '').trim()
  emit('update:modelValue', kw)
  emit('search', kw)
  focused.value = false
  open.value = false
  if (props.to) router.push({ path: props.to, query: kw ? { keyword: kw } : {} })
}

function submit () {
  const kw = (props.modelValue || '').trim()
  emit('search', kw)
  focused.value = false
  open.value = false
  if (props.to) router.push({ path: props.to, query: kw ? { keyword: kw } : {} })
}

onBeforeUnmount(() => {
  if (timer) window.clearTimeout(timer)
})

watch(() => props.modelValue, (val) => {
  if (focused.value) schedule(val)
})
</script>

<template>
  <div class="mm-search-bar" :class="isMobile ? 'is-mobile' : 'is-pc'">
    <template v-if="isMobile">
      <van-search
        :model-value="modelValue"
        :placeholder="placeholder"
        shape="round"
        @update:model-value="onInput"
        @focus="onFocus"
        @blur="onBlur"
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
        @focus="onFocus"
        @blur="onBlur"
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

    <div v-if="panelVisible" class="suggest-panel">
      <div v-if="loading && !suggestions.length && !corrected" class="suggest-loading">正在联想…</div>
      <button
        v-for="item in suggestions"
        :key="`${item.type}-${item.text}`"
        type="button"
        class="suggest-item"
        @mousedown.prevent="choose(item.text)"
      >
        <span class="suggest-text">{{ item.text }}</span>
        <span class="suggest-type">{{ item.type }}</span>
      </button>
      <div v-if="corrected" class="suggest-corrected">
        你是不是想搜：
        <button type="button" @mousedown.prevent="choose(corrected)">{{ corrected }}</button>
      </div>
      <div v-if="!loading && !suggestions.length && !corrected" class="suggest-loading">
        没有匹配的联想词，直接搜索试试
      </div>
    </div>
  </div>
</template>

<style scoped>
.mm-search-bar {
  width: 100%;
  position: relative;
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

.suggest-panel {
  position: absolute;
  z-index: 80;
  top: calc(100% + 4px);
  left: 0;
  right: 0;
  max-height: 360px;
  overflow-y: auto;
  padding: 6px;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-2);
  border: 1px solid var(--mm-border-subtle, rgba(0, 0, 0, 0.06));
}

.is-mobile .suggest-panel {
  left: var(--mm-space-3);
  right: var(--mm-space-3);
}

.suggest-item {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-3);
  padding: 9px 10px;
  border: 0;
  border-radius: var(--mm-radius-sm);
  background: transparent;
  color: var(--mm-text-1);
  font-size: var(--mm-font-sm);
  text-align: left;
  cursor: pointer;
}

.suggest-item:hover,
.suggest-item:active {
  background: var(--mm-color-primary-soft);
}

.suggest-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.suggest-type {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--mm-text-3);
  background: var(--mm-bg-subtle);
  border-radius: var(--mm-radius-pill);
  padding: 1px 7px;
}

.suggest-corrected {
  padding: 9px 10px;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.suggest-corrected button {
  border: 0;
  background: transparent;
  color: var(--mm-color-primary);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  cursor: pointer;
}

.suggest-loading {
  padding: 10px;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  text-align: center;
}
</style>
