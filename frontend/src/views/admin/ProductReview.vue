<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminProductApi } from '../../api'
import { resolveFileUrl } from '../../config'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const reviewActionMap = {
  SUBMIT: '提交审核',
  AUTO_APPROVE: '自动通过',
  APPROVE: '人工通过',
  REJECT: '驳回',
  ON_SALE: '上架',
  OFF_SALE: '下架',
  FREEZE: '冻结',
  UNFREEZE: '解冻'
}

const typeLabel = (v) => v === 'VIRTUAL' ? '虚拟商品' : '实体商品'
const deliveryLabel = (v) => ({ CARD_KEY: '卡密', REDEEM_CODE: '兑换码', DIGITAL_FILE: '数字文件', MEMBERSHIP: '会员权益', NONE: '无' }[v] || v || '-')

const statusMap = {
  PENDING_REVIEW: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已通过待上架', type: 'success' },
  ON_SALE: { label: '销售中', type: 'success' },
  OFF_SALE: { label: '已下架', type: 'info' },
  REJECTED: { label: '已驳回', type: 'danger' },
  FROZEN: { label: '已冻结', type: 'danger' },
  DRAFT: { label: '草稿', type: 'info' }
}

const statusOptions = computed(() => Object.entries(statusMap)
  .filter(([k]) => k !== 'PENDING_REVIEW')
  .map(([value, meta]) => ({ value, ...meta })))

const loading = ref(true)
const initialized = ref(false)
const list = ref([])
const revisionVisible = ref(false)
const revisionData = ref(null)
const revisionSpuId = ref(null)
const total = ref(0)
const query = reactive({ status: 'PENDING_REVIEW', keyword: '', page: 1, size: 10 })

const revisionRows = computed(() => {
  const data = revisionData.value || {}
  const old = data.old || {}
  const now = data.new || {}
  const oldPrice = data.oldPriceText ?? old.priceText ?? old.price ?? '-'
  const newPrice = data.newPriceText ?? now.priceText ?? now.price ?? '-'
  const priceNumbers = (v) => String(v ?? '').match(/\d+(?:\.\d+)?/g)?.map(Number) || []
  const priceChanged = JSON.stringify(priceNumbers(oldPrice)) !== JSON.stringify(priceNumbers(newPrice))
  const oldDelivery = old.virtualDeliveryType ?? old.deliveryType
  const newDelivery = now.virtualDeliveryType ?? now.deliveryType
  const same = (a, b) => String(a ?? '') === String(b ?? '')
  return [
    { field: '标题', old: old.name || '-', new: now.name || '-', changed: !same(old.name, now.name) },
    { field: '价格', old: oldPrice, new: newPrice, changed: priceChanged },
    { field: '商品类型', old: typeLabel(old.productType), new: typeLabel(now.productType), changed: !same(old.productType, now.productType) },
    { field: '交付方式', old: deliveryLabel(oldDelivery), new: deliveryLabel(newDelivery), changed: !same(oldDelivery, newDelivery) },
    { field: '描述', old: old.description || '-', new: now.description || '-', changed: !same(old.description, now.description) },
    { field: '主图', old: resolveFileUrl(old.mainImage), new: resolveFileUrl(now.mainImage), changed: !same(old.mainImage, now.mainImage) }
  ]
})
const detailVisible = ref(false)
const detail = ref(null)

function refreshBadges () {
  window.dispatchEvent(new Event('mm:admin-badges-refresh'))
}

async function load () {
  loading.value = true
  try {
    const res = await adminProductApi.list({
      status: query.status || undefined,
      keyword: query.keyword || undefined,
      page: query.page,
      size: query.size
    })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
    initialized.value = true
  }
}

async function openDetail (row) {
  detail.value = await adminProductApi.detail(row.id)
  detailVisible.value = true
}

async function approve (row) {
  await ElMessageBox.confirm(`确定通过商品「${row.name}」的审核吗？`, '审核通过', { type: 'success' })
  await adminProductApi.review(row.id, true)
  ElMessage.success('复核通过，商品已自动上架')
  await load()
  refreshBadges()
}

async function reject (row) {
  const { value } = await ElMessageBox.prompt('请填写驳回原因（必填）', `驳回「${row.name}」`, {
    inputPattern: /\S+/,
    inputErrorMessage: '驳回原因不能为空',
    type: 'warning'
  })
  await adminProductApi.review(row.id, false, value)
  ElMessage.success(`已驳回：${value}`)
  await load()
  refreshBadges()
}

async function freeze (row) {
  const { value } = await ElMessageBox.prompt('请填写冻结原因（必填）', `冻结「${row.name}」`, {
    inputPattern: /\S+/,
    inputErrorMessage: '冻结原因不能为空',
    type: 'warning'
  })
  await adminProductApi.freeze(row.id, value)
  ElMessage.success('已冻结，商品已从前台撤下')
  await load()
  refreshBadges()
}

async function unfreeze (row) {
  await ElMessageBox.confirm('解冻后严格恢复到冻结前状态：冻结前待复核的回待复核队列，冻结前在售的才恢复销售，确定吗？', '解冻', { type: 'warning' })
  await adminProductApi.unfreeze(row.id)
  ElMessage.success('已解冻')
  await load()
  refreshBadges()
}

async function openRevision (row) {
  try {
    const data = await adminProductApi.revision(row.id)
    if (!data || !data.id) return ElMessage.info('该商品当前没有待审核改版')
    revisionData.value = data
    revisionSpuId.value = row.id
    revisionVisible.value = true
  } catch (e) {
    ElMessage.info('该商品当前没有待审核改版')
  }
}

async function reviewRevision (approve) {
  let reason = ''
  if (!approve) {
    const r = await ElMessageBox.prompt('请填写驳回原因', '驳回改版', { inputValidator: (v) => !!v })
    reason = r.value
  }
  await adminProductApi.reviewRevision(revisionSpuId.value, { approve, reason })
  ElMessage.success(approve ? '新版已通过并切换，旧版停止展示' : '改版已驳回，旧版继续销售')
  revisionVisible.value = false
  revisionData.value = null
  await load()
  refreshBadges()
}

onMounted(load)
</script>

<template>
  <div class="mm-card" v-loading="loading">
    <div class="head">
      <div>
        <h2 class="mm-title">商品审核与管控</h2>
        <div class="mm-muted">老商家低风险实体商品自动通过；新商家、虚拟商品和高风险商品人工审核；待复核与在售商品均可冻结，解冻严格回原状态</div>
      </div>
    </div>

    <div class="filters">
      <el-select v-model="query.status" placeholder="待处理队列" clearable style="width: 220px" @change="() => { query.page = 1; load() }">
        <el-option label="待处理（新品+改版）" value="PENDING_REVIEW" />
        <el-option label="仅改版待审" value="REVISION_PENDING" />
        <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <el-input
        v-model="query.keyword"
        placeholder="搜索商品名称"
        clearable
        style="width: 220px"
        @keyup.enter="() => { query.page = 1; load() }"
      />
      <el-button type="primary" @click="() => { query.page = 1; load() }">搜索</el-button>
    </div>

    <MmSkeleton v-if="!initialized" type="list" :count="6" />
    <template v-else>
    <el-table :data="list" size="small">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column label="商品" min-width="220">
        <template #default="{ row }">
          <div class="name">
            {{ row.name }}
            <el-tag v-if="row.pendingRevision" size="small" type="warning" effect="plain">改版待审</el-tag>
          </div>
          <div class="mm-muted">
            店铺：{{ row.shopName || row.shopId }} · {{ row.productType === 'VIRTUAL' ? `虚拟/${row.virtualDeliveryType}` : '实体' }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="SKU / 价格" min-width="180">
        <template #default="{ row }">
          <div v-for="s in row.skus" :key="s.id" class="sku-line">{{ s.skuCode }} ￥{{ s.price }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <el-tag :type="statusMap[row.status]?.type" size="small">{{ statusMap[row.status]?.label || row.status }}</el-tag>
          <div v-if="row.rejectReason" class="reason">{{ row.rejectReason }}</div>
        </template>
      </el-table-column>
      <el-table-column label="审核方式" width="105">
        <template #default="{ row }">
          <el-tag v-if="row.autoApproved" type="success" effect="plain" size="small">自动通过</el-tag>
          <span v-else-if="row.status === 'PENDING_REVIEW'" class="mm-muted">待人工</span>
          <span v-else class="mm-muted">人工/历史</span>
        </template>
      </el-table-column>
      <el-table-column prop="updatedAt" label="更新时间" width="170" />
      <el-table-column label="操作" width="300">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.pendingRevision" link type="warning" @click="openRevision(row)">改版审核</el-button>
          <template v-if="row.status === 'PENDING_REVIEW'">
            <el-button link type="success" @click="approve(row)">通过</el-button>
            <el-button link type="danger" @click="reject(row)">驳回</el-button>
          </template>
          <el-button
            v-if="['ON_SALE', 'OFF_SALE', 'APPROVED', 'REJECTED', 'PENDING_REVIEW'].includes(row.status)"
            link type="danger"
            @click="freeze(row)"
          >冻结</el-button>
          <el-button v-if="row.status === 'FROZEN'" link type="warning" @click="unfreeze(row)">解冻</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        v-model:current-page="query.page"
        :page-size="query.size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>

    </template>
    <el-drawer v-model="detailVisible" title="商品详情" size="600px">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="商品名称" :span="2">{{ detail.spu.name }}</el-descriptions-item>
          <el-descriptions-item label="ID">{{ detail.spu.id }}</el-descriptions-item>
          <el-descriptions-item label="店铺">{{ detail.spu.shopName || detail.spu.shopId }}</el-descriptions-item>
          <el-descriptions-item label="分类">{{ detail.spu.categoryName || detail.spu.categoryId }}</el-descriptions-item>
          <el-descriptions-item label="品牌">{{ detail.spu.brandName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="类型">
            {{ detail.spu.productType === 'VIRTUAL' ? `虚拟 / ${detail.spu.virtualDeliveryType}` : '实体' }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusMap[detail.spu.status]?.label || detail.spu.status }}</el-descriptions-item>
          <el-descriptions-item label="运费模板">{{ detail.spu.freightTemplateId || '-' }}</el-descriptions-item>
          <el-descriptions-item label="重量(克)">{{ detail.spu.weightGrams }}</el-descriptions-item>
          <el-descriptions-item label="主图" :span="2">{{ detail.spu.mainImage || '-' }}</el-descriptions-item>
          <el-descriptions-item label="描述" :span="2">{{ detail.spu.description || '-' }}</el-descriptions-item>
        </el-descriptions>

        <el-alert
          v-if="detail.autoReviewed"
          :title="detail.autoReviewReason || '系统自动审核通过'"
          type="success"
          :closable="false"
          show-icon
          style="margin-bottom: 12px"
        />

        <h4 class="sub">SKU 与库存</h4>
        <el-table :data="detail.skus" size="small">
          <el-table-column prop="skuCode" label="编码" width="110" />
          <el-table-column label="规格" min-width="120">
            <template #default="{ row }">{{ JSON.stringify(row.spec) }}</template>
          </el-table-column>
          <el-table-column prop="price" label="售价" width="80" />
          <el-table-column prop="available" label="可售" width="65" />
          <el-table-column prop="reserved" label="预占" width="65" />
          <el-table-column prop="sold" label="已售" width="65" />
          <el-table-column prop="status" label="状态" width="80" />
        </el-table>

        <h4 class="sub">状态/审核记录</h4>
        <el-timeline>
          <el-timeline-item v-for="r in detail.reviews" :key="r.id" :timestamp="r.createdAt" placement="top">
            {{ reviewActionMap[r.action] || r.action }} · {{ r.operatorName || '系统' }}
            <span v-if="r.reason">：{{ r.reason }}</span>
          </el-timeline-item>
        </el-timeline>
      </template>
    </el-drawer>
  </div>
    <el-dialog v-model="revisionVisible" title="商品改版审核（旧版仍在销售）" width="620px" append-to-body>
      <template v-if="revisionData">
        <el-alert
          v-if="revisionData"
          type="info"
          :closable="false"
          show-icon
          title="旧版在新版审核通过前继续销售；通过后按下方新版完整生效"
          style="margin-bottom: 12px"
        />
        <el-table :data="revisionRows" border size="small" class="revision-diff">
          <el-table-column prop="field" label="字段" width="100" />
          <el-table-column label="旧版（当前生效）" min-width="220">
            <template #default="{ row }">
              <div :class="{ 'diff-old': row.changed }">
                <el-image v-if="row.field === '主图'" :src="row.old" fit="cover" style="width: 72px; height: 72px" />
                <span v-else>{{ row.old }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="新版（待审核）" min-width="220">
            <template #default="{ row }">
              <div :class="{ 'diff-new': row.changed }">
                <el-image v-if="row.field === '主图'" :src="row.new" fit="cover" style="width: 72px; height: 72px" />
                <span v-else>{{ row.new }}</span>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <el-descriptions v-if="!revisionData" :column="1" border size="small">
          <el-descriptions-item label="商品名称">{{ detail.name || '-' }}</el-descriptions-item>
          <el-descriptions-item label="商家">{{ detail.shopName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="分类">{{ detail.categoryName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="价格">{{ detail.priceText || '-' }}</el-descriptions-item>
          <el-descriptions-item label="提交时间">{{ detail.createdAt || '-' }}</el-descriptions-item>
        </el-descriptions>
      </template>
      <template #footer>
        <el-button @click="revisionVisible = false">关闭</el-button>
        <el-button type="danger" @click="reviewRevision(false)">驳回改版</el-button>
        <el-button type="success" @click="reviewRevision(true)">通过并切换</el-button>
      </template>
    </el-dialog>
</template>

<style scoped>
.head {
  margin-bottom: 14px;
}

.filters {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.name {
  font-weight: 600;
}

.sku-line {
  font-size: 12px;
  line-height: 20px;
}

.reason {
  font-size: 12px;
  color: var(--mm-color-error);
  margin-top: 4px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.sub {
  margin: 18px 0 8px;
  font-size: 14px;
}
</style>
<style scoped>
.revision-diff .diff-old {
  color: #c45656;
  background: #fef0f0;
  padding: 2px 6px;
  border-radius: 4px;
}
.revision-diff .diff-new {
  color: #2f8f4e;
  background: #f0f9eb;
  padding: 2px 6px;
  border-radius: 4px;
  font-weight: 600;
}
</style>