<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Wallet, List, Bell, Star, ChatDotRound, Ticket, Location, Tools } from '@element-plus/icons-vue'
import { userApi, walletApi, operationApi } from '../../api'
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
  savingProfile.value = true
  try {
    await userApi.updateProfile(profile)
    ElMessage.success('资料已更新')
    await store.fetchMe(true)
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
  cartStore.clearLocal()
  ElMessage.success('已退出登录')
  router.push('/login')
}

onMounted(async () => {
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