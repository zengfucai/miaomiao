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
      <!-- 左侧扫码区，对齐阿里企业购的分栏结构 -->
      <section class="qr-panel" aria-label="手机扫码登录">
        <h1>手机扫码登录</h1>
        <div class="qr-box">
          <div class="qr-mark" aria-hidden="true">▦</div>
          <div class="qr-title">扫码登录暂未开放</div>
          <div class="qr-sub">请使用右侧账号密码登录</div>
        </div>
        <p class="qr-help">登录后即可管理店铺、商品、订单履约与财务结算</p>
        <div class="qr-tags">
          <span>多店铺经营</span>
          <span>订单履约</span>
          <span>财务结算</span>
        </div>
      </section>

      <!-- 右侧表单区 -->
      <section class="form-panel">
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
          <div class="sms-icon" aria-hidden="true">💬</div>
          <div class="sms-title">短信验证码登录暂未开放</div>
          <p>当前商家端支持账号密码登录，后续接入短信服务后会在这里开放手机号验证码登录。</p>
          <el-button type="primary" size="large" class="ma-submit" @click="mode = 'password'">返回密码登录</el-button>
        </div>
      </section>
    </main>
  </div>
</template>

<style scoped>
.merchant-auth {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: #fff;
  color: #222;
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
  padding: 22px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.ma-brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: #222;
}

.ma-logo {
  width: 34px;
  height: 34px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  background: var(--mm-color-primary-soft);
  font-size: 21px;
}

.ma-brand-name {
  font-size: 18px;
  font-weight: 700;
  color: var(--mm-color-primary);
}

.ma-brand-sep {
  width: 1px;
  height: 16px;
  background: #e3e3e3;
}

.ma-brand-sub {
  font-size: 14px;
  color: #666;
}

.ma-top-links {
  display: flex;
  align-items: center;
  gap: 22px;
  font-size: 14px;
}

.ma-top-links a {
  color: #666;
  transition: color 0.18s;
}

.ma-top-links a:hover {
  color: var(--mm-color-primary);
}

.ma-main {
  flex: 1;
  width: 100%;
  max-width: 1100px;
  margin: 0 auto;
  padding: 36px 24px 80px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  align-items: start;
  gap: 72px;
}

.qr-panel {
  text-align: center;
  padding-top: 22px;
}

.qr-panel h1 {
  margin: 0;
  font-size: 26px;
  font-weight: 500;
  color: #222;
}

.qr-box {
  width: 230px;
  height: 230px;
  margin: 52px auto 18px;
  padding: 20px;
  border: 1px solid #ececec;
  border-radius: 8px;
  background: #fafafa;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
}

.qr-mark {
  font-size: 46px;
  line-height: 1;
  color: #d0d0d0;
}

.qr-title {
  font-size: 16px;
  color: #333;
}

.qr-sub {
  font-size: 13px;
  color: #999;
}

.qr-help {
  margin: 22px 0 14px;
  font-size: 13px;
  color: #999;
}

.qr-tags {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 8px;
}

.qr-tags span {
  padding: 4px 10px;
  border-radius: 999px;
  background: #f6f6f6;
  color: #888;
  font-size: 12px;
}

.form-panel {
  width: 100%;
  max-width: 380px;
  margin: 0 auto;
  padding-top: 10px;
}

.login-tabs {
  display: flex;
  align-items: center;
  gap: 34px;
  margin-bottom: 30px;
}

.login-tab {
  position: relative;
  padding: 0 0 10px;
  border: none;
  background: transparent;
  color: #333;
  font-size: 21px;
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
  bottom: 0;
  width: 28px;
  height: 3px;
  border-radius: 999px;
  background: var(--mm-color-primary);
  transform: translateX(-50%);
}

.ma-form :deep(.el-form-item) {
  margin-bottom: 22px;
}

.ma-form :deep(.el-input__wrapper) {
  min-height: 48px;
  border-radius: 6px;
  padding: 0 14px;
  box-shadow: 0 0 0 1px #d9d9d9 inset;
}

.ma-form :deep(.el-input__inner) {
  font-size: 15px;
}

.form-assist {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 2px 0 24px;
}

.keep-tip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #999;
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
  height: 48px;
  border-radius: 6px;
  font-size: 16px;
  font-weight: 600;
  --el-button-bg-color: var(--mm-color-primary);
  --el-button-border-color: var(--mm-color-primary);
  --el-button-hover-bg-color: var(--mm-color-primary-hover);
  --el-button-hover-border-color: var(--mm-color-primary-hover);
  --el-button-active-bg-color: var(--mm-color-primary-active);
  --el-button-active-border-color: var(--mm-color-primary-active);
}

.form-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 22px;
  font-size: 13px;
  color: #888;
}

.form-foot a {
  color: var(--mm-color-primary);
}

.form-foot a:hover {
  text-decoration: underline;
}

.form-foot .back-link {
  color: #888;
}

.sms-panel {
  padding: 18px 0 8px;
  text-align: center;
}

.sms-icon {
  width: 72px;
  height: 72px;
  margin: 0 auto 18px;
  border-radius: 50%;
  background: #fff4ec;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 34px;
}

.sms-title {
  margin-bottom: 10px;
  font-size: 18px;
  font-weight: 600;
  color: #222;
}

.sms-panel p {
  margin: 0 0 26px;
  color: #888;
  font-size: 13px;
  line-height: 1.8;
}

@media (max-width: 900px) {
  .ma-main {
    display: block;
    max-width: 480px;
    padding: 16px 20px 48px;
  }

  .qr-panel {
    display: none;
  }

  .form-panel {
    max-width: none;
    padding-top: 28px;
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
    padding: 12px 20px 40px;
  }

  .form-panel {
    padding-top: 20px;
  }

  .login-tabs {
    gap: 28px;
    margin-bottom: 24px;
  }

  .login-tab {
    font-size: 20px;
  }

  .form-foot {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
  }
}
</style>