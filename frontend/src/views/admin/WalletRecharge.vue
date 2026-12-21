<script setup>
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { adminWalletApi } from '../../api'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'

const loading = ref(true)
const error = ref(false)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const status = ref('WAITING_REVIEW')
const actingId = ref(null)

const tabs = [
  { label: '待审核', value: 'WAITING_REVIEW' },
  { label: '待转账', value: 'PENDING_TRANSFER' },
  { label: '已通过', value: 'APPROVED' },
  { label: '已驳回', value: 'REJECTED' },
  { label: '已取消', value: 'CANCELLED' },
  { label: '全部', value: '' }
]

const statusMeta = {
  PENDING_TRANSFER: { text: '待转账', type: 'warning' },
  WAITING_REVIEW: { text: '待审核', type: 'primary' },
  APPROVED: { text: '已通过', type: 'success' },
  REJECTED: { text: '已驳回', type: 'danger' },
  CANCELLED: { text: '已取消', type: 'info' }
}

function fmtTime (v) {
  return v ? String(v).replace('T', ' ').slice(0, 19) : '-'
}

async function load () {
  loading.value = true
  error.value = false
  try {
    const res = await adminWalletApi.rechargeOrders({
      status: status.value || undefined,
      page: page.value,
      size: size.value
    })
    rows.value = res.list || []
    total.value = res.total || 0
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

function changeTab (val) {
  if (status.value === val) return
  status.value = val
  page.value = 1
  load()
}

function approve (row) {
  ElMessageBox.confirm(
    `确认已收到用户「${row.nickname || row.username}」的转账 ¥${Number(row.amount).toFixed(2)}（充值单 ${row.rechargeNo}，用户填写实际转账 ¥${row.transferAmount != null ? Number(row.transferAmount).toFixed(2) : '未填写'}）吗？确认后喵币将立即到账。`,
    '通过充值审核',
    { type: 'warning', confirmButtonText: '确认到账', cancelButtonText: '取消' }
  )
    .then(async () => {
      if (actingId.value) return
      actingId.value = row.id
      try {
        const res = await adminWalletApi.approve(row.id)
        if (res && res.status === 'REJECTED') {
          ElMessage.warning(`实际转账金额与充值金额不一致或未填写，已自动驳回：${res.rejectReason || ''}`)
        } else {
          ElMessage.success('审核通过，喵币已到账')
        }
        await load()
      } catch (e) {
        ElMessage.error(e?.message || '审核失败，请刷新后重试')
        await load()
      } finally {
        actingId.value = null
      }
    })
    .catch(() => {})
}

function reject (row) {
  ElMessageBox.prompt('请填写驳回原因（买家会在消息通知中看到），驳回后该充值单不可恢复。', '驳回充值审核', {
    confirmButtonText: '确认驳回',
    cancelButtonText: '取消',
    inputType: 'textarea',
    inputPlaceholder: '如：未查询到对应金额到账 / 转账备注未填写充值单号',
    inputValidator: (v) => {
      if (!v || v.trim().length < 2) return '驳回原因至少 2 个字符'
      if (v.trim().length > 200) return '驳回原因不能超过 200 个字符'
      return true
    }
  })
    .then(async ({ value }) => {
      if (actingId.value) return
      actingId.value = row.id
      try {
        await adminWalletApi.reject(row.id, value.trim())
        ElMessage.success('已驳回该充值单')
        await load()
      } catch (e) {
        ElMessage.error(e?.message || '驳回失败，请刷新后重试')
        await load()
      } finally {
        actingId.value = null
      }
    })
    .catch(() => {})
}

watch(page, load)
onMounted(load)
</script>

<template>
  <div class="wallet-admin">
    <div class="page-head">
      <div>
        <h2 class="mm-title">喵币充值审核</h2>
        <div class="mm-muted">核对用户转账后审核：通过则喵币立即到账，驳回则充值单关闭；已处理的单不能重复审核</div>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <div class="mm-card filter-card">
      <div class="status-tabs">
        <button
          v-for="t in tabs"
          :key="t.value"
          type="button"
          class="status-tab"
          :class="{ active: status === t.value }"
          @click="changeTab(t.value)"
        >{{ t.label }}</button>
      </div>
    </div>

    <div class="mm-card table-card">
      <MmSkeleton v-if="loading && !rows.length" type="list" :count="4" />

      <div v-else-if="error" class="state-box">
        <MmError title="充值单加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="load" />
      </div>

      <div v-else-if="!rows.length" class="state-box">
        <MmEmpty icon="🧾" title="暂无充值单" description="切换上方状态看看其他记录" />
      </div>

      <el-table v-else :data="rows" v-loading="loading" style="width: 100%">
        <el-table-column label="充值单号" min-width="190">
          <template #default="{ row }">
            <span class="mono strong">{{ row.rechargeNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="用户" min-width="160">
          <template #default="{ row }">
            <div class="strong">{{ row.nickname || row.username }}</div>
            <div class="muted">@{{ row.username }} · ID {{ row.userId }}</div>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="120" align="right">
          <template #default="{ row }">
            <span class="amount">¥{{ Number(row.amount).toFixed(2) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="实际转账金额" width="130" align="right">
          <template #default="{ row }">
            <span v-if="row.transferAmount != null" class="amount">¥{{ Number(row.transferAmount).toFixed(2) }}</span>
            <span v-else class="muted">未填写</span>
          </template>
        </el-table-column>
        <el-table-column label="实际转账时间" min-width="170">
          <template #default="{ row }">{{ fmtTime(row.transferTime) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusMeta[row.status]?.type || 'info'" effect="light" round>
              {{ statusMeta[row.status]?.text || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="驳回原因" min-width="200">
          <template #default="{ row }">
            <span v-if="row.rejectReason" class="reject-text">{{ row.rejectReason }}</span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" min-width="170">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="审核时间" min-width="170">
          <template #default="{ row }">{{ fmtTime(row.reviewedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'WAITING_REVIEW'">
              <el-button
                type="primary"
                size="small"
                round
                :loading="actingId === row.id"
                :disabled="!!actingId && actingId !== row.id"
                @click="approve(row)"
              >通过</el-button>
              <el-button
                type="danger"
                plain
                size="small"
                round
                :loading="actingId === row.id"
                :disabled="!!actingId && actingId !== row.id"
                @click="reject(row)"
              >驳回</el-button>
            </template>
            <span v-else class="muted">已处理</span>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager" v-if="total > size && !error">
        <el-pagination
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="prev, pager, next, total"
          background
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--mm-space-4);
}

.filter-card {
  padding: var(--mm-space-3) var(--mm-space-4);
  margin-bottom: var(--mm-space-4);
}

.status-tabs {
  display: flex;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
}

.status-tab {
  border: none;
  background: transparent;
  padding: var(--mm-space-2) var(--mm-space-3);
  min-height: var(--mm-control-h-pc);
  border-radius: var(--mm-radius-pill);
  cursor: pointer;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  transition: all var(--mm-transition);
}

.status-tab:hover {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.status-tab.active {
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  font-weight: 600;
  box-shadow: 0 3px 8px rgba(var(--mm-color-primary-rgb), 0.22);
}

.table-card {
  padding: var(--mm-space-4);
}

.state-box {
  min-height: 240px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.strong {
  font-weight: 600;
  color: var(--mm-text-1);
}

.muted {
  color: var(--mm-text-3);
  font-size: var(--mm-font-xs);
}

.amount {
  color: var(--mm-color-price);
  font-weight: 700;
  font-size: var(--mm-font-md);
}

.reject-text {
  color: var(--mm-color-error);
  font-size: var(--mm-font-xs);
  word-break: break-all;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--mm-space-4);
}

@media (max-width: 767px) {
  .page-head :deep(.el-button) {
    width: 100%;
  }

  .table-card {
    padding: var(--mm-space-3);
    overflow-x: auto;
  }

  .status-tab {
    min-height: var(--mm-control-h);
  }

  .pager {
    justify-content: center;
  }
}
</style>