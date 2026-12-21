<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  catalogApi,
  sellerProductApi,
  freightApi,
  inventoryApi,
  cardApi
} from '../../api'

const props = defineProps({ id: { type: String, required: true } })
const shopId = computed(() => Number(props.id))
const router = useRouter()

const statusMap = {
  DRAFT: { label: '草稿', type: 'info' },
  PENDING_REVIEW: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已通过待上架', type: 'success' },
  ON_SALE: { label: '销售中', type: 'success' },
  OFF_SALE: { label: '已下架', type: 'info' },
  REJECTED: { label: '已驳回', type: 'danger' },
  FROZEN: { label: '已冻结', type: 'danger' }
}

const loading = ref(false)
const list = ref([])
const total = ref(0)
const query = reactive({ status: '', keyword: '', page: 1, size: 10 })
const categories = ref([])
const brands = ref([])
const freightTemplates = ref([])

const flatCategories = computed(() => {
  const out = []
  const walk = (nodes, depth) => {
    for (const n of nodes || []) {
      out.push({ id: n.id, label: `${'　'.repeat(depth)}${n.name}`, disabled: n.status !== 'ACTIVE' })
      walk(n.children, depth + 1)
    }
  }
  walk(categories.value, 0)
  return out
})

async function load () {
  loading.value = true
  try {
    const res = await sellerProductApi.list(shopId.value, { ...query, status: query.status || undefined })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function loadMeta () {
  categories.value = await catalogApi.publicCategories()
  brands.value = await catalogApi.publicBrands()
  freightTemplates.value = await freightApi.list(shopId.value).catch(() => [])
}

// ------------------------------------------------------------------
// 商品编辑
// ------------------------------------------------------------------
const editorVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)
const form = reactive({
  categoryId: null,
  brandId: null,
  name: '',
  subtitle: '',
  mainImage: '',
  description: '',
  productType: 'PHYSICAL',
  freightTemplateId: null,
  weightGrams: 0,
  shipAddress: '',
  virtualDeliveryType: 'CARD_KEY',
  autoDelivery: true,
  virtualFileUrl: '',
  specDefs: [],
  skus: []
})

function newSku () {
  return { id: null, skuCode: '', spec: {}, _specText: '', price: 0, originalPrice: null, imageUrl: '', initialStock: 0 }
}

function specToText (spec) {
  return Object.entries(spec || {}).map(([k, v]) => `${k}=${v}`).join(',')
}

function textToSpec (text) {
  const map = {}
  for (const part of (text || '').split(/[,，]/)) {
    const i = part.indexOf('=')
    if (i > 0) map[part.slice(0, i).trim()] = part.slice(i + 1).trim()
  }
  return map
}

function openCreate () {
  editingId.value = null
  Object.assign(form, {
    categoryId: null,
    brandId: null,
    name: '',
    subtitle: '',
    mainImage: '',
    description: '',
    productType: 'PHYSICAL',
    freightTemplateId: freightTemplates.value.find((t) => t.status === 'ACTIVE')?.id || null,
    weightGrams: 500,
    shipAddress: '',
    virtualDeliveryType: 'CARD_KEY',
    autoDelivery: true,
    virtualFileUrl: '',
    specDefs: [],
    skus: [{ ...newSku(), skuCode: 'DEFAULT', price: 9.9, initialStock: 10 }]
  })
  editorVisible.value = true
}

async function openEdit (row) {
  const detail = await sellerProductApi.detail(shopId.value, row.id)
  const spu = detail.spu
  editingId.value = row.id
  Object.assign(form, {
    categoryId: spu.categoryId,
    brandId: spu.brandId,
    name: spu.name,
    subtitle: spu.subtitle || '',
    mainImage: spu.mainImage || '',
    description: spu.description || '',
    productType: spu.productType,
    freightTemplateId: spu.freightTemplateId,
    weightGrams: spu.weightGrams || 0,
    shipAddress: spu.shipAddress || '',
    virtualDeliveryType: spu.virtualDeliveryType && spu.virtualDeliveryType !== 'NONE' ? spu.virtualDeliveryType : 'CARD_KEY',
    autoDelivery: !!spu.autoDelivery,
    virtualFileUrl: spu.virtualFileUrl || '',
    specDefs: JSON.parse(spu.specDefs || '[]').map((d) => ({ name: d.name, _values: (d.values || []).join(',') })),
    skus: detail.skus.map((s) => {
      const spec = s.spec || {}
      return {
        id: s.id,
        skuCode: s.skuCode,
        spec,
        _specText: specToText(spec),
        price: Number(s.price),
        originalPrice: s.originalPrice == null ? null : Number(s.originalPrice),
        imageUrl: s.imageUrl || '',
        initialStock: 0,
        _status: s.status,
        _available: s.available
      }
    })
  })
  editorVisible.value = true
}

function addSpecDef () {
  form.specDefs.push({ name: '', _values: '' })
}

function addSkuRow () {
  form.skus.push(newSku())
}

function generateSkus () {
  const defs = form.specDefs
    .map((d) => ({
      name: (d.name || '').trim(),
      values: (d._values || '').split(/[,，]/).map((v) => v.trim()).filter(Boolean)
    }))
    .filter((d) => d.name && d.values.length)
  if (!defs.length) {
    ElMessage.warning('请先填写规格名与规格值（逗号分隔）')
    return
  }
  let combos = [{}]
  for (const def of defs) {
    const next = []
    for (const c of combos) {
      for (const v of def.values) next.push({ ...c, [def.name]: v })
    }
    combos = next
  }
  if (combos.length > 200) {
    ElMessage.warning('规格组合超过 200 个，请精简')
    return
  }
  const existingCodes = new Set(form.skus.map((s) => s.skuCode))
  form.skus = combos.map((spec, i) => {
    const text = specToText(spec)
    const code = `SKU-${String(i + 1).padStart(2, '0')}`
    return {
      ...newSku(),
      skuCode: existingCodes.has(code) ? `${code}-${Date.now() % 1000}` : code,
      spec,
      _specText: text,
      price: 9.9,
      initialStock: 0
    }
  })
}

function skuPayload (s) {
  return {
    id: s.id || undefined,
    skuCode: s.skuCode.trim(),
    spec: s._specText ? textToSpec(s._specText) : (s.spec || {}),
    price: s.price,
    originalPrice: s.originalPrice,
    imageUrl: s.imageUrl,
    initialStock: s.id ? undefined : (s.initialStock || 0)
  }
}

async function saveProduct () {
  if (!form.categoryId) return ElMessage.warning('请选择分类')
  if (!form.name.trim()) return ElMessage.warning('请填写商品名称')
  if (!form.skus.length) return ElMessage.warning('至少一个 SKU')
  if (form.productType === 'PHYSICAL' && !form.freightTemplateId) {
    return ElMessage.warning('实体商品必须选择运费模板（可先到「运费模板」页面创建）')
  }
  const payload = {
    categoryId: form.categoryId,
    brandId: form.brandId || null,
    name: form.name.trim(),
    subtitle: form.subtitle,
    mainImage: form.mainImage,
    images: [],
    description: form.description,
    productType: form.productType,
    specDefs: form.specDefs
      .map((d) => ({
        name: (d.name || '').trim(),
        values: (d._values || '').split(/[,，]/).map((v) => v.trim()).filter(Boolean)
      }))
      .filter((d) => d.name),
    virtualDeliveryType: form.productType === 'VIRTUAL' ? form.virtualDeliveryType : 'NONE',
    autoDelivery: form.autoDelivery,
    virtualFileUrl: form.virtualFileUrl,
    freightTemplateId: form.productType === 'PHYSICAL' ? form.freightTemplateId : null,
    weightGrams: form.weightGrams || 0,
    shipAddress: form.shipAddress,
    skus: form.skus.map(skuPayload)
  }
  saving.value = true
  try {
    if (editingId.value) {
      await sellerProductApi.update(shopId.value, editingId.value, payload)
      ElMessage.success('商品已保存')
    } else {
      await sellerProductApi.create(shopId.value, payload)
      ElMessage.success('商品已创建（草稿）')
    }
    editorVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// ------------------------------------------------------------------
// 状态流转
// ------------------------------------------------------------------
async function doSubmit (row) {
  await sellerProductApi.submit(shopId.value, row.id)
  ElMessage.success('已提交')
  await load()
}

async function doPublish (row) {
  await sellerProductApi.publish(shopId.value, row.id)
  ElMessage.success('已上架')
  await load()
}

async function doOffSale (row) {
  await ElMessageBox.confirm(`确定下架「${row.name}」吗？`, '提示', { type: 'warning' })
  await sellerProductApi.offSale(shopId.value, row.id)
  ElMessage.success('已下架')
  await load()
}

// ------------------------------------------------------------------
// 库存
// ------------------------------------------------------------------
const stockVisible = ref(false)
const stockProduct = ref(null)
const stockSkus = ref([])
const adjustForm = reactive({ skuId: null, skuCode: '', changeType: 'INBOUND', quantity: 1, remark: '' })
const flowsVisible = ref(false)
const flows = ref([])
const flowsSku = ref(null)

async function openStock (row) {
  const detail = await sellerProductApi.detail(shopId.value, row.id)
  stockProduct.value = detail.spu
  stockSkus.value = detail.skus
  adjustForm.skuId = null
  adjustForm.skuCode = ''
  stockVisible.value = true
}

function pickAdjustSku (sku) {
  adjustForm.skuId = sku.id
  adjustForm.skuCode = sku.skuCode
  adjustForm.changeType = 'INBOUND'
  adjustForm.quantity = 1
  adjustForm.remark = ''
}

async function submitAdjust () {
  if (!adjustForm.skuId) return ElMessage.warning('请选择 SKU')
  const qty = adjustForm.changeType === 'ADJUST'
    ? Number(adjustForm.quantity)
    : Math.abs(Number(adjustForm.quantity))
  if (!qty) return ElMessage.warning('数量不能为 0')
  await inventoryApi.adjust(shopId.value, adjustForm.skuId, {
    changeType: adjustForm.changeType,
    quantity: qty,
    remark: adjustForm.remark
  })
  ElMessage.success('库存已调整')
  await openStock({ id: stockProduct.value.id })
}

async function openFlows (sku) {
  flowsSku.value = sku
  flows.value = await inventoryApi.flows(shopId.value, sku.id, { page: 1, size: 50 })
  flowsVisible.value = true
}

// ------------------------------------------------------------------
// 卡密
// ------------------------------------------------------------------
const cardVisible = ref(false)
const cardProduct = ref(null)
const cardSkus = ref([])
const cardSkuId = ref(null)
const cardList = ref([])
const cardStats = ref({})
const cardInput = ref('')
const cardImporting = ref(false)
const cardStatus = ref('')

function isCardProduct (row) {
  return row.productType === 'VIRTUAL' && row.virtualDeliveryType === 'CARD_KEY'
}

async function openCards (row) {
  const detail = await sellerProductApi.detail(shopId.value, row.id)
  cardProduct.value = detail.spu
  cardSkus.value = detail.skus
  cardSkuId.value = detail.skus[0]?.id || null
  cardInput.value = ''
  cardStatus.value = ''
  cardVisible.value = true
  await loadCards()
}

async function loadCards () {
  if (!cardSkuId.value) return
  const res = await cardApi.list(shopId.value, cardProduct.value.id, cardSkuId.value, {
    status: cardStatus.value || undefined,
    page: 1,
    size: 100
  })
  cardList.value = res.list
  cardStats.value = res.stats
}

async function importCards () {
  const lines = cardInput.value.split(/\r?\n/).map((s) => s.trim()).filter(Boolean)
  if (!lines.length) return ElMessage.warning('请输入卡密，每行一条')
  cardImporting.value = true
  try {
    const res = await cardApi.importCards(shopId.value, cardProduct.value.id, cardSkuId.value, cardInput.value)
    ElMessage.success(`导入 ${res.imported} 条，重复跳过 ${res.duplicated} 条`)
    cardInput.value = ''
    await loadCards()
  } finally {
    cardImporting.value = false
  }
}

async function voidCard (card) {
  await ElMessageBox.confirm('确定作废这张卡密吗？', '提示', { type: 'warning' })
  await cardApi.voidCard(shopId.value, cardProduct.value.id, cardSkuId.value, card.id)
  ElMessage.success('已作废')
  await loadCards()
}

onMounted(async () => {
  await loadMeta()
  await load()
})
</script>

<template>
  <div>
    <div class="mm-card">
      <div class="head">
        <div>
          <h2 class="mm-title">商品管理</h2>
          <div class="mm-muted">支持实体/虚拟商品、多 SKU、审核流转、库存与卡密</div>
        </div>
        <div class="head-actions">
          <el-button @click="router.push(`/merchant/shops/${shopId}`)">返回店铺</el-button>
          <el-button @click="router.push(`/merchant/shops/${shopId}/freight`)">运费模板</el-button>
          <el-button type="primary" @click="openCreate">新建商品</el-button>
        </div>
      </div>

      <div class="filters">
        <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 160px" @change="() => { query.page = 1; load() }">
          <el-option v-for="(v, k) in statusMap" :key="k" :label="v.label" :value="k" />
        </el-select>
        <el-input
          v-model="query.keyword"
          placeholder="搜索商品名称"
          clearable
          style="width: 220px"
          @keyup.enter="() => { query.page = 1; load() }"
        />
        <el-button @click="() => { query.page = 1; load() }">搜索</el-button>
      </div>

      <el-table v-loading="loading" :data="list" size="small">
        <el-table-column label="商品" min-width="220">
          <template #default="{ row }">
            <div class="name">{{ row.name }}</div>
            <div class="mm-muted">
              {{ row.productType === 'VIRTUAL' ? `虚拟 · ${row.virtualDeliveryType}` : '实体商品' }} · 分类 {{ row.categoryName || row.categoryId }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="SKU/价格" min-width="160">
          <template #default="{ row }">
            <div v-for="s in row.skus" :key="s.id" class="sku-line">
              {{ s.skuCode }}：￥{{ s.price }}
              <el-tag v-if="s.status === 'DISABLED'" size="small" type="info">停用</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="statusMap[row.status]?.type" size="small">{{ statusMap[row.status]?.label || row.status }}</el-tag>
            <div v-if="row.status === 'REJECTED' && row.rejectReason" class="reject-reason">{{ row.rejectReason }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="300">
          <template #default="{ row }">
            <el-button
              v-if="['DRAFT', 'REJECTED', 'APPROVED', 'OFF_SALE', 'ON_SALE'].includes(row.status)"
              link type="primary"
              @click="openEdit(row)"
            >编辑</el-button>
            <el-button
              v-if="['DRAFT', 'REJECTED'].includes(row.status) || (row.status === 'OFF_SALE' && !row.approved)"
              link type="primary"
              @click="doSubmit(row)"
            >提交审核</el-button>
            <el-button v-if="row.approved && ['APPROVED', 'OFF_SALE'].includes(row.status)" link type="success" @click="doPublish(row)">上架</el-button>
            <el-button v-if="row.status === 'ON_SALE'" link type="warning" @click="doOffSale(row)">下架</el-button>
            <el-button link @click="openStock(row)">库存</el-button>
            <el-button v-if="isCardProduct(row)" link @click="openCards(row)">卡密</el-button>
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
    </div>

    <!-- 商品编辑 -->
    <el-dialog v-model="editorVisible" :title="editingId ? '编辑商品' : '新建商品'" width="900px" top="4vh">
      <el-form label-width="100px">
        <el-form-item label="商品名称">
          <el-input v-model="form.name" maxlength="150" />
        </el-form-item>
        <el-form-item label="副标题">
          <el-input v-model="form.subtitle" maxlength="255" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="分类">
              <el-select v-model="form.categoryId" placeholder="选择分类" style="width: 100%">
                <el-option v-for="c in flatCategories" :key="c.id" :label="c.label" :value="c.id" :disabled="c.disabled" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="品牌">
              <el-select v-model="form.brandId" placeholder="可不选" clearable style="width: 100%">
                <el-option v-for="b in brands" :key="b.id" :label="b.name" :value="b.id" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="主图地址">
          <el-input v-model="form.mainImage" placeholder="图片 URL（可选）" />
        </el-form-item>
        <el-form-item label="商品类型">
          <el-radio-group v-model="form.productType">
            <el-radio value="PHYSICAL">实体商品</el-radio>
            <el-radio value="VIRTUAL">虚拟商品</el-radio>
          </el-radio-group>
        </el-form-item>
        <template v-if="form.productType === 'PHYSICAL'">
          <el-row :gutter="12">
            <el-col :span="12">
              <el-form-item label="运费模板">
                <el-select v-model="form.freightTemplateId" placeholder="选择模板" style="width: 100%">
                  <el-option
                    v-for="t in freightTemplates.filter((x) => x.status === 'ACTIVE')"
                    :key="t.id"
                    :label="t.name"
                    :value="t.id"
                  />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="重量(克)">
                <el-input-number v-model="form.weightGrams" :min="0" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="发货地">
            <el-input v-model="form.shipAddress" maxlength="255" />
          </el-form-item>
        </template>
        <template v-else>
          <el-row :gutter="12">
            <el-col :span="12">
              <el-form-item label="交付方式">
                <el-select v-model="form.virtualDeliveryType" style="width: 100%">
                  <el-option label="卡密" value="CARD_KEY" />
                  <el-option label="兑换码" value="REDEEM_CODE" />
                  <el-option label="数字文件" value="DIGITAL_FILE" />
                  <el-option label="会员权益" value="MEMBERSHIP" />
                  <el-option label="自定义" value="CUSTOM" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="自动发货">
                <el-switch v-model="form.autoDelivery" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item v-if="form.virtualDeliveryType === 'DIGITAL_FILE'" label="文件标识">
            <el-input v-model="form.virtualFileUrl" placeholder="对象存储 key（非公开直链）" />
          </el-form-item>
        </template>
        <el-form-item label="商品描述">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>

        <el-divider content-position="left">规格定义（可选）</el-divider>
        <div v-for="(d, idx) in form.specDefs" :key="idx" class="spec-row">
          <el-input v-model="d.name" placeholder="规格名，如 颜色" style="width: 140px" />
          <el-input v-model="d._values" placeholder="规格值，逗号分隔，如 红,蓝" style="flex: 1" />
          <el-button link type="danger" @click="form.specDefs.splice(idx, 1)">删除</el-button>
        </div>
        <div class="spec-tools">
          <el-button size="small" @click="addSpecDef">添加规格</el-button>
          <el-button size="small" type="primary" plain @click="generateSkus">按规格批量生成 SKU</el-button>
        </div>

        <el-divider content-position="left">SKU 列表</el-divider>
        <el-table :data="form.skus" size="small">
          <el-table-column label="SKU 编码" width="140">
            <template #default="{ row }"><el-input v-model="row.skuCode" size="small" /></template>
          </el-table-column>
          <el-table-column label="规格（颜色=红,尺码=L）" min-width="180">
            <template #default="{ row }"><el-input v-model="row._specText" size="small" /></template>
          </el-table-column>
          <el-table-column label="售价" width="120">
            <template #default="{ row }"><el-input-number v-model="row.price" :min="0" :precision="2" size="small" controls-position="right" /></template>
          </el-table-column>
          <el-table-column label="原价" width="120">
            <template #default="{ row }"><el-input-number v-model="row.originalPrice" :min="0" :precision="2" size="small" controls-position="right" /></template>
          </el-table-column>
          <el-table-column v-if="!editingId || form.skus.some((s) => !s.id)" label="初始库存(新增)" width="130">
            <template #default="{ row }">
              <el-input-number v-if="!row.id" v-model="row.initialStock" :min="0" size="small" controls-position="right" />
              <span v-else class="mm-muted">--</span>
            </template>
          </el-table-column>
          <el-table-column label="" width="60">
            <template #default="{ $index }">
              <el-button link type="danger" @click="form.skus.splice($index, 1)">删</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button size="small" style="margin-top: 8px" @click="addSkuRow">添加 SKU</el-button>
      </el-form>
      <template #footer>
        <el-button @click="editorVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveProduct">保存</el-button>
      </template>
    </el-dialog>

    <!-- 库存弹窗 -->
    <el-dialog v-model="stockVisible" :title="`库存管理 - ${stockProduct?.name || ''}`" width="820px">
      <el-table :data="stockSkus" size="small">
        <el-table-column label="SKU" min-width="160">
          <template #default="{ row }">
            <div>{{ row.skuCode }}</div>
            <div class="mm-muted">{{ row._specText || row.specJson || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="available" label="可售" width="70" />
        <el-table-column prop="reserved" label="预占" width="70" />
        <el-table-column prop="sold" label="已售" width="70" />
        <el-table-column prop="frozen" label="冻结" width="70" />
        <el-table-column label="状态" width="70">
          <template #default="{ row }">{{ row.status === 'ACTIVE' ? '启用' : '停用' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="pickAdjustSku(row)">调整</el-button>
            <el-button link @click="openFlows(row)">流水</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-divider content-position="left">库存调整</el-divider>
      <el-form label-width="90px">
        <el-form-item label="当前 SKU">
          <span>{{ adjustForm.skuCode || '请点击上方「调整」选择 SKU' }}</span>
        </el-form-item>
        <el-form-item label="变动类型">
          <el-radio-group v-model="adjustForm.changeType">
            <el-radio value="INBOUND">入库</el-radio>
            <el-radio value="OUTBOUND">出库</el-radio>
            <el-radio value="ADJUST">盘点调整（正加负减）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="数量">
          <el-input-number v-model="adjustForm.quantity" :min="adjustForm.changeType === 'ADJUST' ? -999999 : 1" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="adjustForm.remark" maxlength="255" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :disabled="!adjustForm.skuId" @click="submitAdjust">确认调整</el-button>
        </el-form-item>
      </el-form>
    </el-dialog>

    <el-dialog v-model="flowsVisible" :title="`库存流水 - ${flowsSku?.skuCode || ''}`" width="820px">
      <el-table :data="flows" size="small">
        <el-table-column prop="type" label="类型" width="130" />
        <el-table-column prop="deltaAvailable" label="可售变化" width="80" />
        <el-table-column prop="deltaReserved" label="预占变化" width="80" />
        <el-table-column prop="deltaSold" label="已售变化" width="80" />
        <el-table-column label="变动后可售/预占/已售" min-width="160">
          <template #default="{ row }">{{ row.afterAvailable }} / {{ row.afterReserved }} / {{ row.afterSold }}</template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="140" />
        <el-table-column prop="createdAt" label="时间" width="170" />
      </el-table>
    </el-dialog>

    <!-- 卡密弹窗 -->
    <el-dialog v-model="cardVisible" :title="`卡密库存 - ${cardProduct?.name || ''}`" width="860px">
      <div class="card-bar">
        <el-select v-model="cardSkuId" style="width: 220px" @change="loadCards">
          <el-option v-for="s in cardSkus" :key="s.id" :label="`${s.skuCode}（可用卡密 ${s.cardAvailable ?? 0}）`" :value="s.id" />
        </el-select>
        <el-select v-model="cardStatus" placeholder="全部状态" clearable style="width: 130px" @change="loadCards">
          <el-option label="可用" value="AVAILABLE" />
          <el-option label="已使用" value="USED" />
          <el-option label="已作废" value="VOID" />
        </el-select>
        <el-tag type="success">可用 {{ cardStats.available ?? 0 }}</el-tag>
        <el-tag type="info">已用 {{ cardStats.used ?? 0 }}</el-tag>
        <el-tag type="danger">作废 {{ cardStats.void ?? 0 }}</el-tag>
      </div>
      <el-input
        v-model="cardInput"
        type="textarea"
        :rows="4"
        placeholder="每行一条卡密，自动去重（同一 SKU 下相同内容不会重复导入）"
      />
      <div style="margin: 10px 0">
        <el-button type="primary" :loading="cardImporting" @click="importCards">批量导入卡密</el-button>
      </div>
      <el-table :data="cardList" size="small" max-height="320">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="cardContent" label="卡密内容" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'AVAILABLE' ? 'success' : (row.status === 'USED' ? 'info' : 'danger')">
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="导入时间" width="170" />
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button v-if="row.status === 'AVAILABLE'" link type="danger" @click="voidCard(row)">作废</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 14px;
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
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

.reject-reason {
  font-size: 12px;
  color: #f56c6c;
  margin-top: 4px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.spec-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.spec-tools {
  display: flex;
  gap: 8px;
  margin-bottom: 6px;
}

.card-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

@media (max-width: 768px) {
  .head-actions {
    width: 100%;
  }

  .head-actions .el-button {
    flex: 1;
    margin-left: 0;
  }

  .spec-row {
    flex-wrap: wrap;
  }

  .spec-row > .el-input:first-child {
    width: 100% !important;
  }

  .spec-tools {
    flex-wrap: wrap;
  }
}
</style>