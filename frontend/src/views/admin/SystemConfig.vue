<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '../../api'

const loading = ref(true)
const saving = ref(false)
const items = ref([])
const form = reactive({})
const original = ref({})

const groups = computed(() => {
  const map = new Map()
  for (const item of items.value) {
    if (!map.has(item.group)) map.set(item.group, [])
    map.get(item.group).push(item)
  }
  return [...map.entries()].map(([name, fields]) => ({ name, fields }))
})

const changedCount = computed(() => items.value.filter((item) => {
  const before = Number(original.value[item.key] ?? 0)
  const after = Number(form[item.key] ?? 0)
  return before !== after
}).length)

function fill (list) {
  items.value = list || []
  const next = {}
  for (const item of items.value) next[item.key] = Number(item.value ?? 0)
  Object.keys(form).forEach((key) => delete form[key])
  Object.assign(form, next)
  original.value = { ...next }
}

async function load () {
  loading.value = true
  try {
    fill(await adminApi.systemConfig())
  } catch (e) {
    ElMessage.error(e?.message || '系统参数加载失败')
  } finally {
    loading.value = false
  }
}

async function save () {
  if (!changedCount.value) return ElMessage.warning('没有修改任何参数')
  try {
    await ElMessageBox.confirm(
      `将保存 ${changedCount.value} 项运营阈值，保存后立即刷新后端缓存并影响新订单/新商品，是否继续？`,
      '保存系统参数',
      { type: 'warning' }
    )
  } catch {
    return
  }
  saving.value = true
  try {
    const body = {}
    for (const item of items.value) body[item.key] = form[item.key]
    fill(await adminApi.updateSystemConfig(body))
    ElMessage.success('系统参数已保存并立即生效')
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page" v-loading="loading">
    <div class="head">
      <div>
        <h2>系统参数</h2>
        <p class="hint">运营阈值统一存放于 <code>system_config</code>，保存后立即刷新后端缓存；商家端、买家端通过同一接口读取，不再各自写死。</p>
      </div>
      <div class="actions">
        <el-button @click="load">重新加载</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存并立即生效</el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="修改前请确认影响范围"
      description="高价线、观察期影响商品审核；售后时限影响超时自动处理；提现与充值阈值影响资金审核队列。保存会写操作日志。"
      style="margin-bottom: 14px"
    />

    <el-card shadow="never" class="config-card">
      <div v-for="group in groups" :key="group.name" class="group">
        <div class="group-title">{{ group.name }}</div>
        <div class="grid">
          <div v-for="item in group.fields" :key="item.key" class="field">
            <div class="field-label">
              {{ item.label }}
              <span class="key">{{ item.key }}</span>
            </div>
            <div class="field-control">
              <el-input-number
                v-model="form[item.key]"
                :min="Number(item.min)"
                :max="Number(item.max)"
                :precision="item.type === 'INT' ? 0 : 2"
                :step="item.type === 'INT' ? 1 : 10"
                controls-position="right"
                style="width: 190px"
              />
              <span class="unit">{{ item.unit }}</span>
            </div>
          </div>
        </div>
      </div>
      <div class="footer">
        <span class="changed">已修改 {{ changedCount }} 项</span>
        <el-button type="primary" :loading="saving" @click="save">保存并立即生效</el-button>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.page { padding: 20px 24px 40px; }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 14px; }
.head h2 { margin: 0 0 6px; font-size: 22px; }
.hint { margin: 0; color: var(--mm-text-3); font-size: 13px; line-height: 1.7; }
.hint code { background: var(--mm-bg-subtle); padding: 1px 5px; border-radius: 4px; }
.actions { display: flex; gap: 8px; flex-shrink: 0; }
.config-card { border-radius: var(--mm-radius-lg); }
.group + .group { border-top: 1px solid var(--mm-border); margin-top: 18px; padding-top: 16px; }
.group-title { font-size: 15px; font-weight: 700; margin-bottom: 12px; }
.grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px 26px; }
.field { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 10px 12px; border: 1px solid var(--mm-border); border-radius: var(--mm-radius-md); background: var(--mm-bg-subtle); }
.field-label { font-size: 13px; font-weight: 600; color: var(--mm-text); }
.key { display: block; margin-top: 4px; font-size: 11px; font-weight: 400; color: var(--mm-text-3); word-break: break-all; }
.field-control { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.unit { color: var(--mm-text-3); font-size: 12px; min-width: 28px; }
.footer { display: flex; justify-content: flex-end; align-items: center; gap: 14px; margin-top: 20px; padding-top: 14px; border-top: 1px solid var(--mm-border); }
.changed { color: var(--mm-text-3); font-size: 13px; }
@media (max-width: 900px) {
  .grid { grid-template-columns: 1fr; }
  .head { flex-direction: column; }
}
</style>
