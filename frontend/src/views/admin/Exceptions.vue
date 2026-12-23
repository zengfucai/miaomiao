<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2>异常清单</h2>
        <p class="muted">系统自动通过的店铺、商品、提现、退款每天汇总在这里。管理员只处理被拦截的异常，不再逐个点通过。</p>
      </div>
      <el-button :loading="loading" @click="loadAll">刷新</el-button>
    </div>

    <div class="stats">
      <div class="stat"><span>待处理异常</span><b>{{ summary.openExceptions || 0 }}</b></div>
      <div class="stat"><span>待核查举报</span><b>{{ summary.pendingReports || 0 }}</b></div>
      <div class="stat"><span>待处理申诉</span><b>{{ summary.pendingAppeals || 0 }}</b></div>
      <div class="stat"><span>今日自动通过</span><b>{{ summary.autoApprovedToday || 0 }}</b></div>
    </div>

    <el-tabs v-model="tab" @tab-change="loadTab">
      <el-tab-pane label="系统拦截/风险异常" name="exceptions">
        <div class="filters">
          <el-select v-model="exceptionQuery.type" clearable placeholder="类型" style="width: 160px" @change="loadExceptions">
            <el-option label="商品" value="PRODUCT" />
            <el-option label="店铺" value="SHOP" />
            <el-option label="提现" value="WITHDRAWAL" />
            <el-option label="退款/售后" value="AFTERSALE" />
            <el-option label="内容" value="CONTENT" />
            <el-option label="举报" value="REPORT" />
          </el-select>
          <el-select v-model="exceptionQuery.status" clearable placeholder="状态" style="width: 140px" @change="loadExceptions">
            <el-option label="待处理" value="OPEN" />
            <el-option label="已处理" value="RESOLVED" />
          </el-select>
          <el-input v-model="exceptionQuery.keyword" clearable placeholder="搜索标题/详情" style="width: 240px" @keyup.enter="loadExceptions" />
          <el-button @click="loadExceptions">查询</el-button>
        </div>
        <el-table :data="exceptions" v-loading="loading" border>
          <el-table-column prop="type" label="类型" width="110" />
          <el-table-column prop="level" label="级别" width="90">
            <template #default="{ row }">
              <el-tag :type="row.level === 'HIGH' || row.level === 'CRITICAL' ? 'danger' : 'warning'">{{ row.level }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="title" label="异常" min-width="180" show-overflow-tooltip />
          <el-table-column prop="detail" label="详情" min-width="280" show-overflow-tooltip />
          <el-table-column prop="shopName" label="店铺" width="150" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="100" />
          <el-table-column prop="createdAt" label="时间" width="170" />
          <el-table-column label="操作" width="260" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 'OPEN'">
                <template v-if="isAppeal(row)">
                  <el-button v-if="isProductTarget(row)" link type="success" @click="resolve(row, 'RESTORE')">恢复上架</el-button>
                  <el-button v-if="isProductTarget(row)" link type="danger" @click="resolve(row, 'UPHOLD')">维持驳回</el-button>
                  <el-button v-if="row.targetType === 'SHOP'" link type="success" @click="resolve(row, 'RESTORE')">恢复店铺</el-button>
                  <el-button v-if="row.targetType === 'SHOP'" link type="danger" @click="resolve(row, 'UPHOLD')">维持驳回</el-button>
                </template>
                <template v-else>
                  <el-button v-if="isProductTarget(row)" link type="success" @click="resolve(row, 'RESTORE')">恢复商品</el-button>
                  <el-button v-if="isProductTarget(row)" link type="danger" @click="resolve(row, 'DELIST')">下架商品</el-button>
                  <el-button v-if="row.targetType === 'SHOP'" link type="success" @click="resolve(row, 'RESTORE')">恢复店铺</el-button>
                  <el-button v-if="row.targetType === 'SHOP'" link type="danger" @click="resolve(row, 'CLOSE')">关闭店铺</el-button>
                </template>
                <el-button v-if="!isAppeal(row)" link type="primary" @click="resolve(row, 'DISMISS')">标记处理</el-button>
              </template>
              <span v-else class="muted">{{ row.resolveRemark || '已处理' }}</span>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination class="pager" layout="total, prev, pager, next" :total="exceptionTotal" :page-size="20" v-model:current-page="exceptionQuery.page" @current-change="loadExceptions" />
      </el-tab-pane>

      <el-tab-pane label="举报核查" name="reports">
        <el-table :data="reports" v-loading="loading" border>
          <el-table-column prop="targetType" label="对象" width="100" />
          <el-table-column prop="targetId" label="ID" width="90" />
          <el-table-column prop="shopName" label="店铺" width="150" />
          <el-table-column prop="reason" label="举报原因" width="180" />
          <el-table-column prop="detail" label="说明" min-width="240" show-overflow-tooltip />
          <el-table-column prop="riskLevel" label="风险" width="90" />
          <el-table-column label="状态" width="110"><template #default="{ row }">{{ reportStatusText(row.status) }}</template></el-table-column>
          <el-table-column prop="createdAt" label="时间" width="170" />
          <el-table-column label="裁决" width="240" fixed="right">
            <template #default="{ row }">
              <template v-if="['PENDING', 'HIDDEN'].includes(row.status)">
                <el-button link type="success" @click="handleReport(row, 'RESTORE')">举报不成立</el-button>
                <el-button link type="danger" @click="handleReport(row, 'DELIST')">违规下架</el-button>
              </template>
              <span v-else class="muted">已裁决</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="商家申诉" name="appeals">
        <el-table :data="appeals" v-loading="loading" border>
          <el-table-column prop="shopId" label="店铺ID" width="100" />
          <el-table-column prop="targetType" label="对象" width="100" />
          <el-table-column prop="targetId" label="对象ID" width="100" />
          <el-table-column prop="reason" label="申诉理由" min-width="300" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="110" />
          <el-table-column prop="createdAt" label="时间" width="170" />
          <el-table-column label="处理" width="220" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING'">
                <el-button link type="success" @click="handleAppeal(row, true)">
                  {{ row.targetType === 'PRODUCT' ? '通过并恢复商品' : (row.targetType === 'SHOP' ? '通过并恢复店铺' : '通过并恢复') }}
                </el-button>
                <el-button link type="danger" @click="handleAppeal(row, false)">驳回</el-button>
              </template>
              <span v-else class="muted">{{ row.resultRemark || '已处理' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { riskApi } from '../../api'

const tab = ref('exceptions')
const loading = ref(false)
const exceptions = ref([])
const reports = ref([])
const appeals = ref([])
const exceptionTotal = ref(0)
const summary = ref({})
const exceptionQuery = reactive({ type: '', status: 'OPEN', keyword: '', page: 1 })

async function loadSummary () {
  try { summary.value = await riskApi.summary() } catch (e) { /* ignore */ }
}

async function loadExceptions () {
  loading.value = true
  try {
    const data = await riskApi.exceptions({ ...exceptionQuery, size: 20 })
    exceptions.value = data.list || []
    exceptionTotal.value = data.total || 0
  } finally { loading.value = false }
}

async function loadReports () {
  loading.value = true
  try {
    const data = await riskApi.reports({ page: 1, size: 50 })
    reports.value = data.list || []
  } finally { loading.value = false }
}

async function loadAppeals () {
  loading.value = true
  try { appeals.value = await riskApi.appeals({}) } finally { loading.value = false }
}

function isProductTarget (row) {
  return row?.targetType === 'PRODUCT' || String(row?.type || '').startsWith('PRODUCT')
}

function isAppeal (row) {
  return row?.type === 'APPEAL'
}

function reportStatusText (status) {
  return {
    PENDING: '待核查',
    HIDDEN: '已临时隐藏',
    RESTORED: '举报不成立·已恢复',
    DELISTED: '违规成立·已下架',
    REJECTED: '已驳回'
  }[status] || status || '-'
}

function loadTab () {
  loadSummary()
  if (tab.value === 'exceptions') loadExceptions()
  else if (tab.value === 'reports') loadReports()
  else loadAppeals()
}

async function loadAll () {
  await Promise.all([loadExceptions(), loadReports(), loadAppeals(), loadSummary()])
}

async function resolve (row, action) {
  try {
    const restoreLabel = isAppeal(row) && isProductTarget(row) ? '恢复上架' : (isAppeal(row) ? '恢复店铺' : '恢复')
    const label = { RESTORE: restoreLabel, DELIST: '下架', CLOSE: '关闭店铺', UPHOLD: '维持驳回', DISMISS: '标记已处理' }[action]
    const { value } = await ElMessageBox.prompt(`请填写${label}原因（会通知商家）`, `处理异常 #${row.id}`, {
      inputValue: label, inputValidator: (v) => (v && v.trim().length >= 2) || '至少 2 个字'
    })
    await riskApi.resolveException(row.id, { action, remark: value })
    ElMessage.success('已处理')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '处理失败')
  }
}

async function handleReport (row, action) {
  try {
    const { value } = await ElMessageBox.prompt('请填写裁决原因', '举报裁决', { inputValidator: (v) => !!v })
    await riskApi.resolveReport(row.id, { action, remark: value })
    ElMessage.success('已裁决')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '操作失败')
  }
}

async function handleAppeal (row, approve) {
  try {
    const { value } = await ElMessageBox.prompt(approve ? '通过原因' : '驳回原因', '处理申诉', { inputValidator: (v) => !!v })
    await riskApi.resolveAppeal(row.id, { approve, remark: value })
    ElMessage.success('已处理')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '操作失败')
  }
}

onMounted(loadAll)
</script>

<style scoped>
.page { padding: 4px; }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 16px; }
.page-head h2 { margin: 0 0 6px; }
.muted { color: #909399; font-size: 13px; }
.stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 16px; }
.stat { background: #fff; border: 1px solid #ebeef5; border-radius: 8px; padding: 14px 16px; display: flex; flex-direction: column; gap: 6px; }
.stat span { color: #909399; font-size: 13px; }
.stat b { font-size: 24px; color: #303133; }
.filters { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.pager { margin-top: 12px; justify-content: flex-end; }
</style>
