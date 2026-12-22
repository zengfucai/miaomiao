<template>
  <el-tooltip :content="copied ? '已复制' : `${tip}：${value}`" placement="top" :show-after="200">
    <span class="mm-copy-id" :style="{ maxWidth: width }" @click.stop="copy">{{ value }}</span>
  </el-tooltip>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'

const props = defineProps({
  value: { type: [String, Number], default: '' },
  tip: { type: String, default: '点击复制' },
  width: { type: String, default: '168px' }
})
const copied = ref(false)
let timer = null

async function copy () {
  const text = String(props.value ?? '')
  if (!text) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const input = document.createElement('textarea')
      input.value = text
      input.style.position = 'fixed'
      input.style.opacity = '0'
      document.body.appendChild(input)
      input.select()
      document.execCommand('copy')
      document.body.removeChild(input)
    }
    copied.value = true
    ElMessage.success('已复制')
    clearTimeout(timer)
    timer = setTimeout(() => { copied.value = false }, 1200)
  } catch {
    ElMessage.warning('复制失败，请手动选择文本复制')
  }
}
</script>

<style scoped>
.mm-copy-id {
  display: inline-block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
  cursor: pointer;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: #1f2328;
}
.mm-copy-id:hover {
  color: var(--mm-brand, #ff7a45);
}
</style>