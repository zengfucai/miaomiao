<template>
  <div class="auth-page">
    <div class="auth-shell">
      <div class="auth-card" style="max-width: 480px; margin: 0 auto">
        <div class="brand" style="cursor: pointer" @click="$router.push('/')">
          <span class="logo" aria-hidden="true">🐱</span>
          <div><div class="name">喵喵购物</div><div class="mm-muted">找回密码</div></div>
        </div>
        <h2 class="heading">自助找回密码</h2>
        <p class="subtitle">请输入注册时绑定的用户名和手机号，核验通过后即可设置新密码。</p>
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" size="large" placeholder="请输入用户名" autocomplete="username" />
          </el-form-item>
          <el-form-item label="绑定手机号" prop="phone">
            <el-input v-model="form.phone" size="large" maxlength="11" placeholder="注册时填写的手机号" />
          </el-form-item>
          <el-form-item label="新密码" prop="newPassword">
            <el-input v-model="form.newPassword" type="password" show-password size="large" placeholder="8-32位，需包含字母和数字" autocomplete="new-password" />
          </el-form-item>
          <el-form-item label="确认新密码" prop="confirmPassword">
            <el-input v-model="form.confirmPassword" type="password" show-password size="large" placeholder="请再次输入新密码" autocomplete="new-password" />
          </el-form-item>
          <el-button type="primary" size="large" class="submit" :loading="loading" :disabled="loading" @click="submit">
            {{ loading ? '重置中...' : '重置密码' }}
          </el-button>
        </el-form>
        <div class="foot">
          <router-link to="/login" class="link">返回登录</router-link>
          <span class="mm-muted" style="margin-left: 12px">如手机号已更换，请联系平台客服处理</span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { authApi } from '../../api'

const router = useRouter()
const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', phone: '', newPassword: '', confirmPassword: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  phone: [
    { required: true, message: '请输入绑定手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }
  ],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).{8,32}$/, message: '8-32位且同时包含字母和数字', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== form.newPassword) callback(new Error('两次输入的密码不一致'))
        else callback()
      },
      trigger: 'blur'
    }
  ]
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
    await authApi.forgotPassword({
      username: form.username,
      phone: form.phone,
      newPassword: form.newPassword
    })
    ElMessage.success('密码已重置，请使用新密码登录')
    router.replace('/login')
  } catch (e) {
    ElMessage.error(e?.message || '重置失败，请检查填写信息')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: var(--mm-bg-page);
}
.auth-shell { width: 100%; }
.auth-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-2);
  padding: 32px;
}
.brand { display: flex; align-items: center; gap: 10px; margin-bottom: 20px; }
.logo {
  width: 40px; height: 40px; border-radius: var(--mm-radius-md);
  display: inline-flex; align-items: center; justify-content: center;
  background: var(--mm-gradient-primary); font-size: 22px;
}
.name { font-weight: 700; font-size: var(--mm-font-md); }
.heading { margin: 0 0 8px; font-size: 24px; }
.subtitle { margin: 0 0 20px; color: var(--mm-text-2); font-size: var(--mm-font-sm); line-height: 1.7; }
.submit { width: 100%; height: 44px; margin-top: 4px; }
.foot { margin-top: 16px; font-size: var(--mm-font-sm); }
.link { color: var(--mm-color-primary); font-weight: 600; }
</style>