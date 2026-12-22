<template>
  <div class="forbidden-page">
    <div class="forbidden-card">
      <div class="code">403</div>
      <h1>暂无访问权限</h1>
      <p>当前账号没有访问该页面的权限。如需开通，请联系超级管理员调整角色权限。</p>
      <div class="actions">
        <el-button type="primary" @click="$router.replace('/admin')">返回数据总览</el-button>
        <el-button @click="$router.replace('/')">返回商城首页</el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.forbidden-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--mm-bg-page);
  padding: 24px;
}
.forbidden-card {
  max-width: 460px;
  width: 100%;
  text-align: center;
  background: var(--mm-bg-card);
  border-radius: 16px;
  box-shadow: var(--mm-shadow-2);
  padding: 40px 28px;
}
.code { font-size: 64px; font-weight: 800; color: var(--mm-color-primary); line-height: 1; }
h1 { margin: 16px 0 8px; font-size: 22px; color: var(--mm-text-1); }
p { margin: 0 0 24px; color: #666; line-height: 1.7; }
.actions { display: flex; justify-content: center; gap: 12px; flex-wrap: wrap; }
</style>