<template>
  <div class="page">
    <div class="head page-head">
      <div>
        <h1 class="page-title">运营中心</h1>
        <p class="mm-muted">平台优惠券、营销活动、首页装修与运营数据统计</p>
      </div>
      <el-button @click="reload">刷新</el-button>
    </div>
    <el-tabs v-model="tab" @tab-change="onTab">
      <!-- 统计 -->
      <el-tab-pane label="运营统计" name="stats">
        <MmSkeleton v-if="!statsReady" type="list" :count="5" />
        <template v-else>
        <div v-loading="loading.stats" class="stats-grid">
          <div class="stat-card"><div class="label">用户总数</div><div class="val">{{ stats.userCount ?? '-' }}</div></div>
          <div class="stat-card"><div class="label">营业中店铺</div><div class="val">{{ stats.shopCount ?? '-' }}</div></div>
          <div class="stat-card"><div class="label">在售商品</div><div class="val">{{ stats.productCount ?? '-' }}</div></div>
          <div class="stat-card"><div class="label">订单总数</div><div class="val">{{ stats.orderCount ?? '-' }}</div><div class="sub">已支付 {{ stats.paidOrderCount ?? 0 }} 单</div></div>
          <div class="stat-card highlight"><div class="label">累计净 GMV</div><div class="val">¥{{ money(stats.gmv) }}</div><div class="sub">今日 ¥{{ money(stats.todayGmv) }} / {{ stats.todayOrderCount ?? 0 }} 单</div></div>
          <div class="stat-card"><div class="label">累计退款</div><div class="val">¥{{ money(stats.refundAmount) }}</div></div>
          <div class="stat-card"><div class="label">平台佣金</div><div class="val">¥{{ money(stats.commissionAmount) }}</div></div>
          <div class="stat-card"><div class="label">商品评价</div><div class="val">{{ stats.reviewCount ?? 0 }} 条</div><div class="sub">平均 {{ Number(stats.avgRating || 0).toFixed(2) }} 星</div></div>
          <div class="stat-card"><div class="label">优惠券领取</div><div class="val">{{ stats.couponClaimed ?? 0 }} 张</div><div class="sub">已核销 {{ stats.couponUsed ?? 0 }} 张</div></div>
        </div>
        <el-card shadow="never" class="top-card">
          <template #header><b>热销商品 TOP 5</b></template>
          <el-table :data="stats.topSpu || []" size="small">
            <el-table-column type="index" label="#" width="55" />
            <el-table-column prop="spuName" label="商品" min-width="200" />
            <el-table-column prop="qty" label="销量" width="100" />
            <el-table-column label="销售额" width="140"><template #default="{ row }">¥{{ money(row.amount) }}</template></el-table-column>
          </el-table>
        </el-card>
        </template>
      </el-tab-pane>

      <!-- 平台优惠券 -->
      <el-tab-pane label="平台优惠券" name="coupons">
        <div class="bar"><el-button type="primary" @click="couponDialog = true">新建平台券</el-button></div>
        <el-card shadow="never">
          <el-table :data="coupons" v-loading="loading.coupons" stripe>
            <el-table-column prop="name" label="名称" min-width="160" />
            <el-table-column label="优惠" width="130">
              <template #default="{ row }"><span class="amount">¥{{ Number(row.amount).toFixed(2) }}</span><div class="sub">满 ¥{{ Number(row.minAmount).toFixed(2) }} 可用</div></template>
            </el-table-column>
            <el-table-column label="已领 / 总量" width="130"><template #default="{ row }">{{ row.claimedCount }} / {{ row.totalCount }}</template></el-table-column>
            <el-table-column label="每人限领" width="100"><template #default="{ row }">{{ row.perUserLimit }}</template></el-table-column>
            <el-table-column label="有效期" min-width="190"><template #default="{ row }"><div class="sub">{{ fmt(row.startAt) }}</div><div class="sub">至 {{ fmt(row.endAt) }}</div></template></el-table-column>
            <el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="row.status === 'ACTIVE' ? 'success' : row.status === 'PAUSED' ? 'warning' : 'info'">{{ statusText(row.status) }}</el-tag></template></el-table-column>
            <el-table-column label="操作" width="150">
              <template #default="{ row }">
                <el-button v-if="row.status === 'ACTIVE'" link type="warning" @click="setCouponStatus(row, 'PAUSED')">暂停</el-button>
                <el-button v-if="row.status === 'PAUSED'" link type="success" @click="setCouponStatus(row, 'ACTIVE')">恢复</el-button>
                <el-button v-if="row.status !== 'ENDED'" link type="danger" @click="setCouponStatus(row, 'ENDED')">结束</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <!-- 营销活动 -->
      <el-tab-pane label="营销活动" name="activities">
        <div class="bar"><el-button type="primary" @click="openActivity">新建活动</el-button></div>
        <el-card shadow="never">
          <el-table :data="activities" v-loading="loading.activities" stripe>
            <el-table-column prop="title" label="活动标题" min-width="180" />
            <el-table-column label="类型" width="130"><template #default="{ row }">{{ activityType(row.type) }}</template></el-table-column>
            <el-table-column prop="shopName" label="参与范围" width="130" />
            <el-table-column label="活动时间" min-width="190"><template #default="{ row }"><div class="sub">{{ fmt(row.startAt) }}</div><div class="sub">至 {{ fmt(row.endAt) }}</div></template></el-table-column>
            <el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="row.status === 'ACTIVE' ? 'success' : row.status === 'PAUSED' ? 'warning' : 'info'">{{ statusText(row.status) }}</el-tag></template></el-table-column>
            <el-table-column label="操作" width="150">
              <template #default="{ row }">
                <el-button v-if="row.status === 'ACTIVE'" link type="warning" @click="setActivityStatus(row, 'PAUSED')">暂停</el-button>
                <el-button v-if="row.status === 'PAUSED'" link type="success" @click="setActivityStatus(row, 'ACTIVE')">恢复</el-button>
                <el-button v-if="row.status !== 'ENDED'" link type="danger" @click="setActivityStatus(row, 'ENDED')">结束</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <!-- 首页装修 -->
      <el-tab-pane label="首页装修" name="home">
        <el-card shadow="never" v-loading="loading.home" class="home-card">
          <el-form :model="home" label-width="130px">
            <el-divider content-position="left">主 Banner</el-divider>
            <el-form-item label="主标题"><el-input v-model="home['home.banner_title']" maxlength="60" /></el-form-item>
            <el-form-item label="副标题"><el-input v-model="home['home.banner_subtitle']" maxlength="100" /></el-form-item>
            <el-form-item label="公告"><el-input v-model="home['home.notice']" type="textarea" :rows="2" maxlength="300" /></el-form-item>
            <el-divider content-position="left">轮播卡片（可视化装修）</el-divider>
            <el-form-item label="卡片内容">
              <div class="banner-editor">
                <div v-for="(b, i) in bannerCards" :key="i" class="banner-row">
                  <el-input v-model="b.title" maxlength="30" show-word-limit placeholder="卡片标题，如：新人专享券" />
                  <el-input v-model="b.subtitle" maxlength="60" placeholder="副标题，如：领券下单更优惠" />
                  <el-select v-model="b.link" placeholder="跳转页面">
                    <el-option v-for="opt in bannerLinkOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
                  </el-select>
                  <el-color-picker v-model="b.color" />
                  <div class="banner-row-actions">
                    <el-button link :disabled="i === 0" @click="moveBanner(i, -1)">上移</el-button>
                    <el-button link :disabled="i === bannerCards.length - 1" @click="moveBanner(i, 1)">下移</el-button>
                    <el-button link type="danger" @click="removeBanner(i)">删除</el-button>
                  </div>
                </div>
                <el-button plain :disabled="bannerCards.length >= 6" @click="addBanner">+ 添加卡片（最多 6 张）</el-button>
                <div class="hint">只允许跳转站内页面，避免链接 404；不填标题的卡片不会展示。</div>
              </div>
            </el-form-item>
            <el-form-item label="实时预览">
              <div v-if="bannerCards.length" class="banner-preview">
                <div v-for="(b, i) in bannerCards" :key="'p' + i" class="banner-preview-card" :style="{ background: b.color || '#ff7a45' }">
                  <b>{{ b.title || '未填写标题' }}</b>
                  <span>{{ b.subtitle || '副标题会显示在这里' }}</span>
                </div>
              </div>
              <div v-else class="hint">还没有卡片，点击上方“添加卡片”开始装修。</div>
            </el-form-item>
            <el-divider content-position="left">搜索与推荐</el-divider>
            <el-form-item label="热门搜索词"><el-input v-model="home['search.hot_keywords']" placeholder="多个关键词用英文逗号分隔" /></el-form-item>
            <el-form-item label="精选商品 ID"><el-input v-model="home['home.featured_spu_ids']" placeholder="SPU ID 用英文逗号分隔，留空由系统自动推荐" /></el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="savingHome" @click="saveHome">保存首页配置</el-button>
              <el-button @click="loadHome">撤销未保存修改</el-button>
              <el-button link @click="openMallHome">打开前台首页预览</el-button>
            </el-form-item>
          </el-form>

          <el-divider content-position="left">版本历史</el-divider>
          <div class="version-bar">
            <span class="hint">每次保存或回滚都会生成独立快照，可先预览再回滚，最多展示最近 30 个版本。</span>
            <el-button link :loading="versionsLoading" @click="loadVersions">刷新版本</el-button>
          </div>
          <el-table v-loading="versionsLoading" :data="versions" size="small" stripe>
            <el-table-column label="版本" width="80">
              <template #default="{ row }"><b>v{{ row.versionNo }}</b></template>
            </el-table-column>
            <el-table-column prop="bannerTitle" label="主标题" min-width="180" show-overflow-tooltip />
            <el-table-column label="卡片" width="70">
              <template #default="{ row }">{{ row.bannerCount }} 张</template>
            </el-table-column>
            <el-table-column prop="summary" label="说明" min-width="130" show-overflow-tooltip />
            <el-table-column label="保存时间" width="165">
              <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="130">
              <template #default="{ row }">
                <el-button link type="primary" @click="previewVersion = row; previewDialog = true">预览</el-button>
                <el-button link type="warning" :loading="rollingBack === row.id" @click="rollbackVersion(row)">回滚</el-button>
              </template>
            </el-table-column>
            <template #empty><el-empty description="还没有版本，保存一次首页配置后自动生成" :image-size="70" /></template>
          </el-table>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <!-- 新建平台券 -->
    <el-dialog v-model="couponDialog" title="新建平台优惠券" width="560px">
      <el-form :model="couponForm" label-width="110px">
        <el-form-item label="券名称" required><el-input v-model="couponForm.name" maxlength="80" placeholder="例如：全场满100减15" /></el-form-item>
        <el-form-item label="优惠金额" required><el-input-number v-model="couponForm.amount" :min="1" :max="100000" :precision="2" :step="5" /></el-form-item>
        <el-form-item label="使用门槛" required><el-input-number v-model="couponForm.minAmount" :min="0" :max="1000000" :precision="2" :step="10" /></el-form-item>
        <el-form-item label="发放总量"><el-input-number v-model="couponForm.totalCount" :min="1" :max="1000000" :step="10" /></el-form-item>
        <el-form-item label="每人限领"><el-input-number v-model="couponForm.perUserLimit" :min="1" :max="100" /></el-form-item>
        <el-form-item label="开始时间"><el-date-picker v-model="couponForm.startAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" /></el-form-item>
        <el-form-item label="结束时间"><el-date-picker v-model="couponForm.endAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" /></el-form-item>
        <el-form-item label="说明"><el-input v-model="couponForm.description" maxlength="255" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="couponDialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitCoupon">创建</el-button></template>
    </el-dialog>

    <!-- 新建活动 -->
    <el-dialog v-model="activityDialog" title="新建营销活动" width="560px">
      <el-form :model="activityForm" label-width="110px">
        <el-form-item label="活动标题" required><el-input v-model="activityForm.title" maxlength="100" /></el-form-item>
        <el-form-item label="活动类型" required>
          <el-select v-model="activityForm.type" style="width: 100%">
            <el-option label="满减活动" value="FULL_REDUCTION" />
            <el-option label="折扣活动" value="DISCOUNT" />
            <el-option label="新人专享" value="NEW_USER" />
          </el-select>
        </el-form-item>
        <el-form-item label="规则说明"><el-input v-model="activityForm.ruleText" type="textarea" :rows="3" placeholder='例如：{"threshold":100,"reduce":15}' /></el-form-item>
        <el-form-item label="开始时间"><el-date-picker v-model="activityForm.startAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" /></el-form-item>
        <el-form-item label="结束时间"><el-date-picker v-model="activityForm.endAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="activityDialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitActivity">创建</el-button></template>
    </el-dialog>

    <!-- 装修版本预览 -->
    <el-dialog v-model="previewDialog" :title="`预览 v${previewVersion?.versionNo || ''}`" width="720px">
      <div v-if="previewVersion" class="version-preview">
        <div class="vp-note">这是历史快照，不会改动当前线上配置；确定回滚后才会生效。</div>
        <div class="vp-hero">
          <h3>{{ previewVersion.snapshot?.['home.banner_title'] || '未填写主标题' }}</h3>
          <p>{{ previewVersion.snapshot?.['home.banner_subtitle'] || '未填写副标题' }}</p>
          <div v-if="previewBanners.length" class="vp-cards">
            <div v-for="(b, i) in previewBanners" :key="i" class="vp-card" :style="{ borderColor: b.color || '#ff7a45' }">
              <b>{{ b.title }}</b>
              <span>{{ b.subtitle }}</span>
            </div>
          </div>
          <div v-else class="vp-empty">该版本没有 Banner 卡片</div>
        </div>
        <div class="vp-meta">
          <div><span>公告</span><b>{{ previewVersion.snapshot?.['home.notice'] || '无' }}</b></div>
          <div><span>热门搜索</span><b>{{ previewVersion.snapshot?.['search.hot_keywords'] || '自动推荐' }}</b></div>
          <div><span>精选商品 ID</span><b>{{ previewVersion.snapshot?.['home.featured_spu_ids'] || '自动推荐' }}</b></div>
          <div><span>保存时间</span><b>{{ fmt(previewVersion.createdAt) }}</b></div>
        </div>
      </div>
      <template #footer>
        <el-button @click="previewDialog = false">关闭</el-button>
        <el-button type="warning" :loading="rollingBack === previewVersion?.id" @click="rollbackVersion(previewVersion)">回滚到此版本</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminOperationApi } from '../../api'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const tab = ref('stats')
const stats = ref({})
const statsReady = ref(false)
const coupons = ref([])
const activities = ref([])
const home = ref({})
const bannerCards = ref([])
const bannerLinkOptions = [
  { label: '首页', value: '/' },
  { label: '全部商品', value: '/products' },
  { label: '热销好物', value: '/products?sort=sales' },
  { label: '新品尝鲜', value: '/products?sort=new' },
  { label: '领券中心', value: '/coupons' },
  { label: '喵币钱包', value: '/wallet' },
  { label: '我的订单', value: '/orders' },
  { label: '售后服务', value: '/aftersales' },
  { label: '我的喵喵', value: '/account' }
]
const loading = reactive({ stats: false, coupons: false, activities: false, home: false })
const saving = ref(false)
const savingHome = ref(false)
const couponDialog = ref(false)
const activityDialog = ref(false)
const previewDialog = ref(false)
const previewVersion = ref(null)
const versions = ref([])
const versionsLoading = ref(false)
const rollingBack = ref(null)
const couponForm = ref({})
const activityForm = ref({})

const previewBanners = computed(() => {
  try {
    const list = JSON.parse(previewVersion.value?.snapshot?.['home.banners'] || '[]')
    return Array.isArray(list) ? list.slice(0, 6) : []
  } catch (e) { return [] }
})

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '-' }
function money (v) { return Number(v || 0).toFixed(2) }
function statusText (s) { return s === 'ACTIVE' ? '进行中' : s === 'PAUSED' ? '已暂停' : '已结束' }
function activityType (t) { return { FULL_REDUCTION: '满减', DISCOUNT: '折扣', NEW_USER: '新人专享' }[t] || t }
function pad (n) { return String(n).padStart(2, '0') }
function defStart () { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} 00:00:00` }
function defEnd (days = 30) { const d = new Date(Date.now() + days * 86400000); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} 23:59:59` }

async function loadStats () {
  loading.stats = true
  try { stats.value = (await adminOperationApi.stats()) || {} }
  catch (e) { ElMessage.error(e.message || '加载统计失败') }
  finally { loading.stats = false; statsReady.value = true }
}
async function loadCoupons () {
  loading.coupons = true
  try { coupons.value = (await adminOperationApi.coupons()) || [] }
  catch (e) { ElMessage.error(e.message || '加载优惠券失败') }
  finally { loading.coupons = false }
}
async function loadActivities () {
  loading.activities = true
  try { activities.value = (await adminOperationApi.activities()) || [] }
  catch (e) { ElMessage.error(e.message || '加载活动失败') }
  finally { loading.activities = false }
}
async function loadHome () {
  loading.home = true
  try {
    home.value = (await adminOperationApi.homeConfig()) || {}
    const parsed = JSON.parse(home.value['home.banners'] || '[]')
    bannerCards.value = Array.isArray(parsed) ? parsed.map((b) => ({
      title: b.title || '',
      subtitle: b.subtitle || '',
      link: bannerLinkOptions.some((o) => o.value === b.link) ? b.link : '/products',
      color: /^#[0-9a-fA-F]{6}$/.test(b.color || '') ? b.color : '#ff7a45'
    })) : []
  } catch (e) {
    bannerCards.value = []
    ElMessage.error(e.message || '加载首页配置失败')
  } finally { loading.home = false }
}
async function loadVersions () {
  versionsLoading.value = true
  try {
    versions.value = (await adminOperationApi.homeVersions()) || []
  } catch (e) {
    versions.value = []
    ElMessage.error(e.message || '加载装修版本失败')
  } finally { versionsLoading.value = false }
}
function openMallHome () {
  window.open('/', '_blank', 'noopener')
}
async function rollbackVersion (row) {
  if (!row?.id) return
  try {
    await ElMessageBox.confirm(
      `确定回滚到 v${row.versionNo}（${fmt(row.createdAt)}）吗？回滚后会立即覆盖线上首页配置，并生成一个新版本。`,
      '回滚装修版本',
      { type: 'warning', confirmButtonText: '确认回滚', cancelButtonText: '取消' }
    )
    rollingBack.value = row.id
    await adminOperationApi.rollbackHomeVersion(row.id)
    ElMessage.success(`已回滚到 v${row.versionNo}`)
    previewDialog.value = false
    await loadHome()
    await loadVersions()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '回滚失败')
  } finally { rollingBack.value = null }
}
function onTab (name) { reload(name) }
function reload (name = tab.value) {
  if (name === 'stats') loadStats()
  else if (name === 'coupons') loadCoupons()
  else if (name === 'activities') loadActivities()
  else if (name === 'home') { loadHome(); loadVersions() }
}

async function submitCoupon () {
  const f = couponForm.value
  if (!f.name?.trim()) return ElMessage.warning('请填写券名称')
  if (!f.endAt || f.endAt <= f.startAt) return ElMessage.warning('结束时间必须晚于开始时间')
  saving.value = true
  try {
    await adminOperationApi.createCoupon(f)
    ElMessage.success('平台券创建成功')
    couponDialog.value = false
    await loadCoupons()
  } catch (e) { ElMessage.error(e.message || '创建失败') }
  finally { saving.value = false }
}
async function setCouponStatus (row, status) {
  const label = status === 'PAUSED' ? '暂停' : status === 'ACTIVE' ? '恢复' : '结束'
  try {
    await ElMessageBox.confirm(`确定${label}优惠券「${row.name}」吗？`, '提示', { type: 'warning' })
    await adminOperationApi.couponStatus(row.id, status)
    ElMessage.success(`${label}成功`)
    await loadCoupons()
  } catch (e) { if (e !== 'cancel') ElMessage.error(e.message || `${label}失败`) }
}
function openActivity () {
  activityForm.value = { title: '', type: 'FULL_REDUCTION', ruleText: '{}', startAt: defStart(), endAt: defEnd(7) }
  activityDialog.value = true
}
async function submitActivity () {
  const f = activityForm.value
  if (!f.title?.trim()) return ElMessage.warning('请填写活动标题')
  if (!f.endAt || f.endAt <= f.startAt) return ElMessage.warning('结束时间必须晚于开始时间')
  let rule
  try { rule = JSON.parse(f.ruleText || '{}') } catch { return ElMessage.warning('规则必须是合法 JSON') }
  saving.value = true
  try {
    await adminOperationApi.createActivity({ title: f.title, type: f.type, rule, startAt: f.startAt, endAt: f.endAt })
    ElMessage.success('活动创建成功')
    activityDialog.value = false
    await loadActivities()
  } catch (e) { ElMessage.error(e.message || '创建失败') }
  finally { saving.value = false }
}
async function setActivityStatus (row, status) {
  const label = status === 'PAUSED' ? '暂停' : status === 'ACTIVE' ? '恢复' : '结束'
  try {
    await ElMessageBox.confirm(`确定${label}活动「${row.title}」吗？`, '提示', { type: 'warning' })
    await adminOperationApi.activityStatus(row.id, status)
    ElMessage.success(`${label}成功`)
    await loadActivities()
  } catch (e) { if (e !== 'cancel') ElMessage.error(e.message || `${label}失败`) }
}
function addBanner () {
  if (bannerCards.value.length >= 6) return
  bannerCards.value.push({ title: '', subtitle: '', link: '/products', color: '#ff7a45' })
}
function removeBanner (index) { bannerCards.value.splice(index, 1) }
function moveBanner (index, delta) {
  const target = index + delta
  if (target < 0 || target >= bannerCards.value.length) return
  const [item] = bannerCards.value.splice(index, 1)
  bannerCards.value.splice(target, 0, item)
}

async function saveHome () {
  const invalid = bannerCards.value.find((b) => b.title.trim() && !bannerLinkOptions.some((o) => o.value === b.link))
  if (invalid) return ElMessage.warning('存在不合法的跳转链接，请重新选择')
  home.value['home.banners'] = JSON.stringify(bannerCards.value.filter((b) => b.title.trim()).map((b) => ({
    title: b.title.trim(), subtitle: b.subtitle.trim(), link: b.link, color: b.color
  })))
  savingHome.value = true
  try {
    await adminOperationApi.updateHomeConfig(home.value)
    ElMessage.success('首页配置已保存并生效')
    await loadHome()
    await loadVersions()
  } catch (e) { ElMessage.error(e.message || '保存失败') }
  finally { savingHome.value = false }
}

onMounted(() => {
  couponForm.value = { name: '', amount: 10, minAmount: 100, totalCount: 500, perUserLimit: 1, startAt: defStart(), endAt: defEnd(), description: '' }
  loadStats()
})
</script>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 16px; }
.head .page-title { margin: 0 0 6px; }
.head p { margin: 0; }
.stats-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 14px; margin-bottom: 16px; }
.stat-card { background: var(--mm-bg-card); border-radius: var(--mm-radius-lg); padding: 18px 20px; box-shadow: var(--mm-shadow-1); border: 1px solid transparent; transition: box-shadow var(--mm-transition), transform var(--mm-transition); }
.stat-card:hover { box-shadow: var(--mm-shadow-hover); transform: translateY(-2px); }
.stat-card.highlight { background: linear-gradient(135deg, var(--mm-color-primary-softer), var(--mm-color-primary-soft)); border-color: var(--mm-primary-7); }
.stat-card .label { font-size: 13px; color: var(--mm-text-2); }
.stat-card .val { font-size: 26px; font-weight: 700; color: var(--mm-text-1); margin-top: 8px; }
.stat-card.highlight .val { color: var(--mm-color-primary); }
.stat-card .sub { font-size: 12px; color: var(--mm-text-3); margin-top: 6px; }
.top-card { border-radius: var(--mm-radius-lg); }
.bar { margin-bottom: 12px; }
.amount { font-size: 18px; font-weight: 700; color: var(--mm-color-price); }
.sub { font-size: 12px; color: var(--mm-text-3); margin-top: 2px; }
.hint { font-size: 12px; color: var(--mm-text-3); margin-top: 4px; }
.home-card { max-width: 920px; }
.banner-editor { width: 100%; display: flex; flex-direction: column; gap: 10px; }
.banner-row { display: grid; grid-template-columns: 1.1fr 1.4fr 150px 44px; gap: 8px; align-items: center; padding: 10px; border: 1px solid var(--mm-border); border-radius: var(--mm-radius-md); }
.banner-row-actions { grid-column: 1 / -1; display: flex; justify-content: flex-end; }
.banner-preview { display: flex; gap: 10px; flex-wrap: wrap; width: 100%; }
.banner-preview-card { min-width: 170px; max-width: 240px; color: #fff; border-radius: var(--mm-radius-md); padding: 14px 16px; display: flex; flex-direction: column; gap: 6px; }
.banner-preview-card span { font-size: 12px; opacity: .9; }
.version-bar { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 8px; }
.version-preview { display: flex; flex-direction: column; gap: 12px; }
.vp-note { font-size: 12px; color: var(--mm-text-3); background: var(--mm-bg-muted); border-radius: 8px; padding: 8px 10px; }
.vp-hero { background: linear-gradient(135deg, #fff5ef, #fff); border: 1px solid var(--mm-border); border-radius: 12px; padding: 18px; }
.vp-hero h3 { margin: 0 0 6px; font-size: 22px; }
.vp-hero p { margin: 0; color: var(--mm-text-2); font-size: 13px; }
.vp-cards { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 12px; }
.vp-card { min-width: 140px; max-width: 190px; border: 1.5px solid; border-radius: 10px; padding: 10px 12px; display: flex; flex-direction: column; gap: 4px; background: rgba(255,255,255,.85); }
.vp-card b { font-size: 13px; }
.vp-card span { font-size: 12px; color: var(--mm-text-2); }
.vp-empty { margin-top: 10px; font-size: 12px; color: var(--mm-text-3); }
.vp-meta { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px; }
.vp-meta div { border: 1px solid var(--mm-border); border-radius: 8px; padding: 8px 10px; display: flex; flex-direction: column; gap: 3px; }
.vp-meta span { font-size: 12px; color: var(--mm-text-3); }
.vp-meta b { font-size: 13px; font-weight: 500; word-break: break-all; }
:deep(.el-card) { border-radius: var(--mm-radius-lg); }

@media (max-width: 768px) {
  .head .page-title { font-size: var(--mm-font-lg); }
  .stats-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .stat-card { padding: 14px; }
  .stat-card .val { font-size: 21px; }
  .stat-card .label { font-size: 12px; }
  .home-card { max-width: 100%; }
  .banner-row { grid-template-columns: 1fr 1fr; }
  .banner-row-actions { justify-content: flex-start; }
  .home-card :deep(.el-form-item) { margin-bottom: 14px; }
  .home-card :deep(.el-input-number),
  .home-card :deep(.el-date-editor.el-input) { width: 100% !important; }
}
</style>