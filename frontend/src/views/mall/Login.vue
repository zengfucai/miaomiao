<script setup>
import { reactive, ref } from 'vue'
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

async function submit () {
  await formRef.value.validate()
  loading.value = true
  try {
    await store.login(form)
    ElMessage.success('登录成功')
    await store.fetchMerchant()
    if (store.hasPermission('admin:overview:view')) {
      router.push(route.query.redirect || '/admin')
    } else if (store.isMerchant) {
      router.push(route.query.redirect || '/merchant/shops')
    } else {
      router.push(route.query.redirect || '/')
    }
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-card">
      <div class="brand">
        <span class="logo">🐱</span>
        <div>
          <div class="name">喵喵购物</div>
          <div class="mm-muted">MiaoMiao Shopping</div>
        </div>
      </div>
      <h2 class="heading">欢迎回来</h2>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="请输入用户名" size="large" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" size="large" />
        </el-form-item>
        <el-button type="primary" size="large" class="submit" :loading="loading" @click="submit">登 录</el-button>
      </el-form>
      <div class="foot">
        还没有账号？
        <router-link to="/register" class="link">立即注册</router-link>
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

.auth-card {
  width: 100%;
  max-width: 400px;
  background: #fff;
  border: 1px solid rgba(255, 255, 255, 0.8);
  border-radius: 20px;
  padding: 36px 32px;
  box-shadow: 0 18px 50px rgba(255, 107, 53, 0.12);
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 24px;
}

.logo {
  font-size: 40px;
}

.name {
  font-size: 22px;
  font-weight: 700;
}

.heading {
  margin: 0 0 20px;
  font-size: 18px;
}

.submit {
  width: 100%;
  height: 46px;
  margin-top: 8px;
  font-size: 16px;
  font-weight: 600;
  border-radius: 12px;
}

.foot {
  margin-top: 18px;
  text-align: center;
  font-size: 14px;
  color: var(--mm-text-secondary);
}

.link {
  color: var(--mm-primary);
  font-weight: 600;
}

@media (max-width: 480px) {
  .auth-page {
    align-items: flex-start;
    padding: 12vh 16px 24px;
  }

  .auth-card {
    padding: 28px 22px;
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