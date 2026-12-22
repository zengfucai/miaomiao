<script setup>
import { onMounted, reactive, ref } from 'vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { adminWalletApi } from '../../api'

const loading = ref(true)
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const keyword = ref('')

const typeLabels = {
  RECHARGE: '充值到账',
  CONSUME: '订单消费',
  REFUND: '退款入账',
  ADJUST_ADD: '人工增加',
  ADJUST_DEDUCT: '人工扣减'
}
const typeOptions = [
  { value: '', label: '全部流水' },
  { value: 'RECHARGE', label: '充值到账' },
  { value: 'CONSUME', label: '订单消费' },
  { value: 'REFUND', label: '退款入账' },
  { value: 'ADJUST_ADD', label: '人工增加' },
  { value: 'ADJUST_DEDUCT', label: '人工扣减' }
]

function fmt (v) {
  const n = Number(v || 0)
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
function fmtTime (v) {
  if (!v) return '-'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v).replace('T', ' ').slice(0, 19)
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

async function load () {
  loading.value = true
  try {
    const data = await adminWalletApi.users({ keyword: keyword.value || undefined, page: page.value, size: size.value })
    list.value = data.list || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error(e?.message || '加载喵币账户失败')
  } finally {
    loading.value = false
  }
}
function search () {
  page.value = 1
  load()
}
function handlePage (p) {
  page.value = p
  load()
}

// 流水
const recordsDialog = ref(false)
const recordsLoading = ref(false)
const recordsUser = ref(null)
const records = ref([])
const recordsTotal = ref(0)
const recordsPage = ref(1)
const recordsSize = ref(10)
const recordsType = ref('')

async function loadRecords () {
  if (!recordsUser.value) return
  recordsLoading.value = true
  try {
    const data = await adminWalletApi.userRecords(recordsUser.value.id, {
      type: recordsType.value || undefined,
      page: recordsPage.value,
      size: recordsSize.value
    })
    records.value = data.list || []
    recordsTotal.value = data.total || 0
  } catch (e) {
    ElMessage.error(e?.message || '加载流水失败')
  } finally {
    recordsLoading.value = false
  }
}
function openRecords (row) {
  recordsUser.value = row
  recordsPage.value = 1
  recordsType.value = ''
  recordsDialog.value = true
  loadRecords()
}
function recordsTypeChange () {
  recordsPage.value = 1
  loadRecords()
}
function recordsPageChange (p) {
  recordsPage.value = p
  loadRecords()
}

// 人工调整
const adjustDialog = ref(false)
const adjusting = ref(false)
const adjustUser = ref(null)
const adjustForm = reactive({ direction: 'ADD', amount: '', reason: '' })

function openAdjust (row, direction = 'ADD') {
  adjustUser.value = row
  adjustForm.direction = direction
  adjustForm.amount = ''
  adjustForm.reason = ''
  adjustDialog.value = true
}
async function submitAdjust () {
  if (!adjustUser.value || adjusting.value) return
  const raw = String(adjustForm.amount ?? '').trim()
  if (!/^\d+(\.\d{1,2})?$/.test(raw) || !(Number(raw) > 0)) {
    ElMessage.warning('请填写正确的调整金额（大于 0，最多两位小数）')
    return
  }
  if (adjustForm.reason.trim().length < 2) {
    ElMessage.warning('请填写至少 2 个字的调整原因（必填，会记入操作日志）')
    return
  }
  if (adjustForm.direction === 'DEDUCT' && Number(raw) > Number(adjustUser.value.balance || 0)) {
    ElMessage.warning(`余额不足：当前余额 ¥${fmt(adjustUser.value.balance)}`)
    return
  }
  adjusting.value = true
  try {
    const res = await adminWalletApi.adjust(adjustUser.value.id, {
      direction: adjustForm.direction,
      amount: Number(raw),
      reason: adjustForm.reason.trim()
    })
    ElMessage.success(`已${adjustForm.direction === 'ADD' ? '增加' : '扣减'} ¥${fmt(res.amount)}，调整后余额 ¥${fmt(res.balanceAfter)}`)
    adjustDialog.value = false
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '调整失败')
  } finally {
    adjusting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page-wrap">
    <div class="page-head">
      <div>
        <h2>喵币账户管理</h2>
        <p class="sub">超级管理员专用：查看每个用户喵币余额与充值/消费/退款/人工调整流水；人工增减（补单、补偿、扣回）必须填写原因，并写入钱包流水、操作日志和用户通知。</p>
      </div>
    </div>

    <div class="mm-card">
      <div class="toolbar">
        <el-input v-model="keyword" placeholder="搜索用户名 / 昵称 / 用户ID" clearable style="width: 280px" @keyup.enter="search" @clear="search" />
        <el-button type="primary" @click="search">查询</el-button>
      </div>

      <MmSkeleton v-if="loading" type="list" :count="5" />
      <el-table v-else :data="list" border stripe>
        <el-table-column prop="id" label="用户ID" width="84" />
        <el-table-column label="用户名" min-width="150">
          <template #default="{ row }">
            <div>{{ row.username }}</div>
            <div class="small muted">{{ row.nickname || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="账号状态" width="100">
          <template #default="{ row }">
            <MmStatusTag :value="row.status" :label="['NORMAL', 'ACTIVE'].includes(row.status) ? '正常' : '已禁用'" :tone="['NORMAL', 'ACTIVE'].includes(row.status) ? 'success' : 'danger'" />
          </template>
        </el-table-column>
        <el-table-column label="喵币余额" width="150" align="right">
          <template #default="{ row }"><b class="balance">¥{{ fmt(row.balance) }}</b></template>
        </el-table-column>
        <el-table-column label="注册时间" width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt || row.created_at) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="300">
          <template #default="{ row }">
            <el-button link type="primary" @click="openRecords(row)">查看流水</el-button>
            <el-button link type="success" @click="openAdjust(row, 'ADD')">增加喵币</el-button>
            <el-button link type="danger" @click="openAdjust(row, 'DEDUCT')">扣减喵币</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-box">{{ '暂无用户' }}</div>
        </template>
      </el-table>

      <div class="pager-row">
        <el-pagination background layout="total, prev, pager, next" :total="total" :page-size="size" :current-page="page" @current-change="handlePage" />
      </div>
    </div>

    <!-- 用户钱包流水 -->
    <el-dialog v-model="recordsDialog" :title="`喵币流水 · ${recordsUser?.username || ''}`" width="900px">
      <div class="records-head">
        <div>用户ID：{{ recordsUser?.id }} · 当前余额：<b class="balance">¥{{ fmt(recordsUser?.balance) }}</b></div>
        <el-select v-model="recordsType" style="width: 150px" @change="recordsTypeChange">
          <el-option v-for="o in typeOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
      </div>
      <el-table v-loading="recordsLoading" :data="records" border size="small">
        <el-table-column label="时间" width="165">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="类型" width="105">
          <template #default="{ row }">
            <el-tag :type="row.type === 'CONSUME' || row.type === 'ADJUST_DEDUCT' ? 'danger' : 'success'" size="small">
              {{ typeLabels[row.type] || '其他' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="120" align="right">
          <template #default="{ row }">
            <b :class="row.type === 'CONSUME' || row.type === 'ADJUST_DEDUCT' ? 'danger' : 'success'">
              {{ row.type === 'CONSUME' || row.type === 'ADJUST_DEDUCT' ? '-' : '+' }}¥{{ fmt(row.amount) }}
            </b>
          </template>
        </el-table-column>
        <el-table-column label="变动后余额" width="125" align="right">
          <template #default="{ row }">¥{{ fmt(row.balanceAfter) }}</template>
        </el-table-column>
        <el-table-column prop="relatedNo" label="关联单号" min-width="180" />
        <el-table-column prop="remark" label="说明" min-width="220" show-overflow-tooltip />
        <template #empty>
          <div class="empty-box">{{ recordsLoading ? '加载中…' : '暂无流水' }}</div>
        </template>
      </el-table>
      <div class="pager-row">
        <el-pagination background small layout="total, prev, pager, next" :total="recordsTotal" :page-size="recordsSize" :current-page="recordsPage" @current-change="recordsPageChange" />
      </div>
    </el-dialog>

    <!-- 人工调整 -->
    <el-dialog v-model="adjustDialog" :title="adjustForm.direction === 'ADD' ? '增加喵币' : '扣减喵币'" width="500px" :close-on-click-modal="false">
      <div class="adjust-info">
        用户：<b>{{ adjustUser?.username }}</b>（ID {{ adjustUser?.id }}） · 当前余额：<b class="balance">¥{{ fmt(adjustUser?.balance) }}</b>
      </div>
      <el-alert
        :type="adjustForm.direction === 'ADD' ? 'success' : 'warning'"
        :closable="false"
        show-icon
        :title="adjustForm.direction === 'ADD' ? '适用于补单、补偿、活动赠送等，增加后用户会收到通知' : '适用于扣回、纠错等，扣减金额不能超过当前余额，用户会收到通知'"
      />
      <el-form label-position="top" style="margin-top: 14px">
        <el-form-item label="调整方向">
          <el-radio-group v-model="adjustForm.direction">
            <el-radio-button label="ADD">增加喵币</el-radio-button>
            <el-radio-button label="DEDUCT">扣减喵币</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="调整金额（元）" required>
          <el-input v-model="adjustForm.amount" inputmode="decimal" placeholder="请输入金额，最多两位小数">
            <template #prefix>¥</template>
          </el-input>
        </el-form-item>
        <el-form-item label="调整原因（必填，记入操作日志）" required>
          <el-input v-model="adjustForm.reason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="例如：补单：订单 xxx 线下已收款；或 补偿：活动奖励" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="adjusting" @click="adjustDialog = false">取消</el-button>
        <el-button :type="adjustForm.direction === 'ADD' ? 'primary' : 'danger'" :loading="adjusting" @click="submitAdjust">
          确认{{ adjustForm.direction === 'ADD' ? '增加' : '扣减' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-wrap { padding-bottom: 24px; }
.page-head { margin-bottom: 14px; }
.page-head h2 { margin: 0 0 6px; font-size: 20px; }
.sub { margin: 0; color: #6b7280; font-size: 13px; line-height: 1.6; }
.toolbar { display: flex; gap: 10px; margin-bottom: 12px; }
.small { font-size: 12px; line-height: 1.5; }
.muted { color: #9ca3af; }
.balance { color: #2563eb; font-size: 16px; }
.danger { color: #dc2626; }
.success { color: #16a34a; }
.pager-row { display: flex; justify-content: flex-end; margin-top: 14px; }
.empty-box { padding: 28px 0; color: #9ca3af; }
.records-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.adjust-info { margin-bottom: 10px; line-height: 1.7; }
</style>