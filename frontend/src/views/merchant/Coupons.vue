<template>
  <div class="page">
    <div class="head page-head">
      <div>
        <h1 class="page-title">店铺优惠券</h1>
        <p class="mm-muted">创建店铺专属优惠券，下单时抵扣商品金额并自动按店铺分摊</p>
      </div>
      <div>
        <el-button @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate">新建优惠券</el-button>
      </div>
    </div>
    <el-card shadow="never">
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="name" label="名称" min-width="160" />
        <el-table-column label="优惠" width="120">
          <template #default="{ row }">
            <span class="amount">¥{{ Number(row.amount).toFixed(2) }}</span>
            <div class="sub">满 ¥{{ Number(row.minAmount).toFixed(2) }} 可用</div>
          </template>
        </el-table-column>
        <el-table-column label="发放进度" width="140">
          <template #default="{ row }">
            <el-progress :percentage="Math.min(100, Math.round(row.claimedCount / Math.max(1, row.totalCount) * 100))" :stroke-width="8" />
            <div class="sub">{{ row.claimedCount }} / {{ row.totalCount }} 张</div>
          </template>
        </el-table-column>
        <el-table-column label="每人限领" width="100">
          <template #default="{ row }">{{ row.perUserLimit }} 张</template>
        </el-table-column>
        <el-table-column label="有效期" min-width="200">
          <template #default="{ row }">
            <div class="sub">{{ fmt(row.startAt) }}</div>
            <div class="sub">至 {{ fmt(row.endAt) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : row.status === 'PAUSED' ? 'warning' : 'info'">
              {{ row.status === 'ACTIVE' ? '进行中' : row.status === 'PAUSED' ? '已暂停' : '已结束' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'ACTIVE'" link type="warning" @click="setStatus(row, 'PAUSED')">暂停</el-button>
            <el-button v-if="row.status === 'PAUSED'" link type="success" @click="setStatus(row, 'ACTIVE')">恢复</el-button>
            <el-button v-if="row.status !== 'ENDED'" link type="danger" @click="setStatus(row, 'ENDED')">结束</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialog" title="新建店铺优惠券" width="560px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="券名称" required><el-input v-model="form.name" maxlength="80" placeholder="例如：满100减15店铺券" /></el-form-item>
        <el-form-item label="优惠金额" required><el-input-number v-model="form.amount" :min="1" :max="100000" :precision="2" :step="5" /></el-form-item>
        <el-form-item label="使用门槛" required><el-input-number v-model="form.minAmount" :min="0" :max="1000000" :precision="2" :step="10" /></el-form-item>
        <el-form-item label="发放总量"><el-input-number v-model="form.totalCount" :min="1" :max="1000000" :step="10" /></el-form-item>
        <el-form-item label="每人限领"><el-input-number v-model="form.perUserLimit" :min="1" :max="100" /></el-form-item>
        <el-form-item label="开始时间"><el-date-picker v-model="form.startAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" /></el-form-item>
        <el-form-item label="结束时间"><el-date-picker v-model="form.endAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" /></el-form-item>
        <el-form-item label="说明"><el-input v-model="form.description" maxlength="255" placeholder="可选" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { shopOperationApi } from '../../api'

const props = defineProps({ id: { type: [String, Number], required: true } })
const list = ref([])
const loading = ref(false)
const dialog = ref(false)
const saving = ref(false)
const form = ref({})

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '-' }
function pad (n) { return String(n).padStart(2, '0') }
function defStart () { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} 00:00:00` }
function defEnd () { const d = new Date(Date.now() + 30 * 86400000); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} 23:59:59` }

async function load () {
  loading.value = true
  try { list.value = (await shopOperationApi.coupons(props.id)) || [] }
  catch (e) { ElMessage.error(e.message || '加载失败') }
  finally { loading.value = false }
}
function openCreate () {
  form.value = { name: '', amount: 10, minAmount: 50, totalCount: 100, perUserLimit: 1, startAt: defStart(), endAt: defEnd(), description: '' }
  dialog.value = true
}
async function submit () {
  if (!form.value.name?.trim()) return ElMessage.warning('请填写券名称')
  if (!form.value.endAt || form.value.endAt <= form.value.startAt) return ElMessage.warning('结束时间必须晚于开始时间')
  saving.value = true
  try {
    await shopOperationApi.createCoupon(props.id, form.value)
    ElMessage.success('优惠券创建成功')
    dialog.value = false
    await load()
  } catch (e) { ElMessage.error(e.message || '创建失败') }
  finally { saving.value = false }
}
async function setStatus (row, status) {
  const label = status === 'PAUSED' ? '暂停' : status === 'ACTIVE' ? '恢复' : '结束'
  try {
    await ElMessageBox.confirm(`确定${label}优惠券「${row.name}」吗？`, '提示', { type: 'warning' })
    await shopOperationApi.couponStatus(props.id, row.id, status)
    ElMessage.success(`${label}成功`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(e.message || `${label}失败`) }
}
onMounted(load)
</script>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 16px; gap: 12px; flex-wrap: wrap; }
.head .page-title { margin: 0 0 6px; }
.head p { margin: 0; color: var(--mm-text-2); font-size: var(--mm-font-sm); }
.amount { font-size: 18px; font-weight: 700; color: var(--mm-color-price); }
.sub { font-size: 12px; color: var(--mm-text-3); margin-top: 2px; }
</style>