<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { Wallet, List, Bell, Star, ChatDotRound, Ticket, Location, Tools } from '@element-plus/icons-vue'
import { userApi, walletApi, operationApi, authApi, shopApi } from '../../api'
import { useUserStore } from '../../stores/user'
import { useCartStore } from '../../stores/cart'
import { roleLabel, formatTime } from '../../utils/format'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const router = useRouter()
const store = useUserStore()
const cartStore = useCartStore()
const profileRef = ref()
const pwdRef = ref()
const savingProfile = ref(false)
const savingPwd = ref(false)
const profileLoading = ref(true)
const settings = reactive({ orderEnabled: true, promoEnabled: true, systemEnabled: true })
const savingSettings = ref(false)
const sessions = ref([])
const loginRecords = ref([])
const invitations = ref([])
const inviteProcessing = ref(0)
const cancelPwd = ref('')
const cancelling = ref(false)
const clearLocalOnLogout = ref(true)

const couponEnabled = ref(false)
const walletLoading = ref(true)
const walletError = ref(false)
const walletBalance = ref(0)

async function loadWallet () {
  walletLoading.value = true
  walletError.value = false
  try {
    const ov = await walletApi.overview()
    walletBalance.value = Number(ov?.balance || 0)
  } catch (e) {
    walletError.value = true
  } finally {
    walletLoading.value = false
  }
}

const quickLinks = computed(() => [
  { label: '我的钱包', desc: '喵币余额、充值与流水', icon: Wallet, to: '/wallet' },
  { label: '我的订单', desc: '查看订单与售后', icon: List, to: '/orders' },
  { label: '平台客服', desc: '账号、订单、退款问题咨询', icon: ChatDotRound, to: '/chat?platform=1' },
  { label: '消息通知', desc: '交易与系统提醒', icon: Bell, to: '/notifications' },
  { label: '收藏与足迹', desc: '收藏夹与最近浏览', icon: Star, to: '/favorites' },
  { label: '在线聊天', desc: '联系商家沟通', icon: ChatDotRound, to: '/chat' },
  ...(couponEnabled.value ? [{ label: '优惠券', desc: '领取与查看优惠', icon: Ticket, to: '/coupons' }] : []),
  { label: '收货地址', desc: '管理常用地址', icon: Location, to: '/addresses' },
  { label: '售后记录', desc: '退款退货进度', icon: Tools, to: '/aftersales' }
])

const profile = reactive({ nickname: '', phone: '', email: '' })
const pwd = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).{8,32}$/, message: '8-32位且同时包含字母和数字', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (r, v, cb) => (v !== pwd.newPassword ? cb(new Error('两次输入的密码不一致')) : cb()),
      trigger: 'blur'
    }
  ]
}

function goAdminPortal () { window.location.assign('/admin') }

async function saveProfile () {
  const nick = String(profile.nickname || '').trim()
  if (!nick) { ElMessage.warning('请填写昵称'); return }
  if (nick.length > 20) { ElMessage.warning('昵称不能超过 20 个字'); return }
  profile.nickname = nick
  savingProfile.value = true
  try {
    await userApi.updateProfile(profile)
    ElMessage.success('资料已更新')
    await store.fetchMe(true)
    window.dispatchEvent(new Event('mm:profile-updated'))
  } catch (e) {
    ElMessage.error(e?.message || '保存失败，请稍后再试')
  } finally {
    savingProfile.value = false
  }
}

async function savePassword () {
  try {
    await pwdRef.value.validate()
  } catch (e) {
    return
  }
  savingPwd.value = true
  try {
    await userApi.changePassword({ oldPassword: pwd.oldPassword, newPassword: pwd.newPassword })
    ElMessage.success('密码修改成功，请重新登录')
    await store.logout()
    location.href = '/login'
  } catch (e) {
    ElMessage.error(e?.message || '修改失败，请稍后再试')
  } finally {
    savingPwd.value = false
  }
}

async function handleLogout () {
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  } catch (e) {
    return
  }
  await store.logout()
  if (clearLocalOnLogout.value) cartStore.clearLocal()
  localStorage.setItem('mm.clearOnLogout', clearLocalOnLogout.value ? '1' : '0')
  ElMessage.success('已退出登录')
  router.push('/login')
}


async function loadExtras () {
  userApi.notificationSettings().then((d) => Object.assign(settings, d || {})).catch(() => {})
  authApi.sessions().then((d) => { sessions.value = Array.isArray(d) ? d : [] }).catch(() => {})
  authApi.loginRecords().then((d) => { loginRecords.value = Array.isArray(d) ? d : [] }).catch(() => {})
  shopApi.myInvitations().then((d) => { invitations.value = Array.isArray(d) ? d : [] }).catch(() => {})
}
async function saveSettings () {
  savingSettings.value = true
  try {
    const d = await userApi.saveNotificationSettings({ ...settings })
    Object.assign(settings, d || {})
    ElMessage.success('通知设置已保存')
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  } finally {
    savingSettings.value = false
  }
}
async function kickDevice (row) {
  try {
    await ElMessageBox.confirm('确定将该设备下线吗？该设备需重新登录。', '下线设备', { type: 'warning' })
  } catch (e) { return }
  await authApi.kickSession(row.sid)
  ElMessage.success('设备已下线')
  if (row.current) { store.clear(); router.replace('/login') } else { loadExtras() }
}
async function kickOthers () {
  try {
    await ElMessageBox.confirm('确定下线除当前设备外的所有设备吗？', '下线其他设备', { type: 'warning' })
  } catch (e) { return }
  await authApi.kickOthers()
  ElMessage.success('其他设备已下线')
  loadExtras()
}
function inviteExpiryText (inv) {
  if (inv.status === 'EXPIRED') return '邀请已过期'
  if (inv.status === 'REJECTED') return '已拒绝'
  const seconds = Number(inv.expiresInSeconds)
  if (Number.isFinite(seconds)) {
    const days = Math.ceil(seconds / 86400)
    return days > 0 ? `还剩 ${days} 天确认` : '今天到期'
  }
  if (!inv.expiresAt) return ''
  const days = Math.ceil((new Date(inv.expiresAt).getTime() - Date.now()) / 86400000)
  if (!Number.isFinite(days)) return ''
  return days > 0 ? `还剩 ${days} 天确认` : '今天到期'
}
async function acceptInvite (row) {
  if (inviteProcessing.value) return
  inviteProcessing.value = row.id
  try {
    await shopApi.acceptInvitation(row.id)
    await store.fetchShops()
    invitations.value = await shopApi.myInvitations()
    ElMessage.success('已接受邀请，可在商家中心切换该店铺')
  } catch (e) {
    ElMessage.error(e?.message || '接受邀请失败，请稍后重试')
  } finally {
    inviteProcessing.value = 0
  }
}
async function rejectInvite (row) {
  if (inviteProcessing.value) return
  inviteProcessing.value = row.id
  try {
    await shopApi.rejectInvitation(row.id)
    invitations.value = await shopApi.myInvitations()
    ElMessage.success('已拒绝邀请')
  } catch (e) {
    ElMessage.error(e?.message || '拒绝邀请失败，请稍后重试')
  } finally {
    inviteProcessing.value = 0
  }
}
async function cancelAccount () {
  if (!cancelPwd.value) { ElMessage.warning('请输入登录密码确认注销'); return }
  try {
    await ElMessageBox.confirm('注销后账号将无法登录，且不可自助恢复。钱包余额需为 0 且无未完成订单。确定继续吗？', '注销账号', { type: 'error' })
  } catch (e) { return }
  cancelling.value = true
  try {
    await userApi.cancelAccount(cancelPwd.value)
    store.clear()
    cartStore.clearLocal()
    ElMessage.success('账号已注销')
    router.replace('/login')
  } catch (e) {
    ElMessage.error(e?.message || '注销失败')
  } finally {
    cancelling.value = false
  }
}
onMounted(async () => {
  clearLocalOnLogout.value = localStorage.getItem('mm.clearOnLogout') !== '0'
  loadExtras()

  loadWallet()
  operationApi.availableCoupons().then((c) => { couponEnabled.value = Array.isArray(c) && c.length > 0 }).catch(() => {})
  try {
    await store.fetchMe(true)
    if (store.user) {
      profile.nickname = store.user.nickname || ''
      profile.phone = store.user.phone || ''
      profile.email = store.user.email || ''
    }
  } finally {
    profileLoading.value = false
  }
})
</script>

<template>
  <div class="mm-page account-page">
    <div class="account-grid">
      <!-- 用户信息卡 -->
      <div class="user-card">
        <div class="avatar">{{ (store.user?.nickname || store.user?.username || '喵').slice(0, 1) }}</div>
        <div class="uname">{{ store.user?.nickname || store.user?.username }}</div>
        <div class="username">@{{ store.user?.username }}</div>
        <div class="username">绑定手机：{{ store.user?.phoneMasked || '未绑定' }}</div>
        <div class="tags" v-if="store.roles?.length">
          <el-tag v-for="r in store.roles" :key="r" size="small" effect="plain">{{ roleLabel(r) }}</el-tag>
        </div>
        <div class="wallet-box">
          <div class="wb-main">
            <span class="wb-label">喵币余额（1 喵币 = 1 元）</span>
            <b v-if="!walletLoading && !walletError" class="wb-num">{{ walletBalance.toFixed(2) }} 喵币</b>
            <span v-else-if="walletLoading" class="wb-muted">余额加载中...</span>
            <button v-else type="button" class="wb-retry" @click="loadWallet">余额获取失败，点击重试</button>
          </div>
          <div class="wb-actions">
            <MmButton type="primary" size="sm" @click="router.push('/wallet/recharge')">充值</MmButton>
            <MmButton size="sm" @click="router.push('/wallet')">明细</MmButton>
          </div>
        </div>
        <div class="reg-time">注册时间：{{ formatTime(store.user?.createdAt) }}</div>
        <div class="user-actions">
          <MmButton v-if="store.isMerchant" block @click="router.push('/merchant/shops')">进入商家工作台</MmButton>
          <MmButton v-if="store.isPlatformUser" block @click="goAdminPortal">进入平台后台</MmButton>
          <MmButton v-if="!store.isMerchant && !store.isPlatformUser" block @click="router.push('/merchant/apply')">商家入驻</MmButton>
          <el-checkbox v-model="clearLocalOnLogout" style="margin: 6px 0">退出时清除本机登录记录</el-checkbox>
          <MmButton type="default" block @click="handleLogout">退出登录</MmButton>
        </div>
      </div>

      <div class="account-main">
        <!-- 我的服务 -->
        <div class="block-card">
          <h2 class="block-title">我的服务</h2>
          <div class="quick-links">
            <router-link v-for="link in quickLinks" :key="link.to" :to="link.to" class="quick-link">
              <span class="ql-icon" aria-hidden="true"><el-icon><component :is="link.icon" /></el-icon></span>
              <span class="ql-text">
                <b>{{ link.label }}</b>
                <small>{{ link.desc }}</small>
              </span>
              <span class="ql-arrow" aria-hidden="true">›</span>
            </router-link>
          </div>
        </div>

        <MmSkeleton v-if="profileLoading" type="list" :count="3" />

        <!-- 个人资料 -->
        <div v-else class="block-card">
          <h2 class="block-title">个人资料</h2>
          <el-form :model="profile" label-width="80px" class="narrow-form">
            <el-form-item label="昵称">
              <el-input v-model="profile.nickname" maxlength="50" />
            </el-form-item>
            <el-form-item label="手机号">
              <el-input v-model="profile.phone" maxlength="11" />
            </el-form-item>
            <el-form-item label="邮箱">
              <el-input v-model="profile.email" />
            </el-form-item>
            <el-form-item class="sticky-save">
              <MmButton type="primary" :loading="savingProfile" @click="saveProfile">
                {{ savingProfile ? '保存中...' : '保存资料' }}
              </MmButton>
            </el-form-item>
          </el-form>
        </div>

        <!-- 店铺邀请 -->
        <div v-if="invitations.length" class="block-card">
          <h2 class="block-title">店铺邀请</h2>
          <div v-for="inv in invitations" :key="inv.id" class="inv-row">
            <div>
              <b>{{ inv.shopName || ('店铺 #' + inv.shopId) }}</b>
              <div class="mm-muted">邀请你担任：{{ inv.roleNames || inv.roleName }} · 邀请时间 {{ formatTime(inv.invitedAt || inv.createdAt) }}<span v-if="inv.status === 'INVITED'"> · {{ inviteExpiryText(inv) }}</span></div>
            </div>
            <div class="inv-actions">
              <template v-if="inv.status === 'INVITED'">
                <el-button type="primary" size="small" :loading="inviteProcessing === inv.id" :disabled="!!inviteProcessing && inviteProcessing !== inv.id" @click="acceptInvite(inv)">接受邀请</el-button>
                <el-button size="small" :disabled="!!inviteProcessing" @click="rejectInvite(inv)">拒绝</el-button>
              </template>
              <el-tag v-else-if="inv.status === 'REJECTED'" type="danger" size="small">已拒绝</el-tag>
              <el-tag v-else type="info" size="small">已过期（7 天未确认）</el-tag>
            </div>
          </div>
        </div>

        <!-- 通知设置 -->
        <div class="block-card">
          <h2 class="block-title">消息通知设置</h2>
          <div class="setting-row"><div><b>订单与售后通知</b><div class="mm-muted">发货、签收、退款等交易消息</div></div><el-switch v-model="settings.orderEnabled" @change="saveSettings" /></div>
          <div class="setting-row"><div><b>活动与优惠通知</b><div class="mm-muted">促销活动、优惠券到期提醒</div></div><el-switch v-model="settings.promoEnabled" @change="saveSettings" /></div>
          <div class="setting-row"><div><b>系统公告</b><div class="mm-muted">平台服务与安全提醒</div></div><el-switch v-model="settings.systemEnabled" @change="saveSettings" /></div>
        </div>

        <!-- 设备管理与登录记录 -->
        <div class="block-card">
          <h2 class="block-title">设备管理</h2>
          <div class="mm-muted" style="margin-bottom: 10px">发现陌生设备登录时，可立即将其下线。设备记录保留近 30 天。</div>
          <el-button size="small" @click="kickOthers">下线其他所有设备</el-button>
          <div v-for="d in sessions" :key="d.sid" class="device-row">
            <div>
              <b>{{ d.device || '未知设备' }} <el-tag v-if="d.current" size="small" type="success">当前设备</el-tag></b>
              <div class="mm-muted">IP：{{ d.ip || '-' }} · 登录时间：{{ formatTime(d.loginAt) }}</div>
            </div>
            <el-button v-if="!d.current" size="small" link type="danger" @click="kickDevice(d)">下线</el-button>
          </div>
          <el-divider content-position="left">最近登录记录</el-divider>
          <div v-for="r in loginRecords.slice(0, 8)" :key="r.id" class="device-row">
            <div>
              <b>{{ r.success ? '登录成功' : '登录失败' }}</b>
              <div class="mm-muted">{{ r.ip || '-' }} · {{ formatTime(r.createdAt) }} {{ r.failReason ? '· ' + r.failReason : '' }}</div>
            </div>
          </div>
        </div>

        <!-- 账号注销 -->
        <div class="block-card">
          <h2 class="block-title">账号注销</h2>
          <div class="mm-muted" style="margin-bottom: 10px">注销前请确认钱包余额为 0、无未完成订单，且账号未入驻商家。注销后不可自助恢复。</div>
          <div style="display: flex; gap: 10px; flex-wrap: wrap">
            <el-input v-model="cancelPwd" type="password" show-password placeholder="输入登录密码确认注销" style="max-width: 280px" />
            <el-button type="danger" :loading="cancelling" @click="cancelAccount">永久注销账号</el-button>
          </div>
        </div>

        <!-- 修改密码 -->
        <div class="block-card">
          <h2 class="block-title">修改密码</h2>
          <el-form ref="pwdRef" :model="pwd" :rules="pwdRules" label-width="90px" class="narrow-form">
            <el-form-item label="原密码" prop="oldPassword">
              <el-input v-model="pwd.oldPassword" type="password" show-password />
            </el-form-item>
            <el-form-item label="新密码" prop="newPassword">
              <el-input v-model="pwd.newPassword" type="password" show-password />
            </el-form-item>
            <el-form-item label="确认新密码" prop="confirmPassword">
              <el-input v-model="pwd.confirmPassword" type="password" show-password />
            </el-form-item>
            <el-form-item>
              <MmButton type="plain" :loading="savingPwd" @click="savePassword">
                {{ savingPwd ? '提交中...' : '修改密码' }}
              </MmButton>
            </el-form-item>
          </el-form>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.inv-row, .device-row, .setting-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 10px 0; border-bottom: 1px dashed #eee; }
.setting-row:last-child, .device-row:last-child, .inv-row:last-child { border-bottom: none; }
.inv-actions { display: flex; gap: 8px; flex-shrink: 0; }

.account-page {
  padding-top: var(--mm-space-4);
}

.account-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: var(--mm-space-4);
  align-items: start;
}

/* 用户信息卡 */
.user-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-5) var(--mm-space-4);
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: var(--mm-space-2);
}

.avatar {
  width: 72px;
  height: 72px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-gradient-primary);
  box-shadow: 0 6px 16px rgba(var(--mm-color-primary-rgb), 0.28);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xl);
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: var(--mm-space-1);
}

.uname {
  font-size: var(--mm-font-md);
  font-weight: 700;
  color: var(--mm-text-1);
}

.username {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.tags {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: var(--mm-space-1);
}

.reg-time {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.wallet-box {
  width: 100%;
  margin-top: var(--mm-space-2);
  padding: var(--mm-space-3);
  border-radius: var(--mm-radius-md);
  background: var(--mm-color-primary-softer);
  border: 1px solid var(--mm-color-primary-soft);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--mm-space-2);
}

.wb-main {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--mm-space-1);
}

.wb-label {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.wb-num {
  font-size: var(--mm-font-lg);
  color: var(--mm-color-price);
  font-weight: 800;
}

.wb-muted {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.wb-retry {
  border: none;
  background: transparent;
  color: var(--mm-color-primary);
  font-size: var(--mm-font-xs);
  cursor: pointer;
  padding: var(--mm-space-1) 0;
}

.wb-actions {
  display: flex;
  gap: var(--mm-space-2);
  width: 100%;
}

.wb-actions > :deep(.mm-btn) {
  flex: 1;
}

.user-actions {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
  margin-top: var(--mm-space-3);
}

/* 主内容 */
.account-main {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-4);
  min-width: 0;
}

.block-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
}

.block-title {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin: 0 0 var(--mm-space-4);
  font-size: var(--mm-font-md);
  font-weight: 800;
  color: var(--mm-text-1);
}

.block-title::before {
  content: '';
  width: 4px;
  height: 15px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
  flex-shrink: 0;
}

/* 快捷入口 */
.quick-links {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--mm-space-2);
}

.quick-link {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  padding: var(--mm-space-3);
  border: 1px solid transparent;
  border-radius: var(--mm-radius-md);
  background: var(--mm-bg-subtle);
  min-height: var(--mm-control-h);
  transition: border-color var(--mm-transition), background-color var(--mm-transition), transform var(--mm-transition);
  }

.quick-link:hover {
  border-color: var(--mm-primary-7);
  background: var(--mm-color-primary-softer);
  transform: translateY(-1px);
}

.ql-icon {
  width: 36px;
  height: 36px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-color-primary-soft);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  flex-shrink: 0;
}

.ql-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ql-text b {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
}

.ql-text small {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ql-arrow {
  color: var(--mm-text-3);
  font-size: var(--mm-font-md);
  flex-shrink: 0;
}

.narrow-form {
  max-width: 480px;
}

@media (min-width: 768px) {
  .account-grid {
    grid-template-columns: 280px minmax(0, 1fr);
    gap: var(--mm-space-4);
  }

  .user-card {
    position: sticky;
    top: calc(var(--mm-header-h) + var(--mm-space-4));
  }

  .block-card {
    padding: var(--mm-space-5);
  }

  .quick-links {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 767px) {
  .account-page {
    padding-top: var(--mm-space-3);
  }

  .account-grid {
    gap: var(--mm-space-3);
  }

  /* 手淘风格：橙色渐变个人头部 */
  .user-card {
    position: relative;
    overflow: hidden;
    align-items: flex-start;
    text-align: left;
    gap: 6px;
    padding: 22px 16px 16px;
    background: var(--mm-gradient-primary);
    color: var(--mm-text-inverse);
    box-shadow: 0 10px 24px rgba(var(--mm-color-primary-rgb), 0.22);
  }

  .user-card::before,
  .user-card::after {
    content: '';
    position: absolute;
    border-radius: var(--mm-radius-circle);
    background: rgba(255, 255, 255, 0.12);
    pointer-events: none;
  }

  .user-card::before {
    width: 190px;
    height: 190px;
    right: -70px;
    top: -95px;
  }

  .user-card::after {
    width: 120px;
    height: 120px;
    left: -45px;
    bottom: -55px;
  }

  .user-card > * {
    position: relative;
    z-index: 1;
  }

  .avatar {
    width: 60px;
    height: 60px;
    font-size: 22px;
    background: rgba(255, 255, 255, 0.24);
    border: 2px solid rgba(255, 255, 255, 0.55);
    box-shadow: none;
    margin-bottom: 4px;
  }

  .uname {
    color: #fff;
    font-size: 18px;
  }

  .username,
  .reg-time {
    color: rgba(255, 255, 255, 0.82);
  }

  .tags :deep(.el-tag) {
    color: #fff;
    background: rgba(255, 255, 255, 0.16);
    border-color: rgba(255, 255, 255, 0.42);
  }

  .wallet-box {
    margin-top: 10px;
    padding: 12px;
    align-items: flex-start;
    background: rgba(255, 255, 255, 0.16);
    border: 1px solid rgba(255, 255, 255, 0.24);
  }

  .wb-main {
    align-items: flex-start;
  }

  .wb-label {
    color: rgba(255, 255, 255, 0.86);
  }

  .wb-num {
    color: #fff;
    font-size: 26px;
  }

  .wb-actions {
    margin-top: 2px;
  }

  .wb-actions :deep(.kind-primary) {
    background: #fff !important;
    color: var(--mm-color-primary) !important;
    border-color: transparent !important;
    box-shadow: none;
  }

  .wb-actions :deep(.van-button--default) {
    background: rgba(255, 255, 255, 0.18) !important;
    color: #fff !important;
    border-color: rgba(255, 255, 255, 0.5) !important;
  }

  .user-actions {
    margin-top: 12px;
    gap: 8px;
  }

  .user-actions :deep(.van-button--default) {
    background: rgba(255, 255, 255, 0.16) !important;
    color: #fff !important;
    border-color: rgba(255, 255, 255, 0.36) !important;
  }

  .user-actions :deep(.van-button--primary) {
    background: #fff !important;
    color: var(--mm-color-primary) !important;
    border-color: transparent !important;
    box-shadow: none;
  }

  .block-card {
    padding: var(--mm-space-4) var(--mm-space-3);
  }

  .quick-links {
    gap: var(--mm-space-2);
  }

  .quick-link {
    padding: 10px;
  }

  .ql-icon {
    width: 34px;
    height: 34px;
    font-size: 17px;
  }

  .ql-text small {
    display: none;
  }
}
.wb-num { font-size: 30px !important; line-height: 1.15; }
.ql-icon { font-size: 20px; color: var(--mm-color-primary); }
.sticky-save { position: sticky; bottom: 0; z-index: 2; padding: 10px 0 2px; background: var(--mm-bg-card); margin-bottom: 0 !important; }
.sticky-save .el-button { min-width: 140px; }

</style>