<script setup>
import { computed, reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const route = useRoute()
const store = useUserStore()

const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', password: '', rememberMe: false, rememberDays: 30 })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const portal = computed(() => route.meta.portal || 'mall')

const portalMeta = computed(() => ({
  mall: {
    badge: '买家登录',
    heading: '欢迎回来',
    subtitle: '登录后即可管理订单、消息与优惠券',
    button: '登 录'
  },
  merchant: {
    badge: '商家工作台',
    heading: '商家账号登录',
    subtitle: '登录后进入店铺经营、订单履约与财务结算',
    button: '进入商家工作台'
  },
  admin: {
    badge: '平台管理后台',
    heading: '管理员登录',
    subtitle: '仅限获得平台授权的运营与管理人员访问',
    button: '进入平台后台'
  }
}[portal.value]))

function safeRedirect (prefix) {
  const target = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  if (!target || !target.startsWith(prefix) || target.startsWith('//') || target === `${prefix}/login`) {
    return ''
  }
  return target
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
    const currentPortal = portal.value

    if (currentPortal === 'admin') {
      if (!store.isPlatformUser) {
        await store.logout()
        ElMessage.error('该账号没有平台后台权限，请使用管理员账号登录')
        return
      }
      ElMessage.success('登录成功')
      router.push(safeRedirect('/admin') || '/admin')
      return
    }

    if (currentPortal === 'merchant') {
      const canManageSelf = store.hasPermission('admin:product:manage')
      if (!store.isMerchant && !canManageSelf) {
        ElMessage.warning('该账号还不是商家账号，先提交入驻申请吧')
        router.push('/merchant/apply')
        return
      }
      await store.fetchShops()
      ElMessage.success('登录成功')
      router.push(safeRedirect('/merchant') || '/merchant/shops')
      return
    }

    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
    if (redirect && redirect.startsWith('/') && !redirect.startsWith('//')) {
      router.push(redirect)
    } else if (store.isPlatformUser) {
      router.push('/admin')
    } else if (store.isMerchant) {
      router.push('/merchant/shops')
    } else {
      router.push('/')
    }
  } catch (e) {
    ElMessage.error(e?.message || '登录失败，请检查用户名和密码')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page" :class="`portal-${portal}`">
    <div class="auth-shell">
      <!-- 买家登录：左侧淘宝风品牌面板（PC 显示） -->
      <aside v-if="portal === 'mall'" class="auth-side" aria-hidden="true">
        <div class="as-brand">
          <span class="as-logo">🐱</span>
          <span class="as-name">喵喵购物</span>
        </div>
        <h1 class="as-title">好物与好店<br />都在喵喵购物</h1>
        <p class="as-desc">平台自营 + 第三方商家 · 实体商品与虚拟卡密一站式购齐</p>
        <ul class="as-points">
          <li><i>✓</i>正品保障 · 极速发货</li>
          <li><i>✓</i>多店铺统一购物车</li>
          <li><i>✓</i>喵币钱包 · 安全支付</li>
          <li><i>✓</i>7 天无理由售后</li>
        </ul>
        <div class="as-glow g1"></div>
        <div class="as-glow g2"></div>
        <div class="as-cat">🐱</div>
      </aside>

      <div class="auth-card">
        <div class="portal-bar">
          <span class="portal-dot" />
          <span>{{ portalMeta.badge }}</span>
        </div>

        <div class="brand" style="cursor: pointer" @click="$router.push('/')">
          <span class="logo" aria-hidden="true">🐱</span>
          <div>
            <div class="name">喵喵购物</div>
            <div class="mm-muted">MiaoMiao Shopping</div>
          </div>
        </div>

        <h2 class="heading">{{ portalMeta.heading }}</h2>
        <p class="subtitle">{{ portalMeta.subtitle }}</p>

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" placeholder="请输入用户名" size="large" autocomplete="username" />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" size="large" autocomplete="current-password" />
          </el-form-item>
          <el-button type="primary" size="large" class="submit" :loading="loading" :disabled="loading" @click="submit">
            {{ loading ? '登录中...' : portalMeta.button }}
          </el-button>
        </el-form>

        <div class="keep-tip" style="justify-content: space-between; align-items: center">
          <label style="display: inline-flex; align-items: center; gap: 6px; cursor: pointer">
            <input v-model="form.rememberMe" type="checkbox" style="accent-color: var(--mm-color-primary)" />
            <span>保持登录</span>
            <span class="mm-muted" style="font-size: 12px">（公共设备请取消勾选）</span>
          </label>
          <el-select v-if="form.rememberMe" v-model="form.rememberDays" size="small" style="width: 96px">
            <el-option :value="7" label="7 天" />
            <el-option :value="30" label="30 天" />
            <el-option :value="90" label="90 天" />
          </el-select>
          <router-link to="/forgot-password" class="link">忘记密码？</router-link>
        </div>

        <div v-if="portal === 'mall'" class="foot">
          还没有账号？
          <router-link :to="{ path: '/register', query: { ...(typeof route.query.redirect === 'string' ? { redirect: route.query.redirect } : {}) } }" class="link">立即注册</router-link>
        </div>

        <div v-else-if="portal === 'merchant'" class="foot">
          还没有商家账号？
          <router-link :to="{ path: '/register', query: { role: 'MERCHANT' } }" class="link">注册商家账号</router-link>
          <div class="foot-sub">
            <router-link to="/login" class="muted-link">返回买家登录</router-link>
          </div>
        </div>

        <div v-else class="foot">
          仅限平台授权账号登录
          <div class="foot-sub">
            <router-link to="/login" class="muted-link">返回买家登录</router-link>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background:
    radial-gradient(circle at 12% 8%, var(--mm-color-primary-soft) 0, transparent 42%),
    radial-gradient(circle at 88% 92%, var(--mm-color-gold-soft) 0, transparent 40%),
    var(--mm-bg-page);
  padding: var(--mm-space-5);
}

.auth-page.portal-merchant {
  background:
    radial-gradient(circle at 12% 8%, var(--mm-color-success-soft) 0, transparent 42%),
    var(--mm-bg-page);
}

.auth-page.portal-admin {
  background: var(--mm-text-1);
}

.auth-shell {
  display: flex;
  align-items: stretch;
  width: 100%;
  max-width: 400px;
  border-radius: var(--mm-radius-lg);
  overflow: hidden;
  box-shadow: 0 18px 50px rgba(31, 31, 31, 0.14);
  background: var(--mm-bg-card);
}

.portal-mall .auth-shell {
  max-width: 880px;
}

/* 左侧品牌面板 */
.auth-side {
  position: relative;
  flex: 1 1 440px;
  min-width: 0;
  overflow: hidden;
  padding: 48px 40px;
  color: var(--mm-text-inverse);
  background: var(--mm-gradient-primary);
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.as-brand {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-5);
}

.as-logo {
  width: 40px;
  height: 40px;
  border-radius: var(--mm-radius-md);
  background: rgba(255, 255, 255, 0.22);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 24px;
}

.as-name {
  font-size: var(--mm-font-lg);
  font-weight: 800;
  letter-spacing: 1px;
}

.as-title {
  position: relative;
  z-index: 1;
  margin: 0 0 var(--mm-space-3);
  font-size: 34px;
  line-height: 1.3;
  font-weight: 800;
  letter-spacing: 1px;
  text-shadow: 0 2px 10px rgba(160, 40, 0, 0.2);
}

.as-desc {
  position: relative;
  z-index: 1;
  margin: 0 0 var(--mm-space-5);
  font-size: var(--mm-font-sm);
  line-height: 1.7;
  opacity: 0.92;
  max-width: 300px;
}

.as-points {
  position: relative;
  z-index: 1;
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
  font-size: var(--mm-font-sm);
}

.as-points li {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
}

.as-points i {
  width: 18px;
  height: 18px;
  border-radius: var(--mm-radius-circle);
  background: rgba(255, 255, 255, 0.24);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-style: normal;
  font-size: 11px;
  flex-shrink: 0;
}

.as-glow {
  position: absolute;
  border-radius: var(--mm-radius-circle);
  background: rgba(255, 255, 255, 0.12);
  pointer-events: none;
}

.as-glow.g1 {
  width: 240px;
  height: 240px;
  right: -80px;
  top: -70px;
}

.as-glow.g2 {
  width: 160px;
  height: 160px;
  left: -50px;
  bottom: -60px;
}

.as-cat {
  position: absolute;
  right: 28px;
  bottom: 24px;
  width: 92px;
  height: 92px;
  border-radius: var(--mm-radius-circle);
  background: rgba(255, 255, 255, 0.94);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 52px;
  box-shadow: 0 12px 26px rgba(140, 40, 0, 0.2);
  transform: rotate(-6deg);
}

.auth-card {
  position: relative;
  width: 100%;
  max-width: 400px;
  flex: 0 0 400px;
  overflow: hidden;
  background: var(--mm-bg-card);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-5);
  box-shadow: var(--mm-shadow-2);
}

.auth-shell .auth-card {
  border: none;
  border-radius: 0;
  box-shadow: none;
  padding: 36px 36px 32px;
}

.auth-shell:not(.has-side) .auth-card {
  max-width: 400px;
}

.portal-bar {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin-bottom: var(--mm-space-4);
  padding: 2px var(--mm-space-3);
  border-radius: var(--mm-radius-pill);
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
  font-size: var(--mm-font-xs);
  font-weight: 600;
}

.portal-dot {
  width: 6px;
  height: 6px;
  border-radius: var(--mm-radius-circle);
  background: currentColor;
}

.portal-merchant .portal-bar {
  background: var(--mm-color-success-soft);
  color: var(--mm-color-success);
}

.portal-admin .portal-bar {
  background: var(--mm-bg-subtle);
  color: var(--mm-text-2);
}

.brand {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.logo {
  width: 48px;
  height: 48px;
  border-radius: var(--mm-radius-md);
  background: var(--mm-color-primary-soft);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 28px;
  flex-shrink: 0;
}

.name {
  font-size: var(--mm-font-lg);
  font-weight: 700;
  color: var(--mm-text-1);
}

.heading {
  margin: 0 0 var(--mm-space-1);
  font-size: var(--mm-font-lg);
  color: var(--mm-text-1);
}

.subtitle {
  margin: 0 0 var(--mm-space-4);
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  line-height: 1.6;
}

.submit {
  width: 100%;
  height: var(--mm-control-h);
  margin-top: var(--mm-space-2);
  font-size: var(--mm-font-md);
  font-weight: 600;
  border-radius: var(--mm-radius-sm);
}

.portal-mall .submit {
  background: var(--mm-gradient-primary) !important;
  border-color: transparent !important;
  box-shadow: 0 8px 20px rgba(var(--mm-color-primary-rgb), 0.26);
}

.portal-mall .submit:hover {
  filter: brightness(1.04);
}

.portal-merchant .submit {
  --el-button-bg-color: var(--mm-color-success);
  --el-button-border-color: var(--mm-color-success);
  --el-button-hover-bg-color: var(--mm-color-success);
  --el-button-hover-border-color: var(--mm-color-success);
  --el-button-active-bg-color: var(--mm-color-success);
  --el-button-active-border-color: var(--mm-color-success);
  opacity: 0.92;
}

.portal-admin .submit {
  --el-button-bg-color: var(--mm-text-1);
  --el-button-border-color: var(--mm-text-1);
  --el-button-hover-bg-color: var(--mm-text-2);
  --el-button-hover-border-color: var(--mm-text-2);
  --el-button-active-bg-color: var(--mm-text-2);
  --el-button-active-border-color: var(--mm-text-2);
}

.keep-tip {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--mm-space-1);
  margin-top: var(--mm-space-3);
  color: var(--mm-text-3);
  font-size: var(--mm-font-xs);
  line-height: 1.5;
}

.keep-dot {
  width: 5px;
  height: 5px;
  flex: none;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-color-success);
}

.foot {
  margin-top: var(--mm-space-4);
  text-align: center;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
}

.foot-sub {
  margin-top: var(--mm-space-2);
}

.link {
  color: var(--mm-color-primary);
  font-weight: 600;
}

.portal-merchant .link {
  color: var(--mm-color-success);
}

.muted-link {
  color: var(--mm-text-3);
  font-size: var(--mm-font-xs);
}

.muted-link:hover {
  color: var(--mm-color-primary);
}

@media (max-width: 820px) {
  .auth-side {
    display: none;
  }

  .portal-mall .auth-shell {
    max-width: 420px;
  }

  .auth-card,
  .auth-shell .auth-card {
    flex: 1 1 auto;
    max-width: none;
    padding: var(--mm-space-5) var(--mm-space-4);
  }

  .auth-shell {
    border-radius: var(--mm-radius-md);
  }
}

@media (max-width: 480px) {
  .auth-page {
    align-items: flex-start;
    padding: 10vh var(--mm-space-4) var(--mm-space-5);
  }

  .auth-card,
  .auth-shell .auth-card {
    padding: var(--mm-space-5) var(--mm-space-4);
  }
}
</style>
