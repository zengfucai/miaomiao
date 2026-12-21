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
            <el-table-column label="操作" width="150" fixed="right">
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
            <el-table-column label="操作" width="150" fixed="right">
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
            <el-divider content-position="left">轮播卡片（JSON 数组）</el-divider>
            <el-form-item label="Banner 卡片">
              <el-input v-model="home['home.banners']" type="textarea" :rows="6" placeholder='[{"title":"新人专享券","subtitle":"领券下单更优惠","link":"/coupons","color":"#ff7a45"}]' />
              <div class="hint">每个对象支持 title / subtitle / link / color；保存时会校验 JSON 合法性。</div>
            </el-form-item>
            <el-divider content-position="left">搜索与推荐</el-divider>
            <el-form-item label="热门搜索词"><el-input v-model="home['search.hot_keywords']" placeholder="多个关键词用英文逗号分隔" /></el-form-item>
            <el-form-item label="精选商品 ID"><el-input v-model="home['home.featured_spu_ids']" placeholder="SPU ID 用英文逗号分隔，留空由系统自动推荐" /></el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="savingHome" @click="saveHome">保存首页配置</el-button>
              <el-button @click="loadHome">重置</el-button>
            </el-form-item>
          </el-form>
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
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminOperationApi } from '../../api'

const tab = ref('stats')
const stats = ref({})
const coupons = ref([])
const activities = ref([])
const home = ref({})
const loading = reactive({ stats: false, coupons: false, activities: false, home: false })
const saving = ref(false)
const savingHome = ref(false)
const couponDialog = ref(false)
const activityDialog = ref(false)
const couponForm = ref({})
const activityForm = ref({})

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
  finally { loading.stats = false }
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
  try { home.value = (await adminOperationApi.homeConfig()) || {} }
  catch (e) { ElMessage.error(e.message || '加载首页配置失败') }
  finally { loading.home = false }
}
function onTab (name) { reload(name) }
function reload (name = tab.value) {
  if (name === 'stats') loadStats()
  else if (name === 'coupons') loadCoupons()
  else if (name === 'activities') loadActivities()
  else if (name === 'home') loadHome()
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
async function saveHome () {
  savingHome.value = true
  try {
    await adminOperationApi.updateHomeConfig(home.value)
    ElMessage.success('首页配置已保存并生效')
    await loadHome()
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
:deep(.el-card) { border-radius: var(--mm-radius-lg); }

@media (max-width: 768px) {
  .head .page-title { font-size: var(--mm-font-lg); }
  .stats-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .stat-card { padding: 14px; }
  .stat-card .val { font-size: 21px; }
  .stat-card .label { font-size: 12px; }
  .home-card { max-width: 100%; }
  .home-card :deep(.el-form-item) { margin-bottom: 14px; }
  .home-card :deep(.el-input-number),
  .home-card :deep(.el-date-editor.el-input) { width: 100% !important; }
}
</style>