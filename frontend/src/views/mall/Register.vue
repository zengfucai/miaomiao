<script setup>
import { computed, reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '../../api'

const router = useRouter()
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
  email: ''
})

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
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }]
}

const isMerchantReg = computed(() => form.roleType === 'MERCHANT')

async function submit () {
  if (loading.value) return
  try {
    await formRef.value.validate()
  } catch (e) {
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
      roleType: form.roleType
    })
    ElMessage.success(isMerchantReg.value ? '商家账号注册成功，请登录' : '注册成功，请登录')
    router.push(isMerchantReg.value ? '/merchant/login' : '/login')
  } catch (e) {
    ElMessage.error(e?.message || '注册失败，请稍后再试')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-card">
      <div class="brand">
        <span class="logo" aria-hidden="true">🐱</span>
        <div>
          <div class="name">加入喵喵购物</div>
          <div class="mm-muted">{{ isMerchantReg ? '创建商家账号，入驻审核后开启经营' : '创建买家账号，开启喵喵购物之旅' }}</div>
        </div>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="注册身份">
          <el-radio-group v-model="form.roleType">
            <el-radio-button value="BUYER">我是买家</el-radio-button>
            <el-radio-button value="MERCHANT">我是商家</el-radio-button>
          </el-radio-group>
          <div class="mm-muted hint">商家注册后还需提交入驻资料并通过平台审核，才能开启经营权限。</div>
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
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="form.nickname" placeholder="选填，默认同用户名" size="large" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" placeholder="选填" size="large" />
        </el-form-item>
        <el-form-item label="邮箱" prop="email">
          <el-input v-model="form.email" placeholder="选填" size="large" />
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
  padding: var(--mm-space-5) var(--mm-space-4);
}

.auth-card {
  width: 100%;
  max-width: 440px;
  background: var(--mm-bg-card);
  border: 1px solid var(--mm-border);
  border-radius: var(--mm-radius-md);
  padding: var(--mm-space-5);
  box-shadow: var(--mm-shadow-2);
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

.hint {
  margin-top: var(--mm-space-1);
  line-height: 1.5;
  font-size: var(--mm-font-xs);
}

.submit {
  width: 100%;
  height: var(--mm-control-h);
  margin-top: var(--mm-space-2);
  font-size: var(--mm-font-md);
  font-weight: 600;
  border-radius: var(--mm-radius-sm);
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

@media (max-width: 480px) {
  .auth-page {
    align-items: flex-start;
    padding: 5vh var(--mm-space-4) var(--mm-space-5);
  }

  .auth-card {
    padding: var(--mm-space-5) var(--mm-space-4);
  }
}
</style>