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
  await formRef.value.validate()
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
        <span class="logo">🐱</span>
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
        <el-button type="primary" size="large" class="submit" :loading="loading" @click="submit">{{ portalMeta.button }}</el-button>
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
  background: radial-gradient(circle at top left, #ffe6dc 0, #f7f8fa 45%, #fff3ed 100%);
  padding: 20px;
}

.auth-page.portal-merchant {
  background: radial-gradient(circle at top left, #dff6f1 0, #f4f8fb 48%, #e8f1ff 100%);
}

.auth-page.portal-admin {
  background: radial-gradient(circle at top left, #2b3648 0, #151b26 58%, #1c2432 100%);
}

.auth-card {
  position: relative;
  width: 100%;
  max-width: 400px;
  overflow: hidden;
  background: #fff;
  border: 1px solid rgba(255, 255, 255, 0.8);
  border-radius: 20px;
  padding: 30px 32px 32px;
  box-shadow: 0 18px 50px rgba(255, 107, 53, 0.12);
}

.portal-merchant .auth-card {
  box-shadow: 0 18px 50px rgba(15, 159, 143, 0.14);
}

.portal-admin .auth-card {
  box-shadow: 0 22px 60px rgba(0, 0, 0, 0.38);
}

.portal-bar {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  margin-bottom: 20px;
  padding: 5px 11px;
  border-radius: 999px;
  background: var(--mm-primary-soft, #fff1ea);
  color: var(--mm-primary, #ff6b35);
  font-size: 12px;
  font-weight: 600;
}

.portal-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.portal-merchant .portal-bar {
  background: #e5f7f3;
  color: #0f9f8f;
}

.portal-admin .portal-bar {
  background: #eef1f6;
  color: #374151;
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
}

.logo {
  font-size: 40px;
}

.name {
  font-size: 22px;
  font-weight: 700;
}

.heading {
  margin: 0 0 6px;
  font-size: 20px;
}

.subtitle {
  margin: 0 0 20px;
  color: var(--mm-text-secondary, #667085);
  font-size: 13px;
  line-height: 1.6;
}

.submit {
  width: 100%;
  height: 46px;
  margin-top: 8px;
  font-size: 16px;
  font-weight: 600;
  border-radius: 12px;
}

.portal-merchant .submit {
  --el-button-bg-color: #0f9f8f;
  --el-button-border-color: #0f9f8f;
  --el-button-hover-bg-color: #0c8a7c;
  --el-button-hover-border-color: #0c8a7c;
  --el-button-active-bg-color: #0a7669;
  --el-button-active-border-color: #0a7669;
  box-shadow: 0 10px 22px rgba(15, 159, 143, 0.22) !important;
}

.portal-admin .submit {
  --el-button-bg-color: #1f2937;
  --el-button-border-color: #1f2937;
  --el-button-hover-bg-color: #374151;
  --el-button-hover-border-color: #374151;
  --el-button-active-bg-color: #111827;
  --el-button-active-border-color: #111827;
  box-shadow: 0 10px 22px rgba(31, 41, 55, 0.28) !important;
}

.keep-tip {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  margin-top: 14px;
  color: #8a9099;
  font-size: 12px;
  line-height: 1.5;
}

.keep-dot {
  width: 5px;
  height: 5px;
  flex: none;
  border-radius: 50%;
  background: #12b76a;
}

.foot {
  margin-top: 16px;
  text-align: center;
  font-size: 14px;
  color: var(--mm-text-secondary);
}

.foot-sub {
  margin-top: 10px;
}

.link {
  color: var(--mm-primary);
  font-weight: 600;
}

.portal-merchant .link {
  color: #0f9f8f;
}

.muted-link {
  color: #98a2b3;
  font-size: 12px;
}

.muted-link:hover {
  color: var(--mm-primary);
}

@media (max-width: 480px) {
  .auth-page {
    align-items: flex-start;
    padding: 10vh 16px 24px;
  }

  .auth-card {
    padding: 26px 22px 28px;
    border-radius: 18px;
  }

  .logo {
    font-size: 36px;
  }

  .name {
    font-size: 20px;
  }
}
</style>