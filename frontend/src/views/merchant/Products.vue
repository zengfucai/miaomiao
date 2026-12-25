<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import {
  catalogApi,
  sellerProductApi,
  freightApi,
  inventoryApi,
  cardApi,
  fileApi,
  mallApi,
  appealApi,
  shopApi
} from '../../api'
import { resolveFileUrl } from '../../config'
import { compressImage } from '../../utils/image'
import { uploadImageFile } from '../../utils/upload'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const props = defineProps({ id: { type: String, required: true } })
const shopId = computed(() => Number(props.id))
const router = useRouter()

const shopInfo = ref(null)

const statusMap = {
  DRAFT: { label: '草稿', type: 'info' },
  PENDING_REVIEW: { label: '人工复核中 · 暂不可售', type: 'warning' },
  APPROVED: { label: '已通过待上架', type: 'success' },
  ON_SALE: { label: '销售中', type: 'success' },
  OFF_SALE: { label: '已下架', type: 'info' },
  REJECTED: { label: '已驳回', type: 'danger' },
  FROZEN: { label: '已冻结', type: 'danger' }
}

const loading = ref(true)
const initialized = ref(false)
const list = ref([])
const total = ref(0)
const query = reactive({ status: '', keyword: '', page: 1, size: 10 })
const selectedRows = ref([])
const batchLoading = ref(false)
const lowStockCount = computed(() => list.value.filter((r) => stockLeft(r) <= 5).length)

function stockLeft (row) {
  const skus = Array.isArray(row?.skus) ? row.skus : []
  if (!skus.length) return Number(row?.stockAvailable ?? row?.available ?? 0)
  return skus.reduce((sum, s) => sum + Number(s.stockAvailable ?? s.available ?? 0), 0)
}
function onSelectionChange (rows) { selectedRows.value = rows }
function selectableForPublish (row) { return row.approved && ['APPROVED', 'OFF_SALE'].includes(row.status) }
async function batchPublish () {
  const rows = selectedRows.value.filter(selectableForPublish)
  if (!rows.length) return ElMessage.warning('请选择已审核通过、待上架的商品')
  await ElMessageBox.confirm(`确定批量上架 ${rows.length} 个商品吗？`, '批量上架', { type: 'warning' })
  batchLoading.value = true
  try {
    for (const row of rows) await sellerProductApi.publish(shopId.value, row.id)
    ElMessage.success(`已上架 ${rows.length} 个商品`)
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '批量上架失败，请重试')
  } finally { batchLoading.value = false }
}
async function batchOffSale () {
  const rows = selectedRows.value.filter((row) => row.status === 'ON_SALE')
  if (!rows.length) return ElMessage.warning('请选择在售商品')
  await ElMessageBox.confirm(`确定批量下架 ${rows.length} 个商品吗？下架后买家将无法购买。`, '批量下架', { type: 'warning' })
  batchLoading.value = true
  try {
    for (const row of rows) await sellerProductApi.offSale(shopId.value, row.id)
    ElMessage.success(`已下架 ${rows.length} 个商品`)
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '批量下架失败，请重试')
  } finally { batchLoading.value = false }
}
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
    initialized.value = true
  }
}

async function loadShop () {
  shopInfo.value = await shopApi.detail(shopId.value).catch(() => null)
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
  images: [],
  description: '',
  productType: 'PHYSICAL',
  freightTemplateId: null,
  weightGrams: 0,
  shipAddress: '',
  virtualDeliveryType: 'CARD_KEY',
  virtualFileUrl: '',
  membershipDays: 30,
  specDefs: [],
  skus: []
})
const platformConfig = ref({ product: { autoReviewMinApproved: 3, autoReviewObservationDays: 7, manualReviewMaxPrice: 2000 } })
const digitalUploading = ref(false)
const publishTip = computed(() => {
  const p = platformConfig.value.product || {}
  return `发布即上架：通过机器审核后立即开卖，无需再点“上架”。新商家前 ${p.autoReviewMinApproved ?? 3} 件实体商品同步进入平台抽检，不影响销售；虚拟商品（卡密/兑换码/会员/数字文件）首件、敏感类目、¥${p.manualReviewMaxPrice ?? 2000} 以上高价商品需人工复核，复核期间暂不可售，商品列表会标注具体原因。`
})
const digitalFileName = computed(() => {
  const key = String(form.virtualFileUrl || '')
  return key ? key.substring(key.lastIndexOf('/') + 1) : ''
})
async function uploadDigitalFile (uploadFile) {
  if (!uploadFile?.file) return
  digitalUploading.value = true
  try {
    const res = await fileApi.uploadDigitalFile(uploadFile.file, shopId.value)
    form.virtualFileUrl = res.storageKey
    ElMessage.success('数字文件已上传，保存商品后买家只能从订单鉴权下载')
  } catch (e) {
    ElMessage.error(e?.message || '数字文件上传失败，请重试')
  } finally {
    digitalUploading.value = false
  }
}

async function onBrandChange (val) {
  if (typeof val !== 'string' || !val.trim()) return
  const res = await sellerProductApi.ensureBrand(shopId.value, val.trim())
  brands.value = await catalogApi.publicBrands()
  form.brandId = res.id
  ElMessage.success(res.created ? '品牌已自动创建，可继续使用' : '已匹配已有品牌')
}

function recommendCategory () {
  if (form.categoryId || !form.name.trim()) return
  const text = form.name
  const dict = [
    { words: ['茶', '咖啡', '零食', '食品', '水果', '生鲜', '饮料'], name: '食品生鲜' },
    { words: ['衣', '裤', '裙', '鞋', '包', '帽'], name: '服饰鞋包' },
    { words: ['手机', '电脑', '耳机', '电器', '数码', '充电'], name: '数码电器' },
    { words: ['家居', '日用', '清洁', '收纳', '纸', '杯'], name: '家居生活' },
    { words: ['会员', '卡密', '虚拟', '兑换码', '激活码'], name: '虚拟商品' }
  ]
  const hit = dict.find((d) => d.words.some((w) => text.includes(w)))
  if (!hit) return
  const flat = []
  const walk = (nodes) => (nodes || []).forEach((n) => { flat.push(n); walk(n.children) })
  walk(categories.value)
  const cat = flat.find((c) => c.name === hit.name)
  if (cat) {
    form.categoryId = cat.id
    ElMessage.info(`已按标题推荐分类：${cat.name}`)
  }
}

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
    images: [],
    description: '',
    productType: 'PHYSICAL',
    freightTemplateId: freightTemplates.value.find((t) => t.status === 'ACTIVE')?.id || null,
    weightGrams: 500,
    shipAddress: '',
    virtualDeliveryType: 'CARD_KEY',
      virtualFileUrl: '',
    membershipDays: 30,
    specDefs: [],
    skus: [{ ...newSku(), skuCode: 'DEFAULT', price: 9.9, initialStock: 10 }]
  })
  editorVisible.value = true
}

async function copyProduct (row) {
  const detail = await sellerProductApi.detail(shopId.value, row.id)
  const spu = detail.spu
  const copyImages = [...new Set([spu.mainImage, ...(Array.isArray(spu.images) ? spu.images : [])].filter(Boolean))]
  editingId.value = null
  Object.assign(form, {
    categoryId: spu.categoryId,
    brandId: spu.brandId,
    name: `${spu.name}（复制）`,
    subtitle: spu.subtitle || '',
    mainImage: copyImages[0] || '',
    images: copyImages,
    description: spu.description || '',
    productType: spu.productType,
    freightTemplateId: spu.freightTemplateId,
    weightGrams: spu.weightGrams || 500,
    shipAddress: spu.shipAddress || '',
    virtualDeliveryType: spu.virtualDeliveryType || 'CARD_KEY',
    virtualFileUrl: spu.virtualFileUrl || '',
    membershipDays: spu.membershipDays || 30,
    specDefs: [],
    skus: (detail.skus || []).filter((s) => s.status !== 'DELETED').map((s, i) => ({
      id: null,
      skuCode: `${s.skuCode || 'SKU'}-${Date.now().toString().slice(-4)}${i}`,
      spec: s.spec || {},
      _specText: specToText(s.spec || {}),
      price: Number(s.price || 0),
      originalPrice: s.originalPrice || null,
      imageUrl: s.imageUrl || '',
      initialStock: Number(s.available || 0)
    }))
  })
  if (!form.skus.length) form.skus = [{ ...newSku(), skuCode: 'DEFAULT', price: 9.9, initialStock: 10 }]
  editorVisible.value = true
}

async function openEdit (row) {
  const detail = await sellerProductApi.detail(shopId.value, row.id)
  const spu = detail.spu
  editingId.value = row.id
  let existingImages = []
  if (Array.isArray(spu.images)) {
    existingImages = [...spu.images]
  } else if (typeof spu.images === 'string' && spu.images.trim()) {
    try {
      const parsed = JSON.parse(spu.images)
      if (Array.isArray(parsed)) existingImages = parsed.filter((x) => typeof x === 'string' && x)
    } catch (e) {
      existingImages = []
    }
  }
  if (spu.mainImage && !existingImages.includes(spu.mainImage)) existingImages.unshift(spu.mainImage)
  Object.assign(form, {
    categoryId: spu.categoryId,
    brandId: spu.brandId,
    name: spu.name,
    subtitle: spu.subtitle || '',
    mainImage: spu.mainImage || existingImages[0] || '',
    images: existingImages,
    description: spu.description || '',
    productType: spu.productType,
    freightTemplateId: spu.freightTemplateId,
    weightGrams: spu.weightGrams || 0,
    shipAddress: spu.shipAddress || '',
    virtualDeliveryType: spu.virtualDeliveryType && spu.virtualDeliveryType !== 'NONE' ? spu.virtualDeliveryType : 'CARD_KEY',
    virtualFileUrl: spu.virtualFileUrl || '',
    membershipDays: spu.membershipDays || 30,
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
    price: Number(Number(s.price).toFixed(2)),
    originalPrice: s.originalPrice == null || s.originalPrice === '' ? null : Number(Number(s.originalPrice).toFixed(2)),
    imageUrl: s.imageUrl,
    initialStock: s.id ? undefined : (s.initialStock || 0)
  }
}

const mainUploading = ref(false)
const mainFileInput = ref(null)

function triggerMainPick () {
  if (mainUploading.value) return
  mainFileInput.value?.click()
}

async function onMainFilesPicked (event) {
  const files = Array.from(event.target?.files || [])
  if (event.target) event.target.value = ''
  if (!files.length) return
  mainUploading.value = true
  let uploaded = 0
  try {
    for (const file of files) {
      if (form.images.length >= 8) {
        ElMessage.warning('商品图片最多上传 8 张')
        break
      }
      try {
        const compressed = await compressImage(file)
        const url = await uploadImageFile(compressed)
        form.images.push(url)
        if (!form.mainImage) form.mainImage = url
        uploaded++
      } catch (err) {
        ElMessage.error(`${file.name || '图片'}：${err?.message || '上传失败'}`)
      }
    }
  } finally {
    mainUploading.value = false
  }
  if (uploaded) ElMessage.success(`已上传 ${uploaded} 张图片`)
}

function setMainImage (url) {
  const idx = form.images.indexOf(url)
  if (idx > 0) {
    form.images.splice(idx, 1)
    form.images.unshift(url)
  }
  form.mainImage = url
}

function removeImage (url) {
  form.images = form.images.filter((x) => x !== url)
  if (form.mainImage === url) form.mainImage = form.images[0] || ''
}

async function uploadSkuImage (row, { file }) {
  row._uploading = true
  try {
    const compressed = await compressImage(file)
    row.imageUrl = await uploadImageFile(compressed)
  } catch (err) {
    ElMessage.error(err?.message || '图片上传失败')
  } finally {
    row._uploading = false
  }
}

function notifyProductSaved (res, editing) {
  const spu = res?.spu || res || {}
  const status = spu.status
  const reason = spu.rejectReason
  const revision = res?.latestRevision || res?.pendingRevision
  if (editing && revision?.status === 'REJECTED') {
    ElMessage.error(`改版未通过，未保存：${revision.reason || '请按提示修改后重试'}；旧版继续销售`)
  } else if (status === 'REJECTED') {
    ElMessage.error(`商品已被驳回${reason ? '：' + reason : '，请按提示修改后重新提交'}`)
  } else if (status === 'PENDING_REVIEW') {
    ElMessage.warning(`商品已提交，等待人工复核${reason ? '：' + reason : '，复核通过后自动上架'}`)
  } else if (editing && res?.pendingRevision?.status === 'PENDING') {
    ElMessage.success('商品已保存，改版审核中；旧版继续正常销售')
  } else if (status === 'ON_SALE') {
    ElMessage.success(editing ? '商品已保存，当前正常销售中' : '商品已自动上架，无需再点上架')
  } else {
    ElMessage.success('商品已保存')
  }
}

async function saveProduct () {
  if (!form.categoryId) return ElMessage.warning('请选择分类')
  if (!form.name.trim()) return ElMessage.warning('请填写商品名称')
  if (!(form.mainImage || form.images[0])) return ElMessage.warning('请至少上传一张商品主图')
  if (!form.skus.length) return ElMessage.warning('至少一个 SKU')
  if (form.skus.some((s) => !Number.isFinite(Number(s.price)) || Number(s.price) < 0)) return ElMessage.warning('请填写正确的销售价')
  if (form.productType === 'PHYSICAL' && !form.freightTemplateId) {
    return ElMessage.warning('实体商品必须选择运费模板（可先到「运费模板」页面创建）')
  }
  const payload = {
    categoryId: form.categoryId,
    brandId: form.brandId || null,
    name: form.name.trim(),
    subtitle: form.subtitle,
    mainImage: form.mainImage || form.images[0] || '',
    images: form.images,
    description: form.description,
    productType: form.productType,
    specDefs: form.specDefs
      .map((d) => ({
        name: (d.name || '').trim(),
        values: (d._values || '').split(/[,，]/).map((v) => v.trim()).filter(Boolean)
      }))
      .filter((d) => d.name),
    virtualDeliveryType: form.productType === 'VIRTUAL' ? form.virtualDeliveryType : 'NONE',
    virtualFileUrl: form.virtualFileUrl,
    membershipDays: form.membershipDays,
    freightTemplateId: form.productType === 'PHYSICAL' ? form.freightTemplateId : null,
    weightGrams: form.weightGrams || 0,
    shipAddress: form.shipAddress,
    skus: form.skus.map((s) => {
      const item = skuPayload(s)
      item.price = Number(Number(item.price || 0).toFixed(2))
      item.originalPrice = item.originalPrice == null ? null : Number(Number(item.originalPrice).toFixed(2))
      return item
    })
  }
  saving.value = true
  try {
    if (editingId.value) {
      const res = await sellerProductApi.update(shopId.value, editingId.value, payload)
      notifyProductSaved(res, true)
    } else {
      const res = await sellerProductApi.create(shopId.value, payload)
      notifyProductSaved(res, false)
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
  const res = await sellerProductApi.submit(shopId.value, row.id)
  const spu = res?.spu || res || {}
  if (spu.status === 'ON_SALE') {
    ElMessage.success('系统审核已通过，商品已自动上架，无需再点上架')
  } else if (spu.status === 'PENDING_REVIEW') {
    ElMessage.warning(`已提交，等待人工复核${spu.rejectReason ? '：' + spu.rejectReason : '，通过后自动上架'}`)
  } else if (spu.status === 'REJECTED') {
    ElMessage.error(`商品已被驳回${spu.rejectReason ? '：' + spu.rejectReason : '，请按提示修改后重试'}`)
  } else {
    ElMessage.success('已提交')
  }
  await load()
}

async function doPublish (row) {
  const res = await sellerProductApi.publish(shopId.value, row.id)
  // 按实际状态提示：直接上架 / 转人工复核 / 自助修复被退回，不能一律说已上架
  notifyProductSaved(res, false)
  await load()
}

async function doOffSale (row) {
  await ElMessageBox.confirm(`确定下架「${row.name}」吗？`, '提示', { type: 'warning' })
  await sellerProductApi.offSale(shopId.value, row.id)
  ElMessage.success('已下架')
  await load()
}

async function appealProduct (row) {
  const { value } = await ElMessageBox.prompt('请写明商品被拦截/冻结的情况和申诉理由，平台复核后会回复。', `商品申诉 · ${row.name}`, {
    inputType: 'textarea',
    inputValidator: (v) => (v && v.trim().length >= 10) || '请至少填写 10 个字的申诉理由'
  })
  await appealApi.submit(shopId.value, { targetType: 'PRODUCT', targetId: row.id, reason: value.trim() })
  ElMessage.success('申诉已提交，平台会尽快处理')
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
  // 弹窗内 SKU 可售数和背后的商品列表都要立即反映调整结果
  await Promise.all([openStock({ id: stockProduct.value.id }), load()])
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
const cardLoading = ref(false)
let cardLoadSeq = 0

function pendingVirtualDelivery (row) {
  const next = row?.pendingRevision?.new
  if (!next || next.productType !== 'VIRTUAL') return null
  return ['CARD_KEY', 'REDEEM_CODE'].includes(next.virtualDeliveryType) ? next.virtualDeliveryType : null
}

function isCardProduct (row) {
  return (row.productType === 'VIRTUAL' && ['CARD_KEY', 'REDEEM_CODE'].includes(row.virtualDeliveryType))
    || !!pendingVirtualDelivery(row)
}

function cardButtonLabel (row) {
  return cardKindOf(pendingVirtualDelivery(row) || row.virtualDeliveryType)
}

function cardKindOf (type) {
  if (type === 'REDEEM_CODE') return '兑换码'
  if (type === 'MEMBERSHIP') return '会员权益'
  if (type === 'DIGITAL_FILE') return '数字文件'
  return '卡密'
}

const cardKind = computed(() => cardKindOf(cardProduct.value?.virtualDeliveryType))
const cardAvailableLabel = computed(() => `可用${cardKind.value}`)

async function openCards (row) {
  const seq = ++cardLoadSeq
  cardVisible.value = true
  cardLoading.value = true
  cardProduct.value = { id: row.id, name: row.name, virtualDeliveryType: pendingVirtualDelivery(row) || row.virtualDeliveryType }
  cardSkus.value = []
  cardSkuId.value = null
  cardList.value = []
  cardStats.value = { available: 0, used: 0, void: 0 }
  cardInput.value = ''
  cardStatus.value = ''
  try {
    const detail = await sellerProductApi.detail(shopId.value, row.id)
    if (seq !== cardLoadSeq) return
    const pending = detail.pendingRevision
    cardProduct.value = {
      ...detail.spu,
      virtualDeliveryType: pending?.new?.virtualDeliveryType || detail.spu.virtualDeliveryType
    }
    cardSkus.value = detail.skus
    const pendingIds = (pending?.new?.skus || []).map((x) => Number(x.id)).filter((x) => Number.isFinite(x) && x > 0)
    cardSkuId.value = pendingIds.length
      ? (detail.skus.find((x) => pendingIds.includes(Number(x.id)))?.id || pendingIds[0])
      : (detail.skus[0]?.id || null)
    await loadCards(seq)
  } finally {
    if (seq === cardLoadSeq) cardLoading.value = false
  }
}

async function loadCards (seq = ++cardLoadSeq) {
  if (!cardSkuId.value || !cardProduct.value?.id) return
  cardLoading.value = true
  try {
    const res = await cardApi.list(shopId.value, cardProduct.value.id, cardSkuId.value, {
      status: cardStatus.value || undefined,
      page: 1,
      size: 100
    })
    if (seq !== cardLoadSeq) return
    cardList.value = res.list || []
    cardStats.value = res.stats || { available: 0, used: 0, void: 0 }
    // 下拉里的可用卡密数跟随当前 SKU 的实际统计刷新，导入/作废后不再停留在打开弹窗时的旧值
    const current = cardSkus.value.find((s) => Number(s.id) === Number(cardSkuId.value))
    if (current) current.cardAvailable = Number(cardStats.value.available || 0)
  } finally {
    if (seq === cardLoadSeq) cardLoading.value = false
  }
}

function closeCards () {
  cardLoadSeq++
  cardVisible.value = false
  cardList.value = []
  cardStats.value = {}
  cardProduct.value = null
  cardSkuId.value = null
}

async function importCards () {
  const lines = cardInput.value.split(/\r?\n/).map((s) => s.trim()).filter(Boolean)
  if (!lines.length) return ElMessage.warning(`请输入${cardKind.value}，每行一条`)
  cardImporting.value = true
  try {
    const res = await cardApi.importCards(shopId.value, cardProduct.value.id, cardSkuId.value, cardInput.value)
    ElMessage.success(`导入 ${res.imported} 条，重复跳过 ${res.duplicated} 条`)
    cardInput.value = ''
    await Promise.all([loadCards(), load()])
  } finally {
    cardImporting.value = false
  }
}

async function voidCard (card) {
  await ElMessageBox.confirm(`确定作废这张${cardKind.value}吗？`, '提示', { type: 'warning' })
  await cardApi.voidCard(shopId.value, cardProduct.value.id, cardSkuId.value, card.id)
  ElMessage.success('已作废')
  await loadCards()
}

onMounted(async () => {
  mallApi.platformConfig().then((cfg) => { platformConfig.value = cfg }).catch(() => {})
  await Promise.all([loadMeta(), loadShop()])
  await load()
  window.addEventListener('focus', refreshOnFocus)
  document.addEventListener('visibilitychange', refreshOnVisibility)
  refreshTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible') { load().catch(() => {}); loadShop().catch(() => {}) }
  }, 15000)
})

let refreshTimer = null
function refreshOnFocus () { load().catch(() => {}); loadShop().catch(() => {}) }
function refreshOnVisibility () {
  if (document.visibilityState === 'visible') { load().catch(() => {}); loadShop().catch(() => {}) }
}
onUnmounted(() => {
  window.removeEventListener('focus', refreshOnFocus)
  document.removeEventListener('visibilitychange', refreshOnVisibility)
  if (refreshTimer) window.clearInterval(refreshTimer)
})
</script>

<template>
  <div>
    <div class="mm-card">
      <div class="head">
        <div>
          <h2 class="mm-title">商品管理</h2>
          <div class="mm-muted">支持实体/虚拟商品、多 SKU、审核流转、库存与虚拟交付</div>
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
        <el-button type="success" plain :loading="batchLoading" :disabled="!selectedRows.length" @click="batchPublish">批量上架（已审核通过）</el-button>
        <el-button type="warning" plain :loading="batchLoading" :disabled="!selectedRows.length" @click="batchOffSale">批量下架</el-button>
      </div>

      <el-alert
        class="stock-alert"
        type="info"
        :closable="false"
        :title="publishTip"
      />

      <el-alert
        v-if="shopInfo?.listingLimit"
        class="stock-alert"
        type="warning"
        :closable="false"
        show-icon
        :title="`店铺上架受限：当前最多在售 ${shopInfo.listingLimit} 件`"
      >
        <div>原因：{{ shopInfo.listingLimitReason || '店铺违规累计触发在售数量限制' }}</div>
        <div>解除方式：{{ shopInfo.listingLimitRelease || '提交申诉，平台复核通过后解除；无自动到期' }}</div>
      </el-alert>

      <el-alert
        v-if="lowStockCount"
        class="stock-alert"
        type="warning"
        :closable="false"
        :title="`库存预警：本页有 ${lowStockCount} 个商品库存 ≤ 5，请及时补货`"
      />

      <MmSkeleton v-if="!initialized" type="list" :count="5" />
      <el-table v-else class="product-table" v-loading="loading" :data="list" size="small" scrollbar-always-on @selection-change="onSelectionChange">
        <el-table-column type="selection" width="42" />
        <el-table-column label="商品" min-width="220">
          <template #default="{ row }">
            <div class="name">
              {{ row.name }}
              <el-tag v-if="row.pendingRevision?.status === 'PENDING'" size="small" type="warning" effect="plain">改版待审</el-tag>
            </div>
            <div class="mm-muted">
              {{ row.productType === 'VIRTUAL'
                ? `虚拟 · ${cardKindOf(row.virtualDeliveryType)}`
                : (pendingVirtualDelivery(row) ? `实体 → 待审虚拟 · ${cardKindOf(pendingVirtualDelivery(row))}` : '实体商品') }} · 分类 {{ row.categoryName || row.categoryId }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="SKU/价格" min-width="160">
          <template #default="{ row }">
            <div v-for="s in row.skus" :key="s.id" class="sku-line">
              {{ s.skuCode }}：￥{{ Number(s.price || 0).toFixed(2) }}
              <el-tag v-if="s.status === 'DISABLED'" size="small" type="info">停用</el-tag>
              <el-tag v-if="Number(s.stockAvailable ?? s.available ?? 0) <= 5" size="small" type="danger">库存 {{ Number(s.stockAvailable ?? s.available ?? 0) }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="statusMap[row.status]?.type" size="small">{{ statusMap[row.status]?.label || row.status }}</el-tag>
            <div v-if="['REJECTED', 'PENDING_REVIEW'].includes(row.status)" class="reject-reason">
              {{ row.rejectReason || '平台人工复核中：虚拟商品/敏感类目/高价商品等需复核，复核通过后自动上架' }}
            </div>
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
            >发布/重新提交</el-button>
            <el-button v-if="row.approved && ['APPROVED', 'OFF_SALE'].includes(row.status)" link type="success" @click="doPublish(row)">上架</el-button>
            <el-button v-if="row.status === 'ON_SALE'" link type="warning" @click="doOffSale(row)">下架</el-button>
            <el-button link @click="openStock(row)">库存</el-button>
            <el-button v-if="isCardProduct(row)" link @click="openCards(row)">{{ cardButtonLabel(row) }}</el-button>
            <el-button v-if="row.rejectReason || ['REJECTED', 'FROZEN'].includes(row.status)" link type="warning" @click="appealProduct(row)">申诉</el-button>
            <el-button link @click="copyProduct(row)">复制</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="product-cards">
        <div v-if="initialized && !list.length" class="product-empty" style="padding:16px;text-align:center;color:var(--mm-text-secondary)">暂无商品，点击“新建商品”开始上架</div>
        <div v-for="row in list" :key="row.id" class="product-card">
          <div class="product-card-head">
            <div class="name">{{ row.name }}</div>
            <el-tag :type="statusMap[row.status]?.type" size="small">{{ statusMap[row.status]?.label || row.status }}</el-tag>
          </div>
          <div class="mm-muted product-meta">
            {{ row.productType === 'VIRTUAL' ? `虚拟 · ${cardKindOf(row.virtualDeliveryType)}` : '实体商品' }} · 分类 {{ row.categoryName || row.categoryId }}
          </div>
          <div v-for="s in row.skus" :key="s.id" class="sku-line">
            {{ s.skuCode }}：￥{{ Number(s.price || 0).toFixed(2) }}
            <el-tag v-if="s.status === 'DISABLED'" size="small" type="info">停用</el-tag>
            <el-tag v-if="Number(s.stockAvailable ?? s.available ?? 0) <= 5" size="small" type="danger">库存 {{ Number(s.stockAvailable ?? s.available ?? 0) }}</el-tag>
          </div>
          <div v-if="['REJECTED', 'PENDING_REVIEW'].includes(row.status) && row.rejectReason" class="reject-reason">{{ row.rejectReason }}</div>
          <div class="product-card-actions">
            <el-button v-if="['DRAFT', 'REJECTED', 'APPROVED', 'OFF_SALE', 'ON_SALE'].includes(row.status)" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="['DRAFT', 'REJECTED'].includes(row.status) || (row.status === 'OFF_SALE' && !row.approved)" link type="primary" @click="doSubmit(row)">发布/重新提交</el-button>
            <el-button v-if="row.approved && ['APPROVED', 'OFF_SALE'].includes(row.status)" link type="success" @click="doPublish(row)">上架</el-button>
            <el-button v-if="row.status === 'ON_SALE'" link type="warning" @click="doOffSale(row)">下架</el-button>
            <el-button link @click="openStock(row)">库存</el-button>
            <el-button v-if="isCardProduct(row)" link @click="openCards(row)">{{ cardButtonLabel(row) }}</el-button>
            <el-button v-if="row.rejectReason || ['REJECTED', 'FROZEN'].includes(row.status)" link type="warning" @click="appealProduct(row)">申诉</el-button>
            <el-button link @click="copyProduct(row)">复制</el-button>
          </div>
        </div>
      </div>

      <div v-if="initialized" class="pager">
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
    <el-dialog v-model="editorVisible" :title="editingId ? '编辑商品' : '新建商品'" width="min(900px, 94vw)" top="4vh">
      <el-form label-width="100px">
        <el-form-item label="商品名称">
          <el-input v-model="form.name" maxlength="150" @blur="recommendCategory" />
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
              <div style="display:flex;gap:6px;width:100%">
                <el-select v-model="form.brandId" placeholder="可不选" clearable filterable allow-create default-first-option style="flex:1" @change="onBrandChange">
                  <el-option v-for="b in brands" :key="b.id" :label="b.name" :value="b.id" />
                </el-select>
              </div>
              <div class="brand-tip">没有品牌？直接输入新品牌名并回车，系统自动建「待完善」品牌。</div>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="商品图片">
          <div class="image-uploader">
            <div v-if="form.images.length" class="image-grid">
              <div v-for="url in form.images" :key="url" class="image-item" :class="{ main: url === form.mainImage }">
                <img :src="resolveFileUrl(url)" alt="商品图片" />
                <span v-if="url === form.mainImage" class="main-badge">主图</span>
                <div class="image-actions">
                  <el-button v-if="url !== form.mainImage" link size="small" @click="setMainImage(url)">设为主图</el-button>
                  <el-button link size="small" type="danger" @click="removeImage(url)">移除</el-button>
                </div>
              </div>
              <button v-if="form.images.length < 8" type="button" class="image-add" :disabled="mainUploading" @click="triggerMainPick">
                <span class="plus">+</span>
                <span>{{ mainUploading ? '上传中…' : '继续添加' }}</span>
              </button>
            </div>
            <div v-else class="image-empty">
              <button type="button" class="image-add" :disabled="mainUploading" @click="triggerMainPick">
                <span class="plus">+</span>
                <span>{{ mainUploading ? '上传中…' : '上传商品图片' }}</span>
              </button>
              <div class="mm-muted upload-tip">支持 JPG / PNG / GIF / WebP，可一次选择多张；上传前自动压缩，最长边 1600px，单张不超过 5MB，最多 8 张，第一张默认为主图。</div>
            </div>
            <input ref="mainFileInput" type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple hidden @change="onMainFilesPicked" />
          </div>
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
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="交付说明">
                <span class="muted-text">虚拟商品支付成功后自动交付，无需手动发货</span>
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item v-if="form.virtualDeliveryType === 'DIGITAL_FILE'" label="数字文件">
            <div style="width: 100%">
              <el-upload :show-file-list="false" :http-request="uploadDigitalFile" :disabled="digitalUploading">
                <el-button :loading="digitalUploading">选择文件上传</el-button>
              </el-upload>
              <div v-if="form.virtualFileUrl" class="muted-text" style="margin-top: 6px">
                已上传：{{ digitalFileName }}
                <el-button link type="danger" @click="form.virtualFileUrl = ''">移除</el-button>
              </div>
              <div class="muted-text" style="margin-top: 4px">支持 PDF/ZIP/TXT/Office/CSV/MP4/MP3/JPG/PNG，最大 50MB；文件存私有目录，买家只能从订单鉴权下载。</div>
            </div>
          </el-form-item>
          <el-form-item v-if="form.virtualDeliveryType === 'MEMBERSHIP'" label="会员有效天数">
            <el-input-number v-model="form.membershipDays" :min="1" :max="3650" />
            <span class="muted-text" style="margin-left: 8px">从支付成功开始计算，到期时间写入会员权益记录</span>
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
        <el-table :data="form.skus" size="small" scrollbar-always-on>
          <el-table-column label="SKU 编码" width="140">
            <template #default="{ row }"><el-input v-model="row.skuCode" size="small" /></template>
          </el-table-column>
          <el-table-column label="规格（颜色=红,尺码=L）" min-width="180">
            <template #default="{ row }"><el-input v-model="row._specText" size="small" /></template>
          </el-table-column>
          <el-table-column label="图片" width="100">
            <template #default="{ row }">
              <div class="sku-image">
                <img v-if="row.imageUrl" :src="resolveFileUrl(row.imageUrl)" alt="SKU 图片" />
                <el-upload
                  :show-file-list="false"
                  accept="image/jpeg,image/png,image/webp,image/gif"
                  :http-request="(opt) => uploadSkuImage(row, opt)"
                >
                  <el-button link type="primary" size="small" :loading="row._uploading">{{ row.imageUrl ? '更换' : '上传' }}</el-button>
                </el-upload>
                <el-button v-if="row.imageUrl" link type="danger" size="small" @click="row.imageUrl = ''">清除</el-button>
              </div>
            </template>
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
    <el-dialog v-model="stockVisible" :title="`库存管理 - ${stockProduct?.name || ''}`" width="min(820px, 94vw)">
      <el-table :data="stockSkus" size="small" scrollbar-always-on>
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

    <el-dialog v-model="flowsVisible" :title="`库存流水 - ${flowsSku?.skuCode || ''}`" width="min(820px, 94vw)">
      <el-table :data="flows" size="small" scrollbar-always-on>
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

    <!-- 卡密/兑换码库存弹窗 -->
    <el-dialog v-model="cardVisible" :title="`${cardKind}库存 - ${cardProduct?.name || ''}`" width="min(860px, 94vw)" @closed="closeCards">
      <div class="card-bar">
        <el-select v-model="cardSkuId" style="width: 220px" @change="() => loadCards()">
          <el-option v-for="s in cardSkus" :key="s.id" :label="`${s.skuCode}（${cardAvailableLabel} ${s.cardAvailable ?? 0}）`" :value="s.id" />
        </el-select>
        <el-select v-model="cardStatus" placeholder="全部状态" clearable style="width: 130px" @change="() => loadCards()">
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
        placeholder="每行一条，自动去重；整段连续粘贴的多条内容会自动拆分"
      />
      <div style="margin: 10px 0">
        <el-button type="primary" :loading="cardImporting" @click="importCards">批量导入{{ cardKind }}</el-button>
      </div>
      <el-table v-loading="cardLoading" :data="cardList" size="small" max-height="320" scrollbar-always-on>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="cardContent" :label="`${cardKind}内容`" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'AVAILABLE' ? 'success' : (row.status === 'USED' ? 'info' : 'danger')">
              {{ { AVAILABLE: '可用', USED: '已使用', VOID: '已作废', VOIDED: '已作废' }[row.status] || '未知状态' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="导入时间" width="170"><template #default="{ row }">{{ String(row.createdAt || '').replace('T', ' ').slice(0, 19) }}</template></el-table-column>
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
  color: var(--mm-color-error);
  margin-top: 4px;
}

.stock-alert { margin-bottom: 10px; }
.brand-tip { font-size: 12px; color: var(--mm-text-3); margin-top: 4px; }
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

.image-uploader {
  width: 100%;
}

.image-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(104px, 1fr));
  gap: 10px;
}

.image-item {
  position: relative;
  width: 100%;
  aspect-ratio: 1;
  border-radius: var(--mm-radius-md);
  overflow: hidden;
  border: 1px solid var(--mm-border);
  background: var(--mm-bg-page);
}

.image-item.main {
  border: 2px solid var(--mm-color-primary);
  box-shadow: 0 0 0 2px rgba(var(--mm-color-primary-rgb), 0.12);
}

.image-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.main-badge {
  position: absolute;
  top: 0;
  left: 0;
  padding: 2px 8px;
  font-size: 11px;
  color: #fff;
  background: var(--mm-color-primary);
  border-bottom-right-radius: var(--mm-radius-md);
}

.image-actions {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  justify-content: center;
  gap: 2px;
  padding: 4px 2px;
  background: rgba(15, 23, 42, 0.72);
  opacity: 0;
  transition: opacity 0.15s ease;
}

.image-item:hover .image-actions,
.image-item:focus-within .image-actions {
  opacity: 1;
}

.image-actions .el-button {
  color: #fff;
  margin: 0;
}

.image-actions .el-button.is-danger {
  color: #fca5a5;
}

.image-add {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  width: 120px;
  height: 120px;
  border: 1px dashed var(--mm-border-strong);
  border-radius: var(--mm-radius-md);
  background: var(--mm-bg-page);
  color: var(--mm-text-3);
  font-size: 13px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.image-add:hover:not(:disabled) {
  border-color: var(--mm-color-primary);
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-softer);
}

.image-add:disabled {
  cursor: wait;
  opacity: 0.7;
}

.image-add .plus {
  font-size: 26px;
  line-height: 1;
}

.image-empty {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
}

.upload-tip {
  max-width: 420px;
  font-size: 12px;
  line-height: 1.7;
  padding-top: 4px;
}

.sku-image {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.sku-image img {
  width: 32px;
  height: 32px;
  border-radius: var(--mm-radius-md);
  object-fit: cover;
  border: 1px solid var(--mm-border);
}

@media (hover: none) {
  .image-actions {
    opacity: 1;
  }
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


.product-cards { display: none; }
@media (max-width: 1000px) {
  .product-table { display: none; }
  .product-cards { display: grid; gap: 10px; }
  .product-card {
    border: 1px solid var(--mm-border);
    border-radius: 12px;
    padding: 12px;
    background: var(--mm-bg-card);
  }
  .product-card-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 8px;
  }
  .product-meta { margin-top: 4px; font-size: 12px; }
  .product-card .sku-line { margin-top: 4px; font-size: 12px; word-break: break-all; }
  .product-card-actions {
    display: flex;
    flex-wrap: wrap;
    gap: 2px 8px;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px solid var(--mm-border);
  }
  .product-card-actions .el-button { margin-left: 0; }
}
</style>
