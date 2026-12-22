<template>
  <div class="auth-page">
    <div class="auth-shell">
      <div class="auth-card" style="max-width: 460px; margin: 0 auto">
        <div class="brand" style="cursor: pointer" @click="$router.push('/')">
          <span class="logo" aria-hidden="true">🐱</span>
          <div><div class="name">喵喵购物</div><div class="mm-muted">找回密码</div></div>
        </div>
        <h2 class="heading">忘记密码</h2>
        <p class="subtitle">目前暂未开放在线自助重置密码，请联系平台客服或管理员协助重置，重置后请使用新密码登录。</p>
        <el-button type="primary" size="large" class="submit" @click="$router.push('/login')">返回登录</el-button>
        <div class="foot"><router-link to="/" class="link">返回首页</router-link></div>
      </div>
    </div>
  </div>
</template>