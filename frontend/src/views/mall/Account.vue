<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { userApi } from '../../api'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const profileRef = ref()
const pwdRef = ref()
const savingProfile = ref(false)
const savingPwd = ref(false)

const quickLinks = computed(() => {
  const items = [
    { label: '我的订单', desc: '查看订单与售后', icon: '📦', to: '/orders' },
    { label: '消息通知', desc: '交易与系统提醒', icon: '🔔', to: '/notifications' },
    { label: '在线聊天', desc: '联系商家沟通', icon: '💬', to: '/chat' },
    { label: '优惠券', desc: '领取与查看优惠', icon: '🎟️', to: '/coupons' },
    { label: '收货地址', desc: '管理常用地址', icon: '📍', to: '/addresses' },
    { label: '售后记录', desc: '退款退货进度', icon: '🛠️', to: '/aftersales' }
  ]
  if (store.isMerchant) {
    items.push({ label: '商家工作台', desc: '店铺与商品管理', icon: '🏪', to: '/merchant/shops' })
  }
  if (store.hasPermission('admin:overview:view')) {
    items.push({ label: '平台后台', desc: '运营与审核管理', icon: '⚙️', to: '/admin' })
  }
  return items
})

const profile = reactive({ nickname: '', phone: '', email: '' })
const pwd = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).{8,32}$/, message: '8-32位且同时包含字母和数字', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (r, v, cb) => (v !== pwd.newPassword ? cb(new Error('两次输入的密码不一致')) : cb()),
      trigger: 'blur'
    }
  ]
}

async function saveProfile () {
  savingProfile.value = true
  try {
    await userApi.updateProfile(profile)
    ElMessage.success('资料已更新')
    await store.fetchMe(true)
  } finally {
    savingProfile.value = false
  }
}

async function savePassword () {
  await pwdRef.value.validate()
  savingPwd.value = true
  try {
    await userApi.changePassword({ oldPassword: pwd.oldPassword, newPassword: pwd.newPassword })
    ElMessage.success('密码修改成功，请重新登录')
    await store.logout()
    location.href = '/login'
  } finally {
    savingPwd.value = false
  }
}

onMounted(async () => {
  await store.fetchMe(true)
  if (store.user) {
    profile.nickname = store.user.nickname || ''
    profile.phone = store.user.phone || ''
    profile.email = store.user.email || ''
  }
})
</script>

<template>
  <div class="mm-page">
    <div class="account-grid">
      <div class="mm-card side-card">
        <el-avatar :size="64" class="avatar">{{ (store.user?.nickname || store.user?.username || '喵').slice(0, 1) }}</el-avatar>
        <div class="uname">{{ store.user?.nickname || store.user?.username }}</div>
        <div class="mm-muted">@{{ store.user?.username }}</div>
        <div class="tags">
          <el-tag v-for="r in store.roles" :key="r" size="small" effect="plain">{{ r }}</el-tag>
        </div>
        <div class="mm-muted small">注册时间：{{ store.user?.createdAt || '-' }}</div>
      </div>

      <div>
        <div class="mm-card quick-card">
          <h2 class="mm-title">我的服务</h2>
          <div class="quick-links">
            <router-link v-for="link in quickLinks" :key="link.to" :to="link.to" class="quick-link">
              <span class="ql-icon">{{ link.icon }}</span>
              <span class="ql-text">
                <b>{{ link.label }}</b>
                <small>{{ link.desc }}</small>
              </span>
              <span class="ql-arrow">›</span>
            </router-link>
          </div>
        </div>

        <div class="mm-card">
          <h2 class="mm-title">个人资料</h2>
          <el-form :model="profile" label-width="80px" class="narrow-form">
            <el-form-item label="昵称">
              <el-input v-model="profile.nickname" maxlength="50" />
            </el-form-item>
            <el-form-item label="手机号">
              <el-input v-model="profile.phone" maxlength="11" />
            </el-form-item>
            <el-form-item label="邮箱">
              <el-input v-model="profile.email" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="savingProfile" @click="saveProfile">保存资料</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="mm-card">
          <h2 class="mm-title">修改密码</h2>
          <el-form ref="pwdRef" :model="pwd" :rules="pwdRules" label-width="90px" class="narrow-form">
            <el-form-item label="原密码" prop="oldPassword">
              <el-input v-model="pwd.oldPassword" type="password" show-password />
            </el-form-item>
            <el-form-item label="新密码" prop="newPassword">
              <el-input v-model="pwd.newPassword" type="password" show-password />
            </el-form-item>
            <el-form-item label="确认新密码" prop="confirmPassword">
              <el-input v-model="pwd.confirmPassword" type="password" show-password />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" plain :loading="savingPwd" @click="savePassword">修改密码</el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.account-grid {
  display: grid;
  grid-template-columns: 260px 1fr;
  gap: 16px;
  align-items: start;
}

.side-card {
  text-align: center;
  padding: 28px 20px;
}

.avatar {
  background: var(--mm-primary);
  color: #fff;
  font-size: 26px;
  font-weight: 600;
}

.uname {
  margin-top: 12px;
  font-size: 17px;
  font-weight: 600;
}

.tags {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 6px;
  margin: 14px 0;
}

.small {
  font-size: 12px;
}

.narrow-form {
  max-width: 460px;
}

.quick-links {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
  gap: 10px;
}

.quick-link {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  padding: 12px;
  border: 1px solid var(--mm-border);
  border-radius: 12px;
  background: #fbfcfd;
  transition: transform 0.18s ease, border-color 0.18s ease, background-color 0.18s ease;
}

.quick-link:hover {
  transform: translateY(-2px);
  border-color: rgba(255, 107, 53, 0.25);
  background: var(--mm-primary-soft);
}

.ql-icon {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  font-size: 19px;
  background: #fff;
  box-shadow: var(--mm-shadow-sm);
}

.ql-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.ql-text b {
  font-size: 14px;
  font-weight: 600;
}

.ql-text small {
  color: var(--mm-text-secondary);
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ql-arrow {
  color: #a0a7b3;
  font-size: 20px;
  line-height: 1;
}

@media (max-width: 768px) {
  .account-grid {
    grid-template-columns: 1fr;
  }

  .side-card {
    padding: 20px 16px;
  }

  .quick-links {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }

  .quick-link {
    padding: 10px 8px;
    gap: 8px;
  }

  .ql-icon {
    width: 34px;
    height: 34px;
    font-size: 17px;
  }

  .ql-text b {
    font-size: 13px;
  }

  .ql-text small {
    display: none;
  }

  .ql-arrow {
    display: none;
  }
}
</style>