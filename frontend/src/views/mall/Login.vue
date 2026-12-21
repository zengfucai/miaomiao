<script setup>
import { computed, reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const route = useRoute()
const store = useUserStore()

const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', password: '' })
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
      if (!store.hasPermission('admin:overview:view')) {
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
    } else if (store.hasPermission('admin:overview:view')) {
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
    <div class="auth-card">
      <div class="portal-bar">
        <span class="portal-dot" />
        <span>{{ portalMeta.badge }}</span>
      </div>

      <div class="brand">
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

      <div class="keep-tip">
        <span class="keep-dot" />
        登录状态将保持 30 天，下次打开无需重新输入
      </div>

      <div v-if="portal === 'mall'" class="foot">
        还没有账号？
        <router-link to="/register" class="link">立即注册</router-link>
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

.auth-card {
  position: relative;
  width: 100%;
  max-width: 400px;
  overflow: hidden;
  background: var(--mm-bg-card);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-5);
  box-shadow: var(--mm-shadow-2);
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

@media (max-width: 480px) {
  .auth-page {
    align-items: flex-start;
    padding: 10vh var(--mm-space-4) var(--mm-space-5);
  }

  .auth-card {
    padding: var(--mm-space-5) var(--mm-space-4);
  }
}
</style>