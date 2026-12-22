<script setup>
import { reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const route = useRoute()
const store = useUserStore()

const formRef = ref()
const loading = ref(false)
const mode = ref('password')
const form = reactive({ username: '', password: '' })
const rules = {
  username: [{ required: true, message: '请输入商家账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }]
}

function safeRedirect () {
  const target = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  if (!target || !target.startsWith('/merchant') || target.startsWith('//') || target === '/merchant/login') {
    return ''
  }
  return target
}

function handleForgot () {
  ElMessage.info('请联系平台管理员重置密码')
}

function handleSms () {
  mode.value = 'sms'
}

async function submit () {
  if (loading.value) return
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  loading.value = true
  try {
    await store.login(form)
    await store.fetchMerchant()
    const canManageSelf = store.hasPermission('admin:product:manage')
    if (!store.isMerchant && !canManageSelf) {
      ElMessage.warning('该账号还不是商家账号，先提交入驻申请吧')
      router.push('/merchant/apply')
      return
    }
    await store.fetchShops()
    ElMessage.success('登录成功')
    router.push(safeRedirect() || '/merchant/shops')
  } catch (e) {
    ElMessage.error(e?.message || '登录失败，请检查账号和密码')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="merchant-auth">
    <header class="ma-header">
      <router-link to="/" class="ma-brand">
        <span class="ma-logo" aria-hidden="true">🐱</span>
        <span class="ma-brand-name">喵喵购物</span>
        <span class="ma-brand-sep" />
        <span class="ma-brand-sub">商家中心</span>
      </router-link>
      <nav class="ma-top-links">
        <router-link to="/merchant/apply">商家入驻</router-link>
        <router-link to="/">返回商城 &gt;</router-link>
      </nav>
    </header>

    <main class="ma-main">
      <div class="ma-shell">
        <!-- 左侧商家品牌面板 -->
        <aside class="ma-side" aria-hidden="true">
          <div class="ms-brand">
            <span class="ms-logo">🐱</span>
            <span>喵喵商家中心</span>
          </div>
          <h1 class="ms-title">好生意<br />从好店铺开始</h1>
          <p class="ms-desc">登录商家工作台，统一管理店铺、商品、订单履约与财务结算</p>
          <ul class="ms-points">
            <li><i>✓</i>多店铺一站式经营</li>
            <li><i>✓</i>商品审核与库存管理</li>
            <li><i>✓</i>订单履约 · 售后处理</li>
            <li><i>✓</i>佣金结算 · 提现对账</li>
          </ul>
          <div class="ms-glow g1"></div>
          <div class="ms-glow g2"></div>
          <div class="ms-badge">商</div>
        </aside>

        <!-- 右侧登录表单 -->
        <section class="form-panel">
          <div class="portal-bar">
            <span class="portal-dot" />
            <span>商家登录</span>
          </div>
          <div class="form-heading">
            <h1>欢迎回来</h1>
            <p>登录喵喵购物商家工作台，管理店铺、商品与订单</p>
          </div>
          <div class="login-tabs" role="tablist">
            <button
              type="button"
              role="tab"
              class="login-tab"
              :class="{ active: mode === 'password' }"
              :aria-selected="mode === 'password'"
              @click="mode = 'password'"
            >
              密码登录
            </button>
            <button
              type="button"
              role="tab"
              class="login-tab"
              :class="{ active: mode === 'sms' }"
              :aria-selected="mode === 'sms'"
              @click="handleSms"
            >
              短信登录
            </button>
          </div>

          <template v-if="mode === 'password'">
            <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="ma-form" @keyup.enter="submit">
              <el-form-item prop="username">
                <el-input
                  v-model="form.username"
                  size="large"
                  placeholder="请输入商家账号"
                  autocomplete="username"
                  :prefix-icon="User"
                />
              </el-form-item>
              <el-form-item prop="password">
                <el-input
                  v-model="form.password"
                  type="password"
                  size="large"
                  show-password
                  placeholder="请输入登录密码"
                  autocomplete="current-password"
                  :prefix-icon="Lock"
                />
              </el-form-item>

              <div class="form-assist">
                <span class="keep-tip"><i />登录状态保持 30 天</span>
                <button type="button" class="text-btn" @click="handleForgot">忘记密码？</button>
              </div>

              <el-button type="primary" size="large" class="ma-submit" :loading="loading" :disabled="loading" @click="submit">
                {{ loading ? '登录中...' : '登 录' }}
              </el-button>
            </el-form>

            <div class="form-foot">
              <span>还没有商家账号？<router-link :to="{ path: '/register', query: { role: 'MERCHANT' } }">免费注册</router-link></span>
              <router-link to="/login" class="back-link">买家登录 &gt;</router-link>
            </div>
          </template>

          <div v-else class="sms-panel">
            <div class="sms-icon" aria-hidden="true">信</div>
            <div class="sms-title">短信验证码登录暂未开放</div>
            <p>当前商家端支持账号密码登录，后续接入短信服务后会在这里开放手机号验证码登录。</p>
            <el-button type="primary" size="large" class="ma-submit" @click="mode = 'password'">返回密码登录</el-button>
          </div>
        </section>
      </div>
    </main>
  </div>
</template>

<style scoped>
.merchant-auth {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background:
    radial-gradient(circle at 12% 8%, var(--mm-color-primary-soft) 0, transparent 42%),
    radial-gradient(circle at 88% 92%, var(--mm-color-gold-soft) 0, transparent 40%),
    var(--mm-bg-page);
  color: var(--mm-text-1);
}

.merchant-auth,
.merchant-auth *,
.merchant-auth *::before,
.merchant-auth *::after {
  box-sizing: border-box;
}

.ma-header {
  width: 100%;
  max-width: 1240px;
  margin: 0 auto;
  padding: 20px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.ma-brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: var(--mm-text-1);
}

.ma-logo {
  width: 38px;
  height: 38px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--mm-radius-md);
  background: var(--mm-gradient-primary);
  box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.25);
  font-size: 22px;
}

.ma-brand-name {
  font-size: 21px;
  font-weight: 800;
  background: var(--mm-gradient-primary);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.ma-brand-sep {
  width: 1px;
  height: 16px;
  background: var(--mm-border-strong);
}

.ma-brand-sub {
  font-size: 14px;
  color: var(--mm-text-2);
}

.ma-top-links {
  display: flex;
  align-items: center;
  gap: 22px;
  font-size: 14px;
}

.ma-top-links a {
  color: var(--mm-text-2);
  transition: color 0.18s;
}

.ma-top-links a:hover {
  color: var(--mm-color-primary);
}

.ma-main {
  flex: 1;
  width: 100%;
  margin: 0 auto;
  padding: 28px 24px 70px;
  display: flex;
  justify-content: center;
  align-items: flex-start;
}

.ma-shell {
  display: flex;
  align-items: stretch;
  width: 100%;
  max-width: 900px;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  overflow: hidden;
  box-shadow: 0 18px 50px rgba(31, 31, 31, 0.14);
}

/* 左侧品牌面板 */
.ma-side {
  position: relative;
  flex: 1 1 440px;
  min-width: 0;
  overflow: hidden;
  padding: 46px 40px;
  color: var(--mm-text-inverse);
  background: var(--mm-gradient-primary);
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.ms-brand {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 24px;
  font-size: var(--mm-font-lg);
  font-weight: 800;
  letter-spacing: 1px;
}

.ms-logo {
  width: 38px;
  height: 38px;
  border-radius: var(--mm-radius-md);
  background: rgba(255, 255, 255, 0.22);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
}

.ms-title {
  position: relative;
  z-index: 1;
  margin: 0 0 12px;
  font-size: 34px;
  line-height: 1.3;
  font-weight: 800;
  letter-spacing: 1px;
  text-shadow: 0 2px 10px rgba(160, 40, 0, 0.2);
}

.ms-desc {
  position: relative;
  z-index: 1;
  margin: 0 0 22px;
  font-size: var(--mm-font-sm);
  line-height: 1.7;
  opacity: 0.92;
  max-width: 310px;
}

.ms-points {
  position: relative;
  z-index: 1;
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: var(--mm-font-sm);
}

.ms-points li {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ms-points i {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.24);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-style: normal;
  font-size: 11px;
  flex-shrink: 0;
}

.ms-glow {
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.12);
  pointer-events: none;
}

.ms-glow.g1 {
  width: 240px;
  height: 240px;
  right: -80px;
  top: -70px;
}

.ms-glow.g2 {
  width: 160px;
  height: 160px;
  left: -50px;
  bottom: -60px;
}

.ms-badge {
  position: absolute;
  right: 28px;
  bottom: 24px;
  width: 88px;
  height: 88px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.94);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 46px;
  box-shadow: 0 12px 26px rgba(140, 40, 0, 0.2);
  transform: rotate(-6deg);
}

/* 右侧表单 */
.form-panel {
  flex: 0 0 410px;
  width: 410px;
  max-width: 100%;
  padding: 38px 36px 32px;
  background: var(--mm-bg-card);
}

.portal-bar {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 12px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-soft);
  color: var(--mm-color-primary);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  margin-bottom: 18px;
}

.portal-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--mm-color-primary);
}

.form-heading {
  margin-bottom: 20px;
}

.form-heading h1 {
  margin: 0;
  font-size: 26px;
  font-weight: 800;
  color: var(--mm-text-1);
  letter-spacing: 0.02em;
}

.form-heading p {
  margin: 8px 0 0;
  color: var(--mm-text-2);
  font-size: var(--mm-font-xs);
  line-height: 1.6;
}

.login-tabs {
  display: flex;
  align-items: center;
  gap: 28px;
  margin-bottom: 22px;
  border-bottom: 1px solid var(--mm-border);
}

.login-tab {
  position: relative;
  padding: 0 0 10px;
  border: none;
  background: transparent;
  color: var(--mm-text-2);
  font-size: 16px;
  font-weight: 500;
  line-height: 1.3;
  cursor: pointer;
  transition: color 0.18s;
}

.login-tab:hover {
  color: var(--mm-color-primary);
}

.login-tab.active {
  color: var(--mm-color-primary);
  font-weight: 700;
}

.login-tab.active::after {
  content: '';
  position: absolute;
  left: 50%;
  bottom: -1px;
  width: 28px;
  height: 3px;
  border-radius: 999px;
  background: var(--mm-gradient-primary);
  transform: translateX(-50%);
}

.ma-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.ma-form :deep(.el-input__wrapper) {
  min-height: 46px;
  border-radius: var(--mm-radius-md);
  padding: 0 14px;
}

.ma-form :deep(.el-input__inner) {
  font-size: 15px;
}

.form-assist {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 2px 0 22px;
}

.keep-tip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--mm-text-3);
  font-size: 12px;
}

.keep-tip i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #00b578;
}

.text-btn {
  padding: 0;
  border: none;
  background: transparent;
  color: var(--mm-color-primary);
  font-size: 13px;
  cursor: pointer;
}

.text-btn:hover {
  text-decoration: underline;
}

.ma-submit {
  width: 100%;
  height: 46px;
  border-radius: var(--mm-radius-pill);
  font-size: 16px;
  font-weight: 700;
}

.form-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 20px;
  font-size: 13px;
  color: var(--mm-text-3);
}

.form-foot a {
  color: var(--mm-color-primary);
  font-weight: 600;
}

.form-foot a:hover {
  text-decoration: underline;
}

.form-foot .back-link {
  color: var(--mm-text-2);
  font-weight: 400;
}

.sms-panel {
  padding: 12px 0 8px;
  text-align: center;
}

.sms-icon {
  width: 72px;
  height: 72px;
  margin: 0 auto 18px;
  border-radius: 50%;
  background: var(--mm-gradient-soft);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 34px;
}

.sms-title {
  margin-bottom: 10px;
  font-size: 18px;
  font-weight: 700;
  color: var(--mm-text-1);
}

.sms-panel p {
  margin: 0 0 24px;
  color: var(--mm-text-2);
  font-size: 13px;
  line-height: 1.8;
}

@media (max-width: 860px) {
  .ma-side {
    display: none;
  }

  .ma-shell {
    max-width: 430px;
  }

  .form-panel {
    flex: 1 1 auto;
    width: 100%;
    padding: 30px 24px 26px;
  }

  .ma-main {
    padding: 16px 16px 48px;
  }
}

@media (max-width: 480px) {
  .ma-header {
    padding: 16px;
  }

  .ma-brand-sub,
  .ma-brand-sep {
    display: none;
  }

  .ma-top-links {
    gap: 14px;
    font-size: 13px;
  }

  .ma-main {
    padding: 12px 14px 40px;
  }

  .form-panel {
    padding: 26px 18px 24px;
  }

  .form-heading h1 {
    font-size: 23px;
  }

  .form-foot {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
  }
}
</style>
