<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, reactive, ref } from 'vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminWalletApi } from '../../api'
import { useUserStore } from '../../stores/user'

const userStore = useUserStore()
const isSuperAdmin = computed(() => (userStore.roles || []).includes('SUPER_ADMIN'))

const loading = ref(true)
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const status = ref('WAITING_REVIEW')
const selectedRows = ref([])
const refreshing = ref(false)

const statusTabs = [
  { value: 'WAITING_REVIEW', label: '待审核' },
  { value: 'FIRST_APPROVED', label: '待终审' },
  { value: 'PENDING_TRANSFER', label: '待转账' },
  { value: 'APPROVED', label: '已到账' },
  { value: 'REJECTED', label: '已驳回' },
  { value: 'CANCELLED', label: '已取消/超时' },
  { value: '', label: '全部' }
]
const statusText = {
  PENDING_TRANSFER: '待转账',
  WAITING_REVIEW: '待审核',
  FIRST_APPROVED: '待终审',
  APPROVED: '已到账',
  REJECTED: '已驳回',
  CANCELLED: '已取消/超时'
}
const statusType = {
  PENDING_TRANSFER: 'info',
  WAITING_REVIEW: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'info'
}

function fmt (v) {
  const n = Number(v || 0)
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
function fmtTime (v) {
  if (!v) return '-'
  return String(v).replace('T', ' ').slice(0, 19)
}
function isLarge (row) {
  return Number(row.amount || 0) >= 500 || Number(row.transferAmount || 0) >= 500
}
function canSelect (row) {
  return row.status === 'WAITING_REVIEW' || row.status === 'FIRST_APPROVED'
}

async function load () {
  loading.value = true
  try {
    const data = await adminWalletApi.rechargeOrders({ status: status.value || undefined, page: page.value, size: size.value })
    list.value = data.list || []
    total.value = data.total || 0
    selectedRows.value = []
  } catch (e) {
    ElMessage.error(e?.message || '加载充值审核列表失败')
  } finally {
    loading.value = false
  }
}
function handleTab (v) {
  status.value = v
  page.value = 1
  load()
}
function handleSelection (rows) {
  selectedRows.value = rows
}
function handlePage (p) {
  page.value = p
  load()
}
async function refreshAfterAction () {
  refreshing.value = true
  try {
    await load()
  } finally {
    refreshing.value = false
  }
}

// ---------------- 单笔审核通过 ----------------
const approveDialog = ref(false)
const approving = ref(false)
const approveRow = ref(null)
const approveForm = reactive({ approvedAmount: '', remark: '', adminPassword: '' })
const approveIsLarge = computed(() => !!approveRow.value && isLarge(approveRow.value))
const approveIsFinalReview = computed(() => approveRow.value?.status === 'FIRST_APPROVED')
const approveSameAdmin = computed(() => approveIsFinalReview.value
  && approveRow.value?.firstReviewer != null
  && Number(approveRow.value.firstReviewer) === Number(userStore.user?.userId))

function openApprove (row) {
  approveRow.value = row
  approveForm.approvedAmount = String(row.status === 'FIRST_APPROVED' ? (row.firstApprovedAmount ?? row.transferAmount ?? row.amount ?? '') : (row.transferAmount ?? row.amount ?? ''))
  approveForm.remark = ''
  approveForm.adminPassword = ''
  approveDialog.value = true
}
async function submitApprove () {
  if (!approveRow.value || approving.value) return
  const raw = String(approveForm.approvedAmount ?? '').trim()
  if (!/^\d+(\.\d{1,2})?$/.test(raw) || !(Number(raw) > 0)) {
    ElMessage.warning('请填写正确的实际批准金额（大于 0，最多两位小数）')
    return
  }
  const isFinalReview = approveRow.value.status === 'FIRST_APPROVED'
  if (isLarge(approveRow.value) && isFinalReview && !isSuperAdmin.value) {
    ElMessage.error('大额充值已完成首审，终审必须由超级管理员完成')
    return
  }
  if (approveSameAdmin.value && !approveForm.adminPassword.trim()) {
    ElMessage.warning('本站仅一名超管，请输入当前账号密码完成大额充值二次确认')
    return
  }
  let confirmLarge = false
  if (isLarge(approveRow.value)) {
    try {
      await ElMessageBox.confirm(
        isFinalReview
          ? (approveSameAdmin.value
              ? `该笔充值涉及大额（申请 ¥${fmt(approveRow.value.amount)}，实际转账 ¥${fmt(approveRow.value.transferAmount)}），本站仅一名超管，将通过本人密码二次确认后终审并入账 ¥${fmt(raw)}。`
              : `该笔充值涉及大额（申请 ¥${fmt(approveRow.value.amount)}，实际转账 ¥${fmt(approveRow.value.transferAmount)}），终审通过后将立即入账 ¥${fmt(raw)}。单超管站点需输入当前账号密码完成二次确认。`)
          : `该笔充值涉及大额（申请 ¥${fmt(approveRow.value.amount)}，实际转账 ¥${fmt(approveRow.value.transferAmount)}）。本次仅完成首审，不会立即入账；单超管站点随后由当前超管输入密码完成终审。请确认已核对真实到账记录。`,
        isFinalReview ? '大额充值终审确认' : '大额充值首审确认',
        { type: 'warning', confirmButtonText: isFinalReview ? '确认终审入账' : '确认首审', cancelButtonText: '取消' }
      )
      confirmLarge = true
    } catch {
      return
    }
  }
  approving.value = true
  try {
    const res = await adminWalletApi.approve(approveRow.value.id, {
      approvedAmount: Number(raw),
      confirmLarge,
      remark: approveForm.remark,
      adminPassword: approveSameAdmin.value ? approveForm.adminPassword : undefined
    })
    if (res?.status === 'FIRST_APPROVED') ElMessage.success('已完成首审，待当前超管输入密码终审后入账')
    else ElMessage.success(`审核通过，已按 ¥${fmt(raw)} 入账`)
    approveDialog.value = false
    await refreshAfterAction()
  } catch (e) {
    ElMessage.error(e?.message || '审核失败')
  } finally {
    approving.value = false
  }
}

// ---------------- 批量审核通过 ----------------
const batchDialog = ref(false)
const batchSubmitting = ref(false)
const batchRows = ref([])
const batchRemark = ref('')
const batchErrors = ref([])

function openBatch () {
  const rows = (selectedRows.value || []).filter(r => r.status === 'WAITING_REVIEW')
  if (!rows.length) {
    ElMessage.warning('请先勾选待审核的充值单')
    return
  }
  batchRows.value = rows.map(r => ({
    id: r.id,
    rechargeNo: r.rechargeNo,
    username: r.username,
    amount: r.amount,
    transferAmount: r.transferAmount,
    transferRemark: r.transferRemark,
    approvedAmount: String(r.transferAmount ?? r.amount ?? '')
  }))
  batchRemark.value = ''
  batchErrors.value = []
  batchDialog.value = true
}
async function submitBatch () {
  if (batchSubmitting.value) return
  for (const row of batchRows.value) {
    const raw = String(row.approvedAmount ?? '').trim()
    if (!/^\d+(\.\d{1,2})?$/.test(raw) || !(Number(raw) > 0)) {
      ElMessage.warning(`充值单 ${row.rechargeNo} 的实际批准金额不正确`)
      return
    }
  }
  const largeRows = batchRows.value.filter(r => Number(r.amount || 0) >= 500 || Number(r.transferAmount || 0) >= 500 || Number(r.approvedAmount || 0) >= 500)
  if (largeRows.length && !isSuperAdmin.value) {
    ElMessage.error('所选批次包含大额充值（≥ ¥500），需超级管理员审核')
    return
  }
  let confirmLarge = false
  if (largeRows.length) {
    try {
      await ElMessageBox.confirm(
        `所选批次中有 ${largeRows.length} 笔大额充值（≥ ¥500），批量通过需超级管理员二次确认。`,
        '大额充值二次确认',
        { type: 'warning', confirmButtonText: '确认批量通过', cancelButtonText: '取消' }
      )
      confirmLarge = true
    } catch {
      return
    }
  }
  batchSubmitting.value = true
  batchErrors.value = []
  try {
    const res = await adminWalletApi.batchApprove({
      items: batchRows.value.map(r => ({ id: r.id, approvedAmount: Number(String(r.approvedAmount).trim()) })),
      confirmLarge,
      remark: batchRemark.value
    })
    const failed = res.results?.filter(r => !r.success) || []
    if (failed.length) {
      batchErrors.value = failed.map(r => {
        const row = batchRows.value.find(x => x.id === r.id)
        return `${row?.rechargeNo || 'ID ' + r.id}：${r.message || '审核失败'}`
      })
      ElMessage.warning(`批量审核完成：成功 ${res.success} 笔，失败 ${res.failed} 笔`)
    } else {
      ElMessage.success(`批量审核完成：成功 ${res.success} 笔`)
      batchDialog.value = false
    }
    await refreshAfterAction()
  } catch (e) {
    ElMessage.error(e?.message || '批量审核失败')
  } finally {
    batchSubmitting.value = false
  }
}

// ---------------- 驳回 ----------------
const rejectDialog = ref(false)
const rejecting = ref(false)
const rejectRow = ref(null)
const rejectPresets = ['未到账', '金额不符', '备注没写单号', '重复申请']
const rejectReasons = ref([])
const rejectExtra = ref('')

function openReject (row) {
  rejectRow.value = row
  rejectReasons.value = []
  rejectExtra.value = ''
  rejectDialog.value = true
}
async function submitReject () {
  if (!rejectRow.value || rejecting.value) return
  const extra = rejectExtra.value.trim()
  if (!rejectReasons.value.length && !extra) {
    ElMessage.warning('请选择或填写驳回原因')
    return
  }
  const reason = [...rejectReasons.value, extra].filter(Boolean).join('；')
  if (reason.length < 2) {
    ElMessage.warning('驳回原因至少 2 个字')
    return
  }
  rejecting.value = true
  try {
    await adminWalletApi.reject(rejectRow.value.id, reason)
    ElMessage.success('已驳回该充值单并通知用户')
    rejectDialog.value = false
    await refreshAfterAction()
  } catch (e) {
    ElMessage.error(e?.message || '驳回失败')
  } finally {
    rejecting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page-wrap">
    <div class="page-head">
      <div>
        <h2>喵币充值审核</h2>
        <p class="sub">只认真实到账记录：按实际到账金额批准入账；转账备注/流水号全局唯一核销；大额充值（≥ ¥500）首审后由当前超管输入密码二次确认终审，终审通过才入账。</p>
      </div>
      <div class="head-actions">
        <el-button :loading="refreshing" @click="refreshAfterAction">刷新</el-button>
        <el-button type="primary" :disabled="!selectedRows.length" @click="openBatch">批量通过（{{ selectedRows.length }}）</el-button>
      </div>
    </div>

    <div class="mm-card">
      <div class="tabs-row">
        <el-radio-group :model-value="status" @change="handleTab">
          <el-radio-button v-for="t in statusTabs" :key="t.value" :label="t.value">{{ t.label }}</el-radio-button>
        </el-radio-group>
      </div>

      <MmSkeleton v-if="loading" type="list" :count="5" />
      <el-table
        v-else
        :data="list"
        row-key="id"
        border
        stripe
        @selection-change="handleSelection"
      >
        <el-table-column type="selection" width="46" :selectable="canSelect" />
        <el-table-column label="充值单号" min-width="185">
          <template #default="{ row }">
            <MmCopyId :value="row.rechargeNo" tip="点击复制充值单号" :width="160" />
            <div class="small muted">{{ fmtTime(row.createdAt) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="用户" min-width="130">
          <template #default="{ row }">
            <div>{{ row.username }}</div>
            <div class="small muted">{{ row.nickname || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="申请金额" width="112" align="right">
          <template #default="{ row }"><b>¥{{ fmt(row.amount) }}</b></template>
        </el-table-column>
        <el-table-column label="实际转账金额" width="126" align="right">
          <template #default="{ row }">
            <span v-if="row.transferAmount != null" :class="{ danger: Number(row.transferAmount) !== Number(row.amount) }">
              ¥{{ fmt(row.transferAmount) }}
            </span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="转账备注/流水号" min-width="160">
          <template #default="{ row }">
            <span v-if="row.transferRemark" class="mono">{{ row.transferRemark }}</span>
            <span v-else class="muted">未填写</span>
            <div v-if="row.transferAccount" class="small muted">付款账户：{{ row.transferAccount }}</div>
            <div v-if="row.transferTime" class="small muted">{{ fmtTime(row.transferTime) }}</div>
            <div v-if="row.proofImageUrl" style="margin-top:4px"><el-image :src="resolveFileUrl(row.proofImageUrl)" :preview-src-list="[resolveFileUrl(row.proofImageUrl)]" fit="cover" style="width:44px;height:44px;border-radius:6px" preview-teleported /></div>
            <span v-else class="small danger">无凭证（禁止入账）</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="108">
          <template #default="{ row }">
            <MmStatusTag :value="row.status" :label="statusText[row.status] || row.status" />
          </template>
        </el-table-column>
        <el-table-column label="批准/驳回结果" min-width="190">
          <template #default="{ row }">
            <template v-if="row.status === 'APPROVED'">
              <div>批准入账：<b class="success">¥{{ fmt(row.approvedAmount ?? row.amount) }}</b></div>
              <div v-if="row.reviewRemark" class="small muted">备注：{{ row.reviewRemark }}</div>
              <div class="small muted">{{ fmtTime(row.reviewedAt) }}</div>
            </template>
            <template v-else-if="row.status === 'REJECTED'">
              <div class="small">原因：{{ row.rejectReason || '-' }}</div>
              <div class="small muted">{{ fmtTime(row.reviewedAt) }}</div>
            </template>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <template v-if="row.status === 'WAITING_REVIEW' || row.status === 'FIRST_APPROVED'">
              <el-button link type="primary" :disabled="!row.proofImageUrl || !row.transferRemark || !row.transferAccount" @click="openApprove(row)">{{ row.status === 'FIRST_APPROVED' ? '终审通过' : (isLarge(row) ? '首审通过' : '审核通过') }}</el-button>
              <el-button link type="danger" @click="openReject(row)">驳回</el-button>
            </template>
            <span v-else class="muted">已处理</span>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-box">{{ loading ? '加载中…' : '暂无充值单' }}</div>
        </template>
      </el-table>

      <div class="pager-row">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="size"
          :current-page="page"
          @current-change="handlePage"
        />
      </div>
    </div>

    <!-- 单笔通过 -->
    <el-dialog v-model="approveDialog" :title="approveIsFinalReview ? '大额充值终审' : (approveIsLarge ? '大额充值首审' : '审核通过充值单')" width="520px" :close-on-click-modal="false">
      <div v-if="approveRow" class="dialog-info">
        <div>充值单：<b>{{ approveRow.rechargeNo }}</b> · 用户：{{ approveRow.username }}</div>
        <div class="compare-grid">
          <div><span class="muted">申请金额</span><b>¥{{ fmt(approveRow.amount) }}</b></div>
          <div><span class="muted">用户填写实际转账</span><b>¥{{ fmt(approveRow.transferAmount) }}</b></div>
          <div><span class="muted">转账备注/流水号</span><b class="mono">{{ approveRow.transferRemark || '未填写' }}</b></div>
          <div><span class="muted">付款账户/尾号</span><b>{{ approveRow.transferAccount || '未填写' }}</b></div>
          <div><span class="muted">转账凭证</span><el-image v-if="approveRow.proofImageUrl" :src="resolveFileUrl(approveRow.proofImageUrl)" :preview-src-list="[resolveFileUrl(approveRow.proofImageUrl)]" fit="contain" style="width:80px;height:80px;margin-top:4px" preview-teleported /><b v-else class="danger">缺少凭证，不可入账</b></div>
        </div>
        <div v-if="approveIsLarge" class="large-tip">
          <template v-if="approveIsFinalReview">
            <template v-if="approveSameAdmin">
              本站仅一名超级管理员：请输入当前账号密码完成二次确认，通过后立即入账，审计日志会记录“同人二次确认”。
            </template>
            <template v-else>
              大额充值终审：仅超级管理员可提交；单超管站点输入当前账号密码完成二次确认，通过后立即入账{{ isSuperAdmin ? '' : '，当前账号无权终审' }}
            </template>
          </template>
          <template v-else>
            大额充值首审：本次只记录复核人，不会立即入账；随后由当前超管输入账号密码完成二次确认终审。
          </template>
        </div>
      </div>
      <el-form label-position="top">
        <el-form-item label="实际批准到账金额（元）" required>
          <el-input v-model="approveForm.approvedAmount" inputmode="decimal" :disabled="approveIsFinalReview" placeholder="按真实到账记录填写，可与申请金额不同">
            <template #prefix>¥</template>
          </el-input>
          <div class="hint">例：用户申请 100，实际到账 1，则填 1 并按 1 入账；剩余不补。</div>
        </el-form-item>
        <el-form-item v-if="approveSameAdmin" label="当前账号密码（单超管二次确认）" required>
          <el-input v-model="approveForm.adminPassword" type="password" show-password autocomplete="new-password" placeholder="输入当前登录超管密码" />
          <div class="hint">仅用于本次终审身份核验，不会写入日志或明文保存。</div>
        </el-form-item>
        <el-form-item label="审核备注（可选）">
          <el-input v-model="approveForm.remark" maxlength="200" show-word-limit placeholder="如：银行流水已核对" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="approving" @click="approveDialog = false">取消</el-button>
        <el-button type="primary" :loading="approving" :disabled="approveIsLarge && approveIsFinalReview && !isSuperAdmin" @click="submitApprove">{{ approveIsFinalReview ? '确认终审并入账' : (approveIsLarge ? '确认首审' : '确认批准入账') }}</el-button>
      </template>
    </el-dialog>

    <!-- 批量通过 -->
    <el-dialog v-model="batchDialog" title="批量审核通过" width="760px" :close-on-click-modal="false">
      <el-alert type="info" :closable="false" show-icon title="逐笔核对实际到账金额后再批准；每笔转账备注只能核销一次。" />
      <el-table :data="batchRows" border size="small" style="margin-top: 12px">
        <el-table-column label="充值单号" min-width="170"><template #default="{ row }"><MmCopyId :value="row.rechargeNo" tip="点击复制充值单号" :width="150" /></template></el-table-column>
        <el-table-column prop="username" label="用户" width="100" />
        <el-table-column label="申请金额" width="100" align="right">
          <template #default="{ row }">¥{{ fmt(row.amount) }}</template>
        </el-table-column>
        <el-table-column label="实际转账" width="100" align="right">
          <template #default="{ row }">¥{{ fmt(row.transferAmount) }}</template>
        </el-table-column>
        <el-table-column prop="transferRemark" label="转账备注/流水号" min-width="130" />
        <el-table-column label="实际批准金额（元）" width="170">
          <template #default="{ row }">
            <el-input v-model="row.approvedAmount" size="small" inputmode="decimal" />
          </template>
        </el-table-column>
      </el-table>
      <el-alert v-if="batchErrors.length" type="error" :closable="false" show-icon title="部分充值单审核失败" style="margin-top: 12px">
        <div v-for="(err, i) in batchErrors" :key="i">{{ err }}</div>
      </el-alert>
      <el-form label-position="top" style="margin-top: 12px">
        <el-form-item label="批次备注（可选）">
          <el-input v-model="batchRemark" maxlength="200" placeholder="如：已核对当日银行流水" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="batchSubmitting" @click="batchDialog = false">取消</el-button>
        <el-button type="primary" :loading="batchSubmitting" @click="submitBatch">确认批量通过</el-button>
      </template>
    </el-dialog>

    <!-- 驳回 -->
    <el-dialog v-model="rejectDialog" title="驳回充值单" width="520px" :close-on-click-modal="false">
      <div v-if="rejectRow" class="dialog-info">
        充值单 <b>{{ rejectRow.rechargeNo }}</b> · 用户 {{ rejectRow.username }} · 申请 ¥{{ fmt(rejectRow.amount) }}
      </div>
      <el-form label-position="top">
        <el-form-item label="常用驳回原因（可多选）">
          <el-checkbox-group v-model="rejectReasons">
            <el-checkbox v-for="r in rejectPresets" :key="r" :label="r">{{ r }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="补充说明（可选）">
          <el-input v-model="rejectExtra" type="textarea" :rows="2" maxlength="160" show-word-limit placeholder="可补充具体情况，用户会看到完整驳回原因" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="rejecting" @click="rejectDialog = false">取消</el-button>
        <el-button type="danger" :loading="rejecting" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-wrap { padding-bottom: 24px; }
.page-head { display: flex; justify-content: space-between; gap: 16px; align-items: flex-start; margin-bottom: 14px; }
.page-head h2 { margin: 0 0 6px; font-size: 20px; }
.sub { margin: 0; color: #6b7280; font-size: 13px; line-height: 1.6; }
.head-actions { display: flex; gap: 8px; flex-shrink: 0; }
.tabs-row { margin-bottom: 12px; overflow-x: auto; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; }
.small { font-size: 12px; line-height: 1.5; }
.muted { color: #9ca3af; }
.danger { color: #dc2626; font-weight: 600; }
.success { color: #16a34a; }
.pager-row { display: flex; justify-content: flex-end; margin-top: 14px; }
.empty-box { padding: 30px 0; color: #9ca3af; }
.dialog-info { margin-bottom: 14px; line-height: 1.7; }
.compare-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin-top: 10px; padding: 10px; background: #f8fafc; border-radius: 8px; }
.compare-grid > div { display: flex; flex-direction: column; gap: 4px; }
.large-tip { margin-top: 10px; padding: 8px 10px; background: #fff7ed; color: #b45309; border-radius: 6px; font-size: 13px; }
.hint { margin-top: 4px; color: #9ca3af; font-size: 12px; line-height: 1.5; }
</style>
