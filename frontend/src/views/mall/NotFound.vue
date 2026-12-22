<script setup>
import { useRouter } from 'vue-router'
const router = useRouter()
</script>

<template>
  <div style="min-height: 70vh; display: flex; align-items: center; justify-content: center; padding: 40px 16px">
    <div class="mm-card" style="max-width: 520px; width: 100%; text-align: center; padding: 48px 28px">
      <div style="font-size: 72px; font-weight: 800; color: #ff5000; line-height: 1">404</div>
      <h1 style="margin: 16px 0 8px; font-size: 24px">页面不存在</h1>
      <p class="mm-muted" style="margin-bottom: 24px">你访问的地址可能已失效或输入有误。</p>
      <el-button type="primary" size="large" round @click="router.push('/')">返回首页</el-button>
    </div>
  </div>
</template>