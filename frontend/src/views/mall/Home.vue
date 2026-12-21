<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const router = useRouter()

const features = computed(() => [
  { icon: '🛍️', title: '多商家综合商城', desc: '平台自营 + 第三方商家入驻，一个购物车统一结算（商品模块建设中）' },
  { icon: '🏪', title: '商家独立经营', desc: '一个账号管理多家店铺，商品、订单、售后、结算独立运营' },
  { icon: '👥', title: '店铺团队协作', desc: '邀请员工加入店铺，按岗位分配商品、订单、发货、财务等精细权限' },
  { icon: '🔐', title: '平台分级管理', desc: '超级管理员、平台运营、平台财务权限相互隔离，操作全程可审计' }
])
</script>

<template>
  <div>
    <section class="hero">
      <div class="hero-inner">
        <div class="hero-badge">🐱 MiaoMiao Shopping</div>
        <h1>喵喵购物<br /><span>让好物与好店，都被认真对待</span></h1>
        <p class="hero-desc">多商家综合电商平台 · 实体商品与虚拟商品统一交易体系</p>
        <div class="hero-actions">
          <template v-if="!store.isLogin">
            <el-button type="primary" size="large" round @click="router.push('/register')">立即注册</el-button>
            <el-button size="large" round @click="router.push('/login')">登录账号</el-button>
          </template>
          <template v-else>
            <el-button type="primary" size="large" round @click="router.push('/account')">进入个人中心</el-button>
            <el-button size="large" round @click="router.push('/merchant/apply')">申请成为商家</el-button>
          </template>
        </div>
      </div>
    </section>

    <div class="mm-page">
      <div class="section-head">
        <h2>平台能力</h2>
        <span class="mm-muted">当前已完成阶段 1：账号、身份与权限体系</span>
      </div>
      <div class="feature-grid">
        <div v-for="f in features" :key="f.title" class="feature-card">
          <div class="feature-icon">{{ f.icon }}</div>
          <div class="feature-title">{{ f.title }}</div>
          <div class="feature-desc">{{ f.desc }}</div>
        </div>
      </div>

      <div class="mm-card progress-card">
        <div class="progress-head">
          <h3>平台建设进度</h3>
          <span class="mm-muted">按阶段逐步上线，所有页面连接真实后端数据</span>
        </div>
        <el-steps :active="1" align-center finish-status="success">
          <el-step title="账号与权限" description="已完成" />
          <el-step title="商品与库存" description="进行中" />
          <el-step title="商城前台与交易" description="待开发" />
          <el-step title="履约售后与财务" description="待开发" />
        </el-steps>
      </div>
    </div>
  </div>
</template>

<style scoped>
.hero {
  background: linear-gradient(135deg, #fff3ed 0%, #ffe1d2 45%, #ffd0ba 100%);
  padding: 72px 16px 64px;
}

.hero-inner {
  max-width: 1200px;
  margin: 0 auto;
}

.hero-badge {
  display: inline-block;
  background: rgba(255, 255, 255, 0.75);
  color: var(--mm-primary-dark);
  padding: 6px 14px;
  border-radius: 999px;
  font-weight: 600;
  font-size: 14px;
  margin-bottom: 18px;
}

h1 {
  margin: 0 0 14px;
  font-size: 42px;
  line-height: 1.25;
  color: #3a2318;
}

h1 span {
  font-size: 26px;
  font-weight: 500;
  color: #8a5a44;
}

.hero-desc {
  margin: 0 0 26px;
  color: #7a4e3b;
  font-size: 16px;
}

.hero-actions {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.section-head h2 {
  margin: 0;
  font-size: 22px;
}

.feature-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin-bottom: 24px;
}

.feature-card {
  background: #fff;
  border-radius: var(--mm-radius);
  padding: 22px 18px;
  box-shadow: 0 1px 4px rgba(31, 35, 41, 0.06);
  transition: transform 0.2s, box-shadow 0.2s;
}

.feature-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 10px 24px rgba(255, 107, 53, 0.12);
}

.feature-icon {
  font-size: 30px;
  margin-bottom: 12px;
}

.feature-title {
  font-weight: 600;
  margin-bottom: 8px;
}

.feature-desc {
  font-size: 13px;
  color: var(--mm-text-secondary);
  line-height: 1.6;
}

.progress-card {
  margin-top: 8px;
}

.progress-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 24px;
}

.progress-head h3 {
  margin: 0;
  font-size: 17px;
}

@media (max-width: 900px) {
  .feature-grid {
    grid-template-columns: repeat(2, 1fr);
  }

  h1 {
    font-size: 30px;
  }

  h1 span {
    font-size: 18px;
  }
}

@media (max-width: 560px) {
  .feature-grid {
    grid-template-columns: 1fr;
  }
}
</style>