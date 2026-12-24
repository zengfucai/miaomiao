<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { merchantApi } from '../../api'
import { uploadImageFile } from '../../utils/upload'
import { resolveFileUrl } from '../../config'
import { useUserStore } from '../../stores/user'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const store = useUserStore()
const router = useRouter()
const loading = ref(true)
const creating = ref(false)
const dialogVisible = ref(false)
const workbench = ref({ totals: {}, shops: [], recentOrders: [] })
const formRef = ref()
const form = reactive({
  shopName: '',
  logoUrl: '',
  bannerUrl: '',
  announcement: '',
  description: ''
})
const rules = {
  shopName: [{ required: true, message: '请输入店铺名称', trigger: 'blur' }]
}
const logoUploading = ref(false)
function enterShop (shop, sub = '') {
  if (shop.status !== 'OPEN') {
    const label = statusMap[shop.status]?.label || shop.status
    ElMessage.info(`店铺「${shop.shopName}」当前${label}，审核通过并营业后才能进入管理`)
    return
  }
  router.push(`/merchant/shops/${shop.id}${sub}`)
}
async function uploadLogo(options) {
  logoUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    form.logoUrl = url
    ElMessage.success('店铺 Logo 上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || 'Logo 上传失败')
    options.onError?.(e)
  } finally {
    logoUploading.value = false
  }
}

const statusMap = {
  PENDING: { label: '处理中', type: 'warning' },
  OPEN: { label: '营业中', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
  SUSPENDED: { label: '已暂停', type: 'danger' },
  CLOSED: { label: '已关闭', type: 'info' }
}

const orderStatusMap = {
  PENDING_PAYMENT: '待支付',
  PAID: '待发货',
  SHIPPED: '已发货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  REFUNDED: '已退款',
  CLOSED: '已关闭'
}

const canCreateShop = computed(() => !!store.merchant && store.merchant.status === 'NORMAL')
function identityLabel (shop) {
  const n = String(shop.identityName || shop.myRoleName || '')
  if (n.includes('店主') || n.includes('负责人') || n.includes('店主')) return '店主'
  return '店员'
}

const isShopStaffOnly = computed(() => !store.merchant && (store.shops || []).some((s) => s.identity === 'STAFF'))
const createBlockReason = computed(() => {
  const st = store.merchant?.status
  if (st === 'NORMAL') return ''
  if (st === 'PENDING') return '入驻资料已提交，系统自动审核中，通过后可直接创建店铺'
  if (st === 'REJECTED') return '入驻申请已被驳回，请到「入驻资料」查看原因并重新提交'
  return '请先完成商家入驻并通过审核，才可创建店铺'
})
const shops = computed(() => workbench.value.shops || [])
const totals = computed(() => workbench.value.totals || {})

function canShopModule (shop, permissions) {
  if (shop.shopsPermissionAll) return true
  const owned = shop.permissions || []
  return permissions.some((p) => owned.includes(p))
}

function money (v) {
  return '¥' + Number(v || 0).toFixed(2)
}

async function load () {
  loading.value = true
  try {
    workbench.value = await merchantApi.workbench()
  } finally {
    loading.value = false
  }
}

function openCreate () {
  Object.assign(form, { shopName: '', logoUrl: '', bannerUrl: '', announcement: '', description: '' })
  dialogVisible.value = true
}

async function createShop () {
  await formRef.value.validate()
  creating.value = true
  try {
    const res = await merchantApi.createShop(form)
    if (res?.reused) {
      ElMessage.info('已存在同名店铺，已为你打开原店铺申请，无需重复创建')
    } else {
      ElMessage.success('店铺已自动开通，可直接上架商品') 
    }
    dialogVisible.value = false
    await load()
    await store.fetchShops()
  } finally {
    creating.value = false
  }
}

onMounted(async () => {
  await Promise.all([store.fetchMerchant(), store.fetchShops(), load()])
})
</script>

<template>
  <div v-loading="loading" class="workbench">
    <!-- 顶部欢迎 & 创建 -->
    <div class="mm-card head-card">
      <div>
        <h2 class="mm-title">商家工作台</h2>
        <div class="mm-muted">
          <template v-if="isShopStaffOnly">当前为店员，可管理以下已加入的店铺</template>
          <template v-else>当前商家主体：{{ store.merchant?.merchantName || '-' }}，一个账号可经营多家店铺</template>
        </div>
      </div>
      <div v-if="!isShopStaffOnly" class="create-wrap">
        <el-button type="primary" :disabled="!canCreateShop" @click="openCreate">创建店铺</el-button>
        <span v-if="createBlockReason" class="create-hint">{{ createBlockReason }}</span>
      </div>
    </div>

    <MmSkeleton v-if="loading" type="list" :count="6" />
    <template v-else>
    <!-- 核心指标 -->
    <div class="kpi-grid">
      <div v-if="!isShopStaffOnly" class="kpi main">
        <div class="kpi-label">今日成交额</div>
        <div class="kpi-value">{{ money(totals.todaySales) }}</div>
        <div class="kpi-sub">本月 {{ money(totals.monthSales) }}</div>
      </div>
      <div v-if="!isShopStaffOnly" class="kpi">
        <div class="kpi-label">累计成交额</div>
        <div class="kpi-value">{{ money(totals.totalSales) }}</div>
        <div class="kpi-sub">已支付且扣除退款</div>
      </div>
      <div class="kpi clickable" @click="shops[0] && router.push(`/merchant/shops/${shops[0].id}/orders`)">
        <div class="kpi-label">待发货订单</div>
        <div class="kpi-value warn-text">{{ totals.pendingShip ?? 0 }}</div>
        <div class="kpi-sub">查看订单 ›</div>
      </div>
      <div class="kpi clickable" @click="shops[0] && router.push(`/merchant/shops/${shops[0].id}/aftersales`)">
        <div class="kpi-label">待处理售后</div>
        <div class="kpi-value danger-text">{{ totals.pendingAftersale ?? 0 }}</div>
        <div class="kpi-sub">查看售后 ›</div>
      </div>
      <div class="kpi">
        <div class="kpi-label">在售商品</div>
        <div class="kpi-value">{{ totals.onSaleProducts ?? 0 }}</div>
        <div class="kpi-sub">共 {{ shops.length }} 家店铺</div>
      </div>
    </div>

    <!-- 店铺列表 -->
    <div class="section-head">
      <h3 class="sub-title">我的店铺</h3>
      <span class="mm-muted">点击店铺卡片进入店铺管理</span>
    </div>
    <el-empty v-if="!loading && !shops.length" description="还没有店铺，点击右上角创建第一家店铺吧" />
    <div v-else class="shop-grid">
      <div v-for="shop in shops" :key="shop.id" class="shop-card">
        <div class="shop-head" @click="enterShop(shop)">
          <img v-if="shop.logoUrl" :src="resolveFileUrl(shop.logoUrl)" class="shop-avatar-img" :alt="shop.shopName" />
          <div v-else class="shop-avatar">{{ shop.shopName.slice(0, 1) }}</div>
          <div class="shop-info">
            <div class="shop-name">{{ shop.shopName }}</div>
            <div class="mm-muted">{{ shop.shopType === 'SELF' ? '平台自营' : '第三方店铺' }} · {{ identityLabel(shop) }}</div>
          </div>
          <el-tag :type="statusMap[shop.status]?.type" round>{{ statusMap[shop.status]?.label || shop.status }}</el-tag>
        </div>

        <div class="shop-stats">
          <div v-if="!isShopStaffOnly"><span>今日成交</span><b>{{ money(shop.todaySales) }}</b></div>
          <div v-if="!isShopStaffOnly"><span>本月成交</span><b>{{ money(shop.monthSales) }}</b></div>
          <div><span>待发货</span><b :class="{ warn: shop.pendingShip > 0 }">{{ shop.pendingShip }}</b></div>
          <div><span>待售后</span><b :class="{ danger: shop.pendingAftersale > 0 }">{{ shop.pendingAftersale }}</b></div>
        </div>

        <div class="shop-actions">
          <button v-if="canShopModule(shop, ['shop:product:manage'])" @click="enterShop(shop, '/products')">商品</button>
          <button v-if="canShopModule(shop, ['shop:order:manage', 'shop:aftersale:manage'])" @click="enterShop(shop, '/orders')">订单</button>
          <button v-if="canShopModule(shop, ['shop:order:manage', 'shop:aftersale:manage'])" @click="enterShop(shop, '/aftersales')">售后</button>
          <button v-if="canShopModule(shop, ['shop:finance:view', 'shop:finance:operate'])" @click="enterShop(shop, '/finance')">财务</button>
        </div>

        <el-alert
          v-if="shop.status === 'REJECTED' && shop.rejectReason"
          :title="`驳回原因：${shop.rejectReason}`"
          type="error"
          :closable="false"
          show-icon
          class="reject"
        />
      </div>
    </div>

    <!-- 最近订单 -->
    <div v-if="workbench.recentOrders?.length" class="mm-card recent-card">
      <div class="section-head">
        <h3 class="sub-title">最近订单</h3>
        <span class="mm-muted">展示各店铺最新 6 笔订单</span>
      </div>
      <el-table :data="workbench.recentOrders" size="small">
        <el-table-column label="订单号" min-width="170">
          <template #default="{ row }">
            <a class="order-link" @click="router.push(`/merchant/shops/${row.shopId}/orders`)">{{ row.orderNo }}</a>
          </template>
        </el-table-column>
        <el-table-column prop="shopName" label="店铺" min-width="110" show-overflow-tooltip />
        <el-table-column prop="receiverName" label="买家" width="100" />
        <el-table-column label="金额" width="100">
          <template #default="{ row }">{{ money(row.payableAmount) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" effect="light" round>{{ orderStatusMap[row.status] || row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="下单时间" width="160">
          <template #default="{ row }">{{ String(row.createdAt || '').replace('T', ' ') }}</template>
        </el-table-column>
      </el-table>
    </div>

    </template>
    <el-dialog v-model="dialogVisible" title="创建店铺" width="520px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="店铺名称" prop="shopName">
          <el-input v-model="form.shopName" maxlength="100" placeholder="例如：小猫严选数码店" />
        </el-form-item>
        <el-form-item label="店铺 Logo">
          <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
            <el-upload :show-file-list="false" :http-request="uploadLogo" accept="image/*">
              <el-button size="small" :loading="logoUploading">上传 Logo</el-button>
            </el-upload>
            <img v-if="form.logoUrl" :src="resolveFileUrl(form.logoUrl)" style="width:48px;height:48px;object-fit:cover;border-radius:8px;border:1px solid var(--mm-border)" alt="Logo 预览" />
            <span class="mm-muted" style="font-size:12px">建议 1:1 高清图片，JPG/PNG/WEBP ≤ 5MB</span>
          </div>
        </el-form-item>
        <el-form-item label="Banner 地址">
          <el-input v-model="form.bannerUrl" placeholder="图片 URL（选填）" />
        </el-form-item>
        <el-form-item label="店铺公告">
          <el-input v-model="form.announcement" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
        <el-form-item label="店铺简介">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="1000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createShop">立即开店</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head-card { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; margin-bottom: 16px; }
.head-card .mm-title { margin-bottom: 6px; }
.kpi-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin-bottom: 22px; }
.kpi { background: #fff; border-radius: 16px; padding: 16px 18px; box-shadow: var(--mm-shadow-1); border: 1px solid #f1eee9; transition: all .2s; }
.kpi:hover { transform: translateY(-2px); box-shadow: var(--mm-shadow-hover); }
.kpi.main { background: linear-gradient(135deg, #ff7a45, #ff9a6b); color: #fff; border: none; }
.kpi.main .kpi-label, .kpi.main .kpi-sub { color: rgba(255,255,255,.86); }
.kpi.clickable { cursor: pointer; }
.kpi-label { font-size: 13px; color: var(--mm-text-secondary); margin-bottom: 8px; }
.kpi-value { font-size: 24px; font-weight: 800; line-height: 1.2; }
.kpi-sub { font-size: 12px; color: var(--mm-text-tertiary); margin-top: 8px; }
.warn-text { color: #f59e0b; }
.danger-text { color: #ef4444; }
.section-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; margin: 4px 0 12px; }
.sub-title { margin: 0; font-size: 16px; }
.shop-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 16px; }
.shop-card { background: #fff; border-radius: 16px; padding: 18px; box-shadow: var(--mm-shadow-1); border: 1px solid #f1eee9; transition: all .2s; }
.shop-card:hover { transform: translateY(-2px); box-shadow: var(--mm-shadow-hover); }
.shop-head { display: flex; align-items: center; gap: 12px; cursor: pointer; }
.shop-avatar-img { width: 44px; height: 44px; border-radius: 12px; object-fit: cover; flex-shrink: 0; border: 1px solid var(--mm-border); }
.shop-avatar { width: 44px; height: 44px; border-radius: 12px; background: #fff1e8; color: #ff6b35; display: flex; align-items: center; justify-content: center; font-size: 20px; font-weight: 800; flex-shrink: 0; }
.shop-info { flex: 1; min-width: 0; }
.shop-name { font-size: 16px; font-weight: 700; margin-bottom: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.shop-stats { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; margin: 14px 0; padding: 12px; background: #faf8f5; border-radius: 12px; }
.shop-stats div { display: flex; justify-content: space-between; align-items: center; font-size: 12px; color: var(--mm-text-secondary); }
.shop-stats b { font-size: 13px; color: var(--mm-text-primary); }
.shop-stats b.warn { color: #f59e0b; }
.shop-stats b.danger { color: #ef4444; }
.shop-actions { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.shop-actions button { border: 1px solid #f1eee9; background: #fff; border-radius: 10px; padding: 8px 0; font-size: 12px; color: var(--mm-text-secondary); cursor: pointer; transition: all .2s; }
.shop-actions button:hover { border-color: #ffb08f; color: #ff6b35; background: #fff8f3; }
.reject { margin-top: 12px; }
.recent-card { margin-top: 20px; padding: 18px 20px; }
.order-link { color: #ff6b35; cursor: pointer; font-weight: 600; }
@media (max-width: 900px) {
  .kpi-grid { grid-template-columns: repeat(2, 1fr); }
  .kpi:first-child { grid-column: span 2; }
  .kpi-value { font-size: 20px; }
}
@media (max-width: 640px) {
  .head-card { flex-direction: column; }
  .shop-grid { grid-template-columns: 1fr; }
  .recent-card { padding: 14px; }
}
.create-wrap { display: flex; flex-direction: column; align-items: flex-end; gap: 6px; }
.create-hint { font-size: 12px; color: var(--mm-text-secondary, #909399); max-width: 320px; text-align: right; }
</style>