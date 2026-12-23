<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { walletApi } from '../../api'
import { PAY_QR } from '../../config'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import { formatTime } from '../../utils/format'
import { uploadImageFile } from '../../utils/upload'
import { resolveFileUrl } from '../../config'

const route = useRoute()
const router = useRouter()

const MAX_AMOUNT = 50000
const quickAmounts = [10, 50, 100, 200, 500]

const loadingOverview = ref(true)
const overviewError = ref(false)
const balance = ref(0)

const amount = ref('')
const creating = ref(false)
const confirming = ref(false)
const currentOrder = ref(null)
const payChannel = ref('WECHAT')

const myLoading = ref(true)
const myError = ref(false)
const myOrders = ref([])

// 「我已转账」弹窗：填写实际转账金额与时间
const confirmDialog = ref(false)
const canceling = ref(false)
const transferForm = ref({ transferAmount: '', transferTime: '', transferRemark: '', transferAccount: '', proofImageUrl: '' })
const proofUploading = ref(false)
async function uploadProof(options) {
  proofUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    transferForm.value.proofImageUrl = url
    ElMessage.success('转账凭证上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || '凭证上传失败')
    options.onError?.(e)
  } finally {
    proofUploading.value = false
  }
}

const channels = [
  { key: 'WECHAT', label: '微信支付', icon: '', tip: '打开微信扫一扫，转账到下方收款码' },
  { key: 'ALIPAY', label: '支付宝', icon: '', tip: '打开支付宝扫一扫，转账到下方收款码' }
]

const statusMeta = {
  PENDING_TRANSFER: { text: '待转账', type: 'warning' },
  WAITING_REVIEW: { text: '待审核', type: 'primary' },
  FIRST_APPROVED: { text: '待终审', type: 'warning' },
  APPROVED: { text: '已通过', type: 'success' },
  REJECTED: { text: '已驳回', type: 'danger' },
  CANCELLED: { text: '已取消', type: 'info' }
}

const redirectPath = computed(() => {
  const r = route.query.redirect
  if (typeof r === 'string' && r.startsWith('/') && !r.startsWith('//')) return r
  return ''
})

const qrUrl = computed(() => PAY_QR[payChannel.value] || PAY_QR.WECHAT)

function fmt (v) {
  return Number(v || 0).toFixed(2)
}

function fmtTime (v) {
  return formatTime(v)
}

async function loadOverview () {
  loadingOverview.value = true
  overviewError.value = false
  try {
    const ov = await walletApi.overview()
    balance.value = Number(ov?.balance || 0)
  } catch (e) {
    overviewError.value = true
  } finally {
    loadingOverview.value = false
  }
}

async function loadMyOrders () {
  myLoading.value = true
  myError.value = false
  try {
    const res = await walletApi.rechargeOrders({ page: 1, size: 20 })
    myOrders.value = res.list || []
  } catch (e) {
    myError.value = true
  } finally {
    myLoading.value = false
  }
}

function pickQuick (v) {
  amount.value = String(v)
}

function validateAmount () {
  const raw = String(amount.value ?? '').trim()
  if (!raw) return '请填写充值金额'
  if (!/^\d+(\.\d{1,2})?$/.test(raw)) return '请输入正确金额，最多两位小数'
  const n = Number(raw)
  if (!(n > 0)) return '充值金额必须大于 0'
  if (n > MAX_AMOUNT) return `单笔充值金额不能超过 ¥${MAX_AMOUNT}`
  return ''
}

async function createOrder () {
  if (creating.value) return
  const msg = validateAmount()
  if (msg) {
    ElMessage.warning(msg)
    return
  }
  try {
    await ElMessageBox.confirm(`确认申请充值 ¥${Number(amount.value).toFixed(2)} 喵币吗？生成充值单后请按页面提示扫码转账，实际到账以平台核实的银行流水为准。`, '确认充值金额', {
      type: 'warning',
      confirmButtonText: '确认生成',
      cancelButtonText: '再改一下'
    })
  } catch (e) {
    return
  }
  creating.value = true
  try {
    const order = await walletApi.createRecharge(Number(amount.value))
    currentOrder.value = order
    payChannel.value = 'WECHAT'
    ElMessage.success('充值单已生成，请扫码转账')
    loadMyOrders()
    window.scrollTo({ top: 0, behavior: 'smooth' })
  } catch (e) {
    ElMessage.error(e?.message || '创建充值单失败，请稍后再试')
  } finally {
    creating.value = false
  }
}

function nowText () {
  // 转账时间统一按北京时间填写，避免浏览器所在时区与服务端业务时区不一致导致校验失败
  const parts = new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23'
  }).formatToParts(new Date())
  const m = {}
  parts.forEach((p) => {
    if (p.type !== 'literal') m[p.type] = p.value
  })
  return `${m.year}-${m.month}-${m.day} ${m.hour}:${m.minute}:${m.second}`
}

function openConfirmDialog () {
  if (!currentOrder.value || confirming.value) return
  transferForm.value = {
    transferAmount: fmt(currentOrder.value.amount),
    transferTime: nowText(),
    transferRemark: currentOrder.value.rechargeNo || '',
    transferAccount: '',
    proofImageUrl: ''
  }
  confirmDialog.value = true
}

async function submitConfirmTransfer () {
  if (!currentOrder.value || confirming.value) return
  const rawAmt = String(transferForm.value.transferAmount ?? '').trim()
  if (!/^\d+(\.\d{1,2})?$/.test(rawAmt) || !(Number(rawAmt) > 0)) {
    ElMessage.warning('请填写正确的实际转账金额（大于 0，最多两位小数）')
    return
  }
  if (!transferForm.value.transferTime) {
    ElMessage.warning('请选择实际转账时间')
    return
  }
  const transferRemark = String(transferForm.value.transferRemark ?? '').trim()
  if (Number(rawAmt) !== Number(currentOrder.value.amount)) {
    ElMessage.warning(`实际转账金额必须与充值申请金额 ¥${fmt(currentOrder.value.amount)} 一致，否则请重新转账`)
    return
  }
  if (transferRemark.length < 4 || transferRemark.length > 100) {
    ElMessage.warning('请填写 4~100 个字符的转账备注/流水号，每笔转账只能核销一次')
    return
  }
  const account = String(transferForm.value.transferAccount || '').trim()
  if (account.length < 4) { ElMessage.warning('请填写付款账户名或银行卡尾号（至少 4 位）'); return }
  if (!/^(\/|https?:\/\/)/.test(String(transferForm.value.proofImageUrl || '')) || String(transferForm.value.proofImageUrl).includes('[object')) {
    ElMessage.warning('请上传转账成功页面截图作为凭证')
    return
  }
  confirming.value = true
  try {
    const order = await walletApi.confirmTransfer(currentOrder.value.id, {
      transferAmount: Number(rawAmt),
      transferTime: transferForm.value.transferTime,
      transferRemark,
      transferAccount: account,
      proofImageUrl: transferForm.value.proofImageUrl
    })
    currentOrder.value = order
    confirmDialog.value = false
    await Promise.all([loadMyOrders(), loadOverview()])
    ElMessage.success('已提交，等待管理员审核，审核通过后喵币自动到账')
  } catch (e) {
    ElMessage.error(e?.message || '提交失败，请稍后再试')
  } finally {
    confirming.value = false
  }
}

function cancelOrder (order) {
  const target = order || currentOrder.value
  if (!target || canceling.value) return
  ElMessageBox.confirm(
    `取消后充值单 ${target.rechargeNo} 将失效，需重新发起充值。确认取消吗？`,
    '取消充值单',
    { type: 'warning', confirmButtonText: '确认取消', cancelButtonText: '再想想' }
  )
    .then(async () => {
      canceling.value = true
      try {
        const updated = await walletApi.cancelRecharge(target.id)
        if (currentOrder.value && currentOrder.value.id === updated.id) {
          currentOrder.value = updated
        }
        ElMessage.success('充值单已取消')
        await loadMyOrders()
      } catch (e) {
        ElMessage.error(e?.message || '取消失败，请刷新后重试')
        await loadMyOrders()
      } finally {
        canceling.value = false
      }
    })
    .catch(() => {})
}

function resumeOrder (order) {
  currentOrder.value = order
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function resetForm () {
  currentOrder.value = null
}

async function copyText (text, label) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(`${label}已复制`)
  } catch (e) {
    ElMessage.warning(`复制失败，请手动长按复制${label}`)
  }
}

function goNext () {
  if (redirectPath.value) router.push(redirectPath.value)
  else router.push('/wallet')
}

onMounted(() => {
  loadOverview()
  loadMyOrders()
})
</script>

<template>
  <div class="mm-page recharge-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">充值喵币</h1>
        <div class="mm-muted">1 喵币 = 1 元，转账后由平台管理员审核，审核通过自动到账</div>
      </div>
      <MmButton @click="router.push('/wallet')">我的钱包</MmButton>
    </div>

    <!-- 当前余额 -->
    <div class="balance-bar">
      <span>当前喵币余额</span>
      <template v-if="loadingOverview">
        <span class="bal-loading">加载中...</span>
      </template>
      <template v-else-if="overviewError">
        <button type="button" class="link-btn" @click="loadOverview">余额获取失败，点击重试</button>
      </template>
      <template v-else>
        <b class="bal-num">{{ fmt(balance) }} 喵币</b>
      </template>
    </div>

    <div class="recharge-grid">
      <!-- 左侧：填写金额 / 转账 -->
      <div class="main-card">
        <!-- 第一步：填写金额 -->
        <template v-if="!currentOrder">
          <div class="step-title"><span class="step-no">1</span> 填写充值金额</div>
          <div class="quick-row">
            <button
              v-for="q in quickAmounts"
              :key="q"
              type="button"
              class="quick-chip"
              :class="{ active: String(q) === String(amount) }"
              @click="pickQuick(q)"
            >¥{{ q }}</button>
          </div>
          <div class="amount-input-wrap">
            <span class="yen">¥</span>
            <el-input
              v-model="amount"
              size="large"
              placeholder="请输入充值金额"
              inputmode="decimal"
              maxlength="10"
              @keyup.enter="createOrder"
            />
          </div>
          <div class="amount-tip">单笔充值 ¥0.01 ~ ¥{{ MAX_AMOUNT }}，最多两位小数</div>
          <MmButton type="primary" size="lg" block :loading="creating" :disabled="creating" @click="createOrder">
            {{ creating ? '生成充值单中...' : '生成充值单' }}
          </MmButton>
        </template>

        <!-- 第二步：扫码转账 -->
        <template v-else-if="currentOrder.status === 'PENDING_TRANSFER'">
          <div class="step-title"><span class="step-no">2</span> 扫码转账</div>

          <div class="order-brief">
            <div>
              <span class="mm-muted">充值单号</span>
              <div class="order-no">
                <b>{{ currentOrder.rechargeNo }}</b>
                <button type="button" class="link-btn" @click="copyText(currentOrder.rechargeNo, '充值单号')">复制</button>
              </div>
            </div>
            <div class="brief-amount">
              <span class="mm-muted">需转账金额</span>
              <b class="pay-amount">¥{{ fmt(currentOrder.amount) }}</b>
            </div>
          </div>

          <div class="channel-tabs">
            <button
              v-for="c in channels"
              :key="c.key"
              type="button"
              class="channel-tab"
              :class="{ active: payChannel === c.key }"
              @click="payChannel = c.key"
            >
              <span>{{ c.icon }}</span> {{ c.label }}
            </button>
          </div>

          <div class="qr-box">
            <img :src="qrUrl" :alt="payChannel === 'WECHAT' ? '微信收款码' : '支付宝收款码'" class="qr-img" />
            <div class="qr-tip">
              {{ payChannel === 'WECHAT' ? channels[0].tip : channels[1].tip }}
            </div>
            <div class="pay-remark">
              转账备注请填写：<b>{{ currentOrder.rechargeNo }}</b>
              <button type="button" class="link-btn" @click="copyText(currentOrder.rechargeNo, '充值单号')">复制</button>
            </div>
            <div class="qr-warn"><div>请注意：请务必在转账备注中填写充值单号，否则可能无法核实到账；</div><div>转账金额需与充值单金额完全一致，平台只认实际到账记录。</div></div>
          </div>

          <div class="step-actions">
            <MmButton type="primary" size="lg" block :loading="confirming" :disabled="confirming || canceling" @click="openConfirmDialog">
              {{ confirming ? '提交中...' : '我已转账' }}
            </MmButton>
            <MmButton block :loading="canceling" :disabled="confirming || canceling" @click="cancelOrder(currentOrder)">
              {{ canceling ? '取消中...' : '取消充值单' }}
            </MmButton>
            <MmButton block :disabled="confirming || canceling" @click="resetForm">返回重新填写金额</MmButton>
            <div class="expire-tip">超过 24 小时未提交转账，充值单会自动取消</div>
          </div>
        </template>

        <!-- 待审核 -->
        <template v-else-if="currentOrder.status === 'WAITING_REVIEW'">
          <div class="result-box waiting">
            <div class="result-icon">⏳</div>
            <div class="result-title">已提交，等待管理员审核</div>
            <div class="mm-muted">充值单 {{ currentOrder.rechargeNo }} · ¥{{ fmt(currentOrder.amount) }}</div>
            <div class="mm-muted">平台核实转账到账后，喵币会自动进入你的钱包，请耐心等待</div>
            <div class="result-actions">
              <MmButton type="primary" @click="goNext">{{ redirectPath ? '返回继续支付' : '返回我的钱包' }}</MmButton>
              <MmButton @click="resetForm">再充一笔</MmButton>
            </div>
          </div>
        </template>

        <!-- 已通过 -->
        <template v-else-if="currentOrder.status === 'APPROVED'">
          <div class="result-box success">
            <div class="result-icon"></div>
            <div class="result-title">充值已到账</div>
            <div class="mm-muted">充值单 {{ currentOrder.rechargeNo }} · ¥{{ fmt(currentOrder.amount) }} 已存入喵币钱包</div>
            <div class="result-actions">
              <MmButton type="primary" @click="goNext">{{ redirectPath ? '返回继续支付' : '返回我的钱包' }}</MmButton>
            </div>
          </div>
        </template>

        <!-- 已驳回 -->
        <template v-else-if="currentOrder.status === 'REJECTED'">
          <div class="result-box rejected">
            <div class="result-icon">×</div>
            <div class="result-title">充值单已被驳回</div>
            <div class="mm-muted">充值单 {{ currentOrder.rechargeNo }} · 充值 ¥{{ fmt(currentOrder.amount) }}</div>
            <div class="reject-reason">
              <b>驳回原因：</b>{{ currentOrder.rejectReason || '管理员未填写驳回原因，请联系客服核实' }}
            </div>
            <div class="result-actions">
              <MmButton type="primary" @click="resetForm">重新充值</MmButton>
            </div>
          </div>
        </template>

        <!-- 已取消 -->
        <template v-else-if="currentOrder.status === 'CANCELLED'">
          <div class="result-box cancelled">
            <div class="result-icon">!</div>
            <div class="result-title">充值单已取消</div>
            <div class="mm-muted">充值单 {{ currentOrder.rechargeNo }} 已取消（手动取消或超过 24 小时未转账）</div>
            <div class="result-actions">
              <MmButton type="primary" @click="resetForm">重新充值</MmButton>
              <MmButton @click="router.push('/wallet')">返回我的钱包</MmButton>
            </div>
          </div>
        </template>

        <template v-else>
          <div class="result-box">
            <div class="result-icon">单</div>
            <div class="result-title">充值单状态：{{ statusMeta[currentOrder.status]?.text || currentOrder.status }}</div>
            <div class="mm-muted">充值单 {{ currentOrder.rechargeNo }} · ¥{{ fmt(currentOrder.amount) }}</div>
            <div class="result-actions">
              <MmButton @click="router.push('/wallet')">返回我的钱包</MmButton>
            </div>
          </div>
        </template>
      </div>

      <!-- 右侧：我的充值单 -->
      <div class="side-card">
        <div class="side-head">
          <h2>我的充值单</h2>
          <button type="button" class="link-btn" :disabled="myLoading" @click="loadMyOrders">刷新</button>
        </div>

        <MmSkeleton v-if="myLoading && !myOrders.length" type="list" :count="3" />
        <div v-else-if="myError" class="side-state">
          <MmError title="充值单加载失败" description="点一下重新加载" :loading="myLoading" @retry="loadMyOrders" />
        </div>
        <div v-else-if="!myOrders.length" class="side-state">
          <MmEmpty icon="document" title="还没有充值单" description="在左侧填写金额生成第一笔充值单" />
        </div>
        <div v-else class="my-list" :class="{ 'is-refreshing': myLoading }">
          <div v-for="o in myOrders" :key="o.id" class="my-row">
            <div class="my-main">
              <div class="my-no">{{ o.rechargeNo }}</div>
              <div class="my-time">{{ fmtTime(o.createdAt) }}</div>
            </div>
            <div class="my-right">
              <b class="my-amount">¥{{ fmt(o.amount) }}</b>
              <span class="st-tag" :class="`st-${o.status.toLowerCase()}`">{{ statusMeta[o.status]?.text || o.status }}</span>
              <button
                v-if="o.status === 'PENDING_TRANSFER'"
                type="button"
                class="link-btn"
                @click="resumeOrder(o)"
              >继续转账</button>
              <button
                v-if="o.status === 'PENDING_TRANSFER'"
                type="button"
                class="link-btn danger"
                :disabled="canceling"
                @click="cancelOrder(o)"
              >取消</button>
            </div>
            <div v-if="o.transferAmount != null" class="my-extra">
              实际转账：¥{{ fmt(o.transferAmount) }}<template v-if="o.transferTime"> · {{ fmtTime(o.transferTime) }}</template>
              <template v-if="o.transferRemark"> · 备注/流水号：{{ o.transferRemark }}</template>
            </div>
            <div v-if="o.status === 'APPROVED' && o.approvedAmount != null" class="my-extra">
              实际批准到账：¥{{ fmt(o.approvedAmount) }}
            </div>
            <div v-if="o.status === 'REJECTED'" class="my-reject">
              驳回原因：{{ o.rejectReason || '未填写驳回原因' }}
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 我已转账：填写实际转账金额与时间 -->
    <el-dialog
      v-model="confirmDialog"
      title="确认已转账"
      width="min(480px, 92vw)"
      :close-on-click-modal="false"
      :close-on-press-escape="!confirming"
      :show-close="!confirming"
      append-to-body
    >
      <div class="confirm-info">
        充值单 <b>{{ currentOrder?.rechargeNo }}</b>，需转账 <b class="pay-amount-inline">¥{{ fmt(currentOrder?.amount) }}</b>。
        请按实际转账情况填写，管理员会与微信/支付宝到账记录核对。
      </div>
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="实际转账金额（元）" required>
          <el-input
            v-model="transferForm.transferAmount"
            size="large"
            inputmode="decimal"
            maxlength="10"
            placeholder="请填写实际转账金额"
          >
            <template #prefix>¥</template>
          </el-input>
          <div class="form-hint">必须与收款账户实际到账金额完全一致；只认银行/支付平台到账记录，不认截图和口头说明</div>
        </el-form-item>
        <el-form-item label="实际转账时间（北京时间）" required>
          <el-date-picker
            v-model="transferForm.transferTime"
            type="datetime"
            size="large"
            style="width: 100%"
            value-format="YYYY-MM-DD HH:mm:ss"
            format="YYYY-MM-DD HH:mm:ss"
            placeholder="请选择实际转账时间"
            :clearable="false"
          />
          <div class="form-hint">请以转账凭证上的北京时间为准（UTC+8）</div>
        </el-form-item>
        <el-form-item label="转账备注 / 流水号（必填，每笔转账只能核销一次）" required>
          <el-input
            v-model="transferForm.transferRemark"
            size="large"
            maxlength="100"
            placeholder="请填写银行转账备注中的单号或流水号（建议备注充值单号）"
          />
          <div class="form-hint">同一笔转账备注/流水号不能用于两张充值单；请勿重复填写。</div>
        </el-form-item>
        <el-form-item label="付款账户 / 银行卡尾号（必填）" required>
          <el-input v-model="transferForm.transferAccount" size="large" maxlength="60" placeholder="例如：微信昵称+尾号 / 银行卡后四位" />
        </el-form-item>
        <el-form-item label="转账凭证截图（必填）" required>
          <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
            <el-upload :show-file-list="false" :http-request="uploadProof" accept="image/*" :disabled="confirming">
              <el-button size="small" :loading="proofUploading">上传转账凭证</el-button>
            </el-upload>
            <span class="form-hint" style="margin:0">请上传银行/微信/支付宝转账成功页面截图</span>
            <img v-if="/^(\/|https?:\/\/)/.test(String(transferForm.proofImageUrl || ''))" :src="resolveFileUrl(transferForm.proofImageUrl)" style="width:64px;height:64px;object-fit:cover;border-radius:8px;border:1px solid var(--mm-border)" alt="凭证预览" />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button :disabled="confirming" @click="confirmDialog = false">取消</el-button>
          <el-button type="primary" :loading="confirming" :disabled="confirming" @click="submitConfirmTransfer">
            {{ confirming ? '提交中...' : '确认提交，等待审核' }}
          </el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.recharge-page {
  padding-bottom: var(--mm-space-5);
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--mm-space-4);
}

.page-title {
  margin: 0 0 var(--mm-space-1);
}

.balance-bar {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  background: linear-gradient(120deg, var(--mm-color-primary-softer) 0%, var(--mm-bg-card) 100%);
  border: 1px solid var(--mm-primary-8);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-3) var(--mm-space-4);
  margin-bottom: var(--mm-space-4);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  flex-wrap: wrap;
}

.bal-num {
  font-size: var(--mm-font-lg);
  color: var(--mm-color-price);
}

.bal-loading {
  color: var(--mm-text-3);
}

.link-btn {
  border: none;
  background: transparent;
  color: var(--mm-color-primary);
  font-size: var(--mm-font-xs);
  cursor: pointer;
  padding: var(--mm-space-1) var(--mm-space-2);
}

.link-btn:disabled {
  color: var(--mm-text-3);
  cursor: not-allowed;
}

.recharge-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 0.85fr);
  gap: var(--mm-space-4);
  align-items: start;
}

.main-card,
.side-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-5);
}

.side-card {
  padding: var(--mm-space-4);
}

.step-title {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  font-size: var(--mm-font-md);
  font-weight: 700;
  color: var(--mm-text-1);
  margin-bottom: var(--mm-space-4);
}

.step-no {
  width: 24px;
  height: 24px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.quick-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-3);
}

.quick-chip {
  min-width: 84px;
  min-height: var(--mm-control-h-pc);
  padding: var(--mm-space-2) var(--mm-space-4);
  border-radius: var(--mm-radius-sm);
  border: 1px solid var(--mm-border-strong);
  background: var(--mm-bg-card);
  color: var(--mm-text-1);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  cursor: pointer;
}

.quick-chip:hover {
  border-color: var(--mm-color-primary);
  color: var(--mm-color-primary);
}

.quick-chip.active {
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
}

.amount-input-wrap {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-2);
}

.amount-input-wrap .yen {
  font-size: var(--mm-font-xl);
  font-weight: 700;
  color: var(--mm-color-price);
}

.amount-input-wrap :deep(.el-input__inner) {
  font-size: var(--mm-font-lg);
  font-weight: 700;
}

.amount-tip {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  margin-bottom: var(--mm-space-4);
}

.order-brief {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  background: var(--mm-bg-page);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-3) var(--mm-space-4);
  margin-bottom: var(--mm-space-4);
}

.order-no {
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  word-break: break-all;
  margin-top: var(--mm-space-1);
}

.brief-amount {
  text-align: right;
}

.pay-amount {
  display: block;
  font-size: var(--mm-font-xl);
  color: var(--mm-color-price);
}

.channel-tabs {
  display: flex;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-4);
}

.channel-tab {
  flex: 1;
  min-height: var(--mm-control-h-pc);
  border-radius: var(--mm-radius-sm);
  border: 1px solid var(--mm-border-strong);
  background: var(--mm-bg-card);
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  font-weight: 600;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--mm-space-1);
}

.channel-tab.active {
  border-color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
}

.qr-box {
  text-align: center;
  padding: var(--mm-space-4);
  border: 1px dashed var(--mm-border-strong);
  border-radius: var(--mm-radius-md);
  margin-bottom: var(--mm-space-4);
}

.qr-img {
  width: 220px;
  height: 220px;
  object-fit: contain;
  border-radius: var(--mm-radius-sm);
  background: var(--mm-bg-card);
  box-shadow: var(--mm-shadow-1);
}

.qr-tip {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  margin-top: var(--mm-space-3);
}

.pay-remark {
  margin-top: var(--mm-space-2);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  word-break: break-all;
}

.pay-remark b {
  color: var(--mm-color-price);
}

.qr-warn {
  margin-top: var(--mm-space-3);
  font-size: var(--mm-font-xs);
  color: var(--mm-color-warning);
  background: var(--mm-color-warning-soft);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-2) var(--mm-space-3);
  text-align: left;
}

.step-actions {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
}

.result-box {
  text-align: center;
  padding: var(--mm-space-5) var(--mm-space-4);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--mm-space-2);
}

.result-icon {
  font-size: 44px;
  line-height: 1;
}

.result-title {
  font-size: var(--mm-font-md);
  font-weight: 700;
  color: var(--mm-text-1);
}

.result-actions {
  display: flex;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
  justify-content: center;
  margin-top: var(--mm-space-3);
}

.side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--mm-space-3);
}

.side-head h2 {
  margin: 0;
  font-size: var(--mm-font-md);
  color: var(--mm-text-1);
}

.side-state {
  min-height: 200px;
}

.my-list {
  display: flex;
  flex-direction: column;
}

.my-list.is-refreshing {
  opacity: 0.6;
  pointer-events: none;
}

.my-row {
  display: flex;
  justify-content: space-between;
  gap: var(--mm-space-2);
  padding: var(--mm-space-3) 0;
  border-bottom: 1px solid var(--mm-border);
}

.my-row:last-child {
  border-bottom: none;
}

.my-main {
  min-width: 0;
}

.my-no {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-1);
  word-break: break-all;
}

.my-time {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  margin-top: var(--mm-space-1);
}

.my-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: var(--mm-space-1);
  flex-shrink: 0;
}

.my-amount {
  font-size: var(--mm-font-sm);
  color: var(--mm-color-price);
}

.st-tag {
  font-size: var(--mm-font-xs);
  padding: 0 var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  line-height: 1.7;
  font-weight: 600;
}

.st-pending_transfer {
  background: var(--mm-color-warning-soft);
  color: var(--mm-color-warning);
}

.st-waiting_review {
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
}

.st-approved {
  background: var(--mm-color-success-soft);
  color: var(--mm-color-success);
}

.st-rejected {
  background: var(--mm-color-error-soft);
  color: var(--mm-color-error);
}

.st-cancelled {
  background: var(--mm-bg-page);
  color: var(--mm-text-3);
}

.link-btn.danger {
  color: var(--mm-color-error);
}

.expire-tip {
  text-align: center;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  margin-top: var(--mm-space-1);
}

.reject-reason {
  width: 100%;
  text-align: left;
  font-size: var(--mm-font-sm);
  color: var(--mm-color-error);
  background: var(--mm-color-error-soft);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-2) var(--mm-space-3);
  margin-top: var(--mm-space-2);
  word-break: break-all;
}

.my-row {
  flex-wrap: wrap;
}

.my-extra {
  width: 100%;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.my-reject {
  width: 100%;
  font-size: var(--mm-font-xs);
  color: var(--mm-color-error);
  word-break: break-all;
}

.confirm-info {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  background: var(--mm-bg-page);
  border-radius: var(--mm-radius-sm);
  padding: var(--mm-space-3);
  margin-bottom: var(--mm-space-3);
  line-height: 1.7;
  word-break: break-all;
}

.pay-amount-inline {
  color: var(--mm-color-price);
}

.form-hint {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  margin-top: var(--mm-space-1);
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--mm-space-2);
}

@media (max-width: 767px) {
  .recharge-page {
    padding-bottom: calc(var(--mm-space-5) + var(--mm-tabbar-h));
  }

  .page-head > :deep(.mm-btn) {
    width: 100%;
  }

  .recharge-grid {
    grid-template-columns: 1fr;
    gap: var(--mm-space-3);
  }

  .main-card,
  .side-card {
    padding: var(--mm-space-3);
  }

  .quick-chip {
    flex: 1 1 28%;
    min-height: var(--mm-control-h);
    padding: var(--mm-space-2);
  }

  .channel-tab {
    min-height: var(--mm-control-h);
  }

  .qr-img {
    width: 200px;
    height: 200px;
  }

  .result-actions > :deep(.mm-btn) {
    width: 100%;
  }
}
</style>