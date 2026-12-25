<script setup>
import { onMounted, reactive, ref } from 'vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminApi, adminOperationApi, riskApi, appealApi } from '../../api'
import { resolveFileUrl } from '../../config'

const loading = ref(true)
const list = ref([])
const total = ref(0)
const openCount = ref(0)
const query = reactive({ status: '', keyword: '', page: 1, size: 10 })
const governanceVisible = ref(false)
const governanceLoading = ref(false)
const governance = ref({})
const appeals = ref([])
const appealRemark = ref('')

const createVisible = ref(false)
const creating = ref(false)
const merchants = ref([])
const createForm = reactive({ merchantId: null, shopName: '', logoUrl: '' })
const createLogoUploading = ref(false)
async function openCreateShop () {
  createForm.merchantId = null
  createForm.shopName = ''
  createForm.logoUrl = ''
  createVisible.value = true
  try {
    const data = await adminApi.merchantApplications({ status: 'APPROVED', page: 1, size: 100 })
    merchants.value = data.list || []
  } catch (e) { merchants.value = [] }
}
async function submitCreateShop () {
  if (creating.value) return
  if (!createForm.merchantId) { ElMessage.warning('请选择已通过入驻审核的商家'); return }
  if (createForm.shopName.trim().length < 2) { ElMessage.warning('请填写店铺名称（至少 2 个字）'); return }
  creating.value = true
  try {
    await adminApi.createShop({ merchantId: createForm.merchantId, shopName: createForm.shopName.trim(), logoUrl: createForm.logoUrl || undefined })
    ElMessage.success('店铺已代建，审核通过后即可开业')
    createVisible.value = false
    await load()
  } catch (e) { ElMessage.error(e?.message || '代建失败') } finally { creating.value = false }
}
const statusMap = {
  PENDING: { label: '待审核', type: 'warning' },
  OPEN: { label: '营业中', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
  SUSPENDED: { label: '已暂停', type: 'danger' },
  CLOSED: { label: '已关闭', type: 'info' }
}

async function load () {
  loading.value = true
  try {
    const [data, stats] = await Promise.all([
      adminApi.shops({ ...query }),
      adminOperationApi.stats().catch(() => null)
    ])
    list.value = data.list
    total.value = data.total
    if (stats && stats.shopCount != null) openCount.value = stats.shopCount
  } finally {
    loading.value = false
  }
}

function search () {
  query.page = 1
  load()
}

async function approve (row) {
  await ElMessageBox.confirm(`确定通过店铺「${row.shopName}」的开店审核吗？`, '审核确认', { type: 'warning' })
  await adminApi.approveShop(row.id)
  ElMessage.success('店铺已通过审核并开业')
  await load()
}

async function reject (row) {
  const { value } = await ElMessageBox.prompt('请输入驳回原因', '驳回开店申请', {
    inputValidator: (v) => (!!v && v.trim().length > 0 ? true : '驳回原因不能为空')
  })
  await adminApi.rejectShop(row.id, value)
  ElMessage.success('已驳回')
  await load()
}

async function changeStatus (row, status, label) {
  const reason = status === 'OPEN' ? '' : await ElMessageBox.prompt(`确定将店铺「${row.shopName}」设为${label}吗？请填写原因：`, '状态变更', {
    inputValidator: (v) => (!!v && v.trim().length > 0 ? true : '请填写原因')
  }).then((r) => r.value)
  await adminApi.updateShopStatus(row.id, status, reason)
  ElMessage.success('店铺状态已更新')
  await load()
}

async function openGovernance (row) {
  governanceVisible.value = true
  governanceLoading.value = true
  governance.value = {}
  appeals.value = []
  try {
    const [detail, list] = await Promise.all([
      riskApi.shopGovernance(row.id),
      appealApi.list(row.id).catch(() => [])
    ])
    governance.value = detail || {}
    appeals.value = list || []
  } finally {
    governanceLoading.value = false
  }
}

async function clearListingLimit () {
  const { value } = await ElMessageBox.prompt('请填写解除上架限制的原因（会通知商家）', '解除上架限制', {
    inputValidator: (v) => (!!v && v.trim().length >= 2 ? true : '请至少填写 2 个字')
  })
  await riskApi.clearListingLimit(governance.value.id, { remark: value.trim() })
  ElMessage.success('已解除上架限制')
  governance.value = await riskApi.shopGovernance(governance.value.id)
  await load()
}

async function handleAppeal (appeal, approve) {
  try {
    const { value } = await ElMessageBox.prompt(approve ? '通过原因' : '驳回原因', '处理申诉', { inputValidator: (v) => !!v })
    await riskApi.resolveAppeal(appeal.id, { approve, remark: value })
    ElMessage.success('申诉已处理')
    appeals.value = await appealApi.list(governance.value.id)
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.message || '处理失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="mm-card">
    <h2 class="mm-title">店铺管理</h2>
    <div class="mm-muted" style="margin:-4px 0 12px">营业中店铺 {{ openCount }} 家（与总览、运营、前台「品质好店」同一口径：营业中且有在售商品）；本页列表为全部店铺 {{ total }} 家（含待审、暂停、关闭）。</div>
    <div class="mm-toolbar">
      <el-input v-model="query.keyword" placeholder="店铺名称" clearable style="width: 200px" @keyup.enter="search" />
      <el-select v-model="query.status" placeholder="店铺状态" clearable style="width: 140px" @change="search">
        <el-option v-for="(v, k) in statusMap" :key="k" :label="v.label" :value="k" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button type="success" @click="openCreateShop">管理员代建/绑定店铺</el-button>
    </div>

    <MmSkeleton v-if="loading" type="list" :count="5" />
    <el-table v-else :data="list" empty-text="暂无数据">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="shopName" label="店铺名称" min-width="150" />
      <el-table-column prop="merchantName" label="商家主体" min-width="140" />
      <el-table-column label="类型" width="100">
        <template #default="{ row }">
          <el-tag :type="row.shopType === 'SELF' ? 'danger' : 'info'">{{ row.shopType === 'SELF' ? '平台自营' : '第三方' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusMap[row.status]?.type">{{ statusMap[row.status]?.label || row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="rejectReason" label="驳回/处理原因" min-width="140" />
      <el-table-column prop="createdAt" label="创建时间" width="170" />
      <el-table-column label="操作" width="270">
        <template #default="{ row }">
          <el-button link @click="openGovernance(row)">监管详情</el-button>
          <template v-if="row.status === 'PENDING'">
            <el-button link type="primary" @click="approve(row)">通过</el-button>
            <el-button link type="danger" @click="reject(row)">驳回</el-button>
          </template>
          <template v-else-if="row.shopType !== 'SELF'">
            <el-button v-if="row.status === 'OPEN'" link type="warning" @click="changeStatus(row, 'SUSPENDED', '暂停')">暂停</el-button>
            <el-button v-if="row.status === 'OPEN'" link type="danger" @click="changeStatus(row, 'CLOSED', '关闭')">关闭</el-button>
            <el-button v-if="row.status !== 'OPEN'" link type="success" @click="changeStatus(row, 'OPEN', '恢复营业')">恢复营业</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>

    <div class="mm-pagination">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>
    <el-dialog v-model="createVisible" title="管理员代建 / 绑定店铺" width="520px">
      <el-alert type="info" :closable="false" show-icon title="选择已通过商家入驻审核的商家，为其绑定并创建店铺；创建后进入待审核，管理员可直接通过。" style="margin-bottom:12px" />
      <el-form label-width="96px">
        <el-form-item label="商家" required>
          <el-select v-model="createForm.merchantId" filterable placeholder="选择已通过入驻的商家" style="width:100%">
            <el-option v-for="m in merchants" :key="m.userId" :label="`${m.merchantName}（${m.contactName || m.username || ''}）`" :value="m.userId" />
          </el-select>
        </el-form-item>
        <el-form-item label="店铺名称" required>
          <el-input v-model="createForm.shopName" maxlength="100" placeholder="全平台唯一店名" />
        </el-form-item>
        <el-form-item label="店铺 Logo">
          <div style="display:flex;align-items:center;gap:10px">
            <el-upload :show-file-list="false" accept="image/*" :http-request="async (o) => { const { uploadImageFile } = await import('../../utils/upload'); try { createForm.logoUrl = await uploadImageFile(o.file); ElMessage.success('Logo 上传成功'); o.onSuccess?.() } catch (e) { ElMessage.error(e?.message || '上传失败'); o.onError?.(e) } }">
              <el-button size="small" :loading="createLogoUploading">上传 Logo</el-button>
            </el-upload>
            <img v-if="createForm.logoUrl" :src="resolveFileUrl(createForm.logoUrl)" style="width:44px;height:44px;object-fit:cover;border-radius:8px" alt="Logo" />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreateShop">确认代建</el-button>
      </template>
    </el-dialog>
  </div>
    <el-drawer v-model="governanceVisible" title="店铺监管详情" size="720px">
      <div v-loading="governanceLoading">
        <template v-if="governance.id">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="店铺">{{ governance.shopName }}（#{{ governance.id }}）</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusMap[governance.status]?.label || governance.status }}</el-descriptions-item>
            <el-descriptions-item label="商家主体">{{ governance.merchantName }}</el-descriptions-item>
            <el-descriptions-item label="联系人">{{ governance.contactName }} {{ governance.contactPhone }}</el-descriptions-item>
            <el-descriptions-item label="证件号">{{ governance.licenseNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="观察期">
              {{ governance.autoReviewEnabled ? '已转全自动' : '观察期中' }} · 违规 {{ governance.violationCount || 0 }} 次
            </el-descriptions-item>
            <el-descriptions-item label="上架限制">
              <span>{{ governance.listingLimit || '无' }}</span>
              <el-button v-if="governance.listingLimit" link type="primary" style="margin-left:8px" @click="clearListingLimit">解除限制</el-button>
            </el-descriptions-item>
            <el-descriptions-item label="资质到期">{{ governance.qualificationExpireAt || '未设置' }}</el-descriptions-item>
          </el-descriptions>
          <div v-if="governance.licenseImage" class="license-box">
            <span class="mm-muted">资质照片</span>
            <el-image :src="resolveFileUrl(governance.licenseImage)" :preview-src-list="[resolveFileUrl(governance.licenseImage)]" fit="cover" style="width:120px;height:90px;border-radius:6px" />
          </div>
          <div class="gov-stats">
            <div class="gov-stat"><span>商品</span><b>{{ governance.productStats?.total || 0 }}</b><small>在售 {{ governance.productStats?.onSale || 0 }} · 冻结 {{ governance.productStats?.frozen || 0 }}</small></div>
            <div class="gov-stat"><span>订单</span><b>{{ governance.orderStats?.total || 0 }}</b><small>GMV ¥{{ Number(governance.orderStats?.gmv || 0).toFixed(2) }}</small></div>
            <div class="gov-stat"><span>售后</span><b>{{ governance.aftersaleStats?.total || 0 }}</b><small>待处理 {{ governance.aftersaleStats?.pending || 0 }}</small></div>
          </div>
          <el-tabs>
            <el-tab-pane label="违规记录">
              <el-table :data="governance.violations || []" size="small" empty-text="暂无违规">
                <el-table-column prop="type" label="类型" width="120" />
                <el-table-column prop="reason" label="说明" min-width="300" show-overflow-tooltip />
                <el-table-column prop="createdAt" label="时间" width="170" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="风险异常">
              <el-table :data="governance.exceptions || []" size="small" empty-text="暂无异常">
                <el-table-column prop="type" label="类型" width="110" />
                <el-table-column prop="title" label="异常" min-width="240" />
                <el-table-column prop="status" label="状态" width="90" />
                <el-table-column prop="createdAt" label="时间" width="170" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="近期商品">
              <el-table :data="governance.recentProducts || []" size="small">
                <el-table-column prop="name" label="商品" min-width="200" />
                <el-table-column prop="status" label="状态" width="120" />
                <el-table-column prop="salesCount" label="销量" width="80" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="申诉">
              <el-table :data="appeals" size="small" empty-text="暂无申诉">
                <el-table-column prop="reason" label="理由" min-width="240" show-overflow-tooltip />
                <el-table-column prop="status" label="状态" width="100" />
                <el-table-column label="操作" width="170">
                  <template #default="{ row }">
                    <template v-if="row.status === 'PENDING'">
                      <el-button link type="success" @click="handleAppeal(row, true)">通过</el-button>
                      <el-button link type="danger" @click="handleAppeal(row, false)">驳回</el-button>
                    </template>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
          </el-tabs>
        </template>
      </div>
    </el-drawer>
</template>