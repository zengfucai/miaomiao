<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { authApi } from '../../api'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const store = useUserStore()
const route = useRoute()
const formRef = ref()
const loading = ref(false)
const form = reactive({
  roleType: route.query.role === 'MERCHANT' ? 'MERCHANT' : 'BUYER',
  username: '',
  password: '',
  confirmPassword: '',
  nickname: '',
  phone: '',
  email: '',
  captchaAnswer: '',
  agreed: false
})
const captchaId = ref('')
const captchaQuestion = ref('')
async function loadCaptcha () {
  try {
    const data = await authApi.captcha()
    captchaId.value = data.captchaId
    captchaQuestion.value = data.question
  } catch (e) {
    captchaQuestion.value = '验证码加载失败，请点击刷新'
  }
}
onMounted(loadCaptcha)

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { pattern: /^[a-zA-Z0-9_]{4,20}$/, message: '4-20位字母、数字或下划线', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).{8,32}$/, message: '8-32位且同时包含字母和数字', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== form.password) {
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ],
  phone: [{ pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }],
  captchaAnswer: [{ required: true, message: '请输入验证码', trigger: 'blur' }]
}

const isMerchantReg = computed(() => form.roleType === 'MERCHANT')

async function submit () {
  if (loading.value) return
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  if (!form.agreed) {
    ElMessage.warning('请先阅读并同意用户注册协议与隐私政策')
    return
  }
  loading.value = true
  try {
    await authApi.register({
      username: form.username,
      password: form.password,
      nickname: form.nickname,
      phone: form.phone,
      email: form.email,
      roleType: form.roleType,
      captchaId: captchaId.value,
      captchaAnswer: form.captchaAnswer,
      agreed: form.agreed
    })
    await store.login({ username: form.username, password: form.password, rememberMe: false })
    if (isMerchantReg.value) await store.fetchMerchant()
    ElMessage.success('注册成功，已为您自动登录')
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/') && !route.query.redirect.startsWith('//') ? route.query.redirect : undefined
    router.replace(redirect || (isMerchantReg.value ? '/merchant/apply' : '/'))
  } catch (e) {
    loadCaptcha()
    ElMessage.error(e?.message || '注册失败，请稍后再试')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page" :class="{ merchant: isMerchantReg }">
    <div class="auth-shell">
      <!-- 左侧品牌面板（PC 显示） -->
      <aside class="auth-side" aria-hidden="true">
        <div class="as-brand">
          <span class="as-logo">🐱</span>
          <span class="as-name">喵喵购物</span>
        </div>
        <h1 class="as-title">
          {{ isMerchantReg ? '开店好生意' : '加入喵喵购物' }}<br />
          {{ isMerchantReg ? '从入驻开始' : '发现好物与好店' }}
        </h1>
        <p class="as-desc">
          {{ isMerchantReg ? '注册商家账号并提交入驻资料，审核通过后即可开启经营。' : '注册买家账号，领券购物、喵币支付、售后无忧。' }}
        </p>
        <ul class="as-points">
          <li><i>✓</i>正品保障 · 极速发货</li>
          <li><i>✓</i>多店铺统一购物车</li>
          <li><i>✓</i>喵币钱包 · 安全支付</li>
          <li><i>✓</i>7 天无理由售后</li>
        </ul>
        <div class="as-glow g1"></div>
        <div class="as-glow g2"></div>
        <div class="as-cat">{{ isMerchantReg ? '商' : '🐱' }}</div>
      </aside>

      <div class="auth-card">
        <div class="brand" style="cursor: pointer" @click="$router.push('/')">
          <span class="logo" aria-hidden="true">🐱</span>
          <div>
            <div class="name">加入喵喵购物</div>
            <div class="mm-muted">{{ isMerchantReg ? '创建商家账号，入驻审核后开启经营' : '创建买家账号，开启喵喵购物之旅' }}</div>
          </div>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
          <el-form-item label="注册身份">
            <el-radio-group v-model="form.roleType" class="role-group">
              <el-radio-button value="BUYER">我是买家</el-radio-button>
              <el-radio-button value="MERCHANT">我是商家</el-radio-button>
            </el-radio-group>
            <div v-if="isMerchantReg" class="mm-muted hint">商家注册后还需提交入驻资料并通过平台审核，才能开启经营权限。</div>
          </el-form-item>
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" placeholder="4-20位字母、数字或下划线" size="large" />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="8-32位，需包含字母和数字" size="large" />
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="form.confirmPassword" type="password" show-password placeholder="请再次输入密码" size="large" />
          </el-form-item>
          <div class="form-row">
            <el-form-item label="昵称" prop="nickname">
              <el-input v-model="form.nickname" placeholder="选填，默认同用户名" size="large" />
            </el-form-item>
            <el-form-item label="手机号" prop="phone">
              <el-input v-model="form.phone" placeholder="选填" size="large" />
            </el-form-item>
          </div>
          <el-form-item label="邮箱" prop="email">
            <el-input v-model="form.email" placeholder="选填" size="large" />
          </el-form-item>
          <el-form-item label="验证码" prop="captchaAnswer">
            <div class="captcha-row" style="display: flex; gap: 10px; width: 100%; align-items: center">
              <el-input v-model="form.captchaAnswer" placeholder="请输入计算结果" size="large" maxlength="4" />
              <button type="button" class="captcha-box" title="点击刷新验证码" @click="loadCaptcha">{{ captchaQuestion || '加载中…' }}</button>
            </div>
          </el-form-item>
          <el-form-item>
            <label style="display: inline-flex; align-items: flex-start; gap: 8px; cursor: pointer; line-height: 1.5">
              <input v-model="form.agreed" type="checkbox" style="margin-top: 3px; accent-color: var(--mm-color-primary)" />
              <span>我已阅读并同意<a href="/agreement" target="_blank" style="color: var(--mm-color-primary)">《用户注册协议》</a>与<a href="/privacy" target="_blank" style="color: var(--mm-color-primary)">《隐私政策》</a></span>
            </label>
          </el-form-item>
          <el-button type="primary" size="large" class="submit" :loading="loading" :disabled="loading" @click="submit">
            {{ loading ? '注册中...' : '注 册' }}
          </el-button>
        </el-form>
        <div class="foot">
          已有账号？
          <router-link :to="isMerchantReg ? '/merchant/login' : '/login'" class="link">去登录</router-link>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.captcha-box { min-width: 130px; height: 40px; border: 1px solid var(--mm-border); border-radius: var(--mm-radius-sm); background: var(--mm-bg-page); font-weight: 700; font-size: 16px; cursor: pointer; color: var(--mm-text-1); }
.auth-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background:
    radial-gradient(circle at 12% 8%, var(--mm-color-primary-soft) 0, transparent 42%),
    radial-gradient(circle at 88% 92%, var(--mm-color-gold-soft) 0, transparent 40%),
    var(--mm-bg-page);
  padding: var(--mm-space-5) var(--mm-space-4);
}

.auth-shell {
  display: flex;
  align-items: stretch;
  width: 100%;
  max-width: 920px;
  border-radius: var(--mm-radius-lg);
  overflow: hidden;
  background: var(--mm-bg-card);
  box-shadow: 0 18px 50px rgba(31, 31, 31, 0.14);
}

/* 左侧品牌面板 */
.auth-side {
  position: relative;
  flex: 1 1 380px;
  min-width: 0;
  overflow: hidden;
  padding: 46px 36px;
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
  gap: 8px;
  margin-bottom: 22px;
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
  margin: 0 0 12px;
  font-size: 32px;
  line-height: 1.3;
  font-weight: 800;
  letter-spacing: 1px;
  text-shadow: 0 2px 10px rgba(160, 40, 0, 0.2);
}

.as-desc {
  position: relative;
  z-index: 1;
  margin: 0 0 22px;
  font-size: var(--mm-font-sm);
  line-height: 1.7;
  opacity: 0.92;
  max-width: 280px;
}

.as-points {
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

.as-points li {
  display: flex;
  align-items: center;
  gap: 8px;
}

.as-points i {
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

.as-glow {
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.12);
  pointer-events: none;
}

.as-glow.g1 {
  width: 220px;
  height: 220px;
  right: -70px;
  top: -60px;
}

.as-glow.g2 {
  width: 140px;
  height: 140px;
  left: -40px;
  bottom: -50px;
}

.as-cat {
  position: absolute;
  right: 26px;
  bottom: 22px;
  width: 84px;
  height: 84px;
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
.auth-card {
  flex: 0 0 500px;
  width: 500px;
  max-width: 100%;
  padding: 34px 36px 28px;
  background: var(--mm-bg-card);
}

.brand {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.logo {
  width: 46px;
  height: 46px;
  border-radius: var(--mm-radius-md);
  background: var(--mm-gradient-primary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  flex-shrink: 0;
  box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.25);
}

.name {
  font-size: var(--mm-font-lg);
  font-weight: 800;
  color: var(--mm-text-1);
}

.hint {
  margin-top: var(--mm-space-1);
  line-height: 1.5;
  font-size: var(--mm-font-xs);
}

.role-group {
  width: 100%;
}

.form-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: var(--mm-space-3);
}

.submit {
  width: 100%;
  height: 46px;
  margin-top: var(--mm-space-1);
  font-size: var(--mm-font-md);
  font-weight: 700;
  border-radius: var(--mm-radius-pill);
}

.foot {
  margin-top: var(--mm-space-4);
  text-align: center;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
}

.link {
  color: var(--mm-color-primary);
  font-weight: 600;
}

@media (max-width: 860px) {
  .auth-side {
    display: none;
  }

  .auth-shell {
    max-width: 480px;
  }

  .auth-card {
    flex: 1 1 auto;
    width: 100%;
    padding: 28px 22px 24px;
  }
}

@media (max-width: 480px) {
  .auth-page {
    align-items: flex-start;
    padding: 4vh var(--mm-space-3) var(--mm-space-5);
  }

  .auth-card {
    padding: 24px 16px 22px;
  }

  .form-row {
    grid-template-columns: 1fr;
    gap: 0;
  }
}
</style>

