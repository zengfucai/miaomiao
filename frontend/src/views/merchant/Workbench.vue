<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { merchantApi } from '../../api'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const router = useRouter()
const loading = ref(false)
const creating = ref(false)
const dialogVisible = ref(false)
const shops = ref([])
const formRef = ref()
const form = reactive({
  shopName: '',
  logoUrl: '',
  bannerUrl: '',
  announcement: '',
  description: ''
})
const rules = {
  shopName: [{ required: true, message: '请输入店铺名称', trigger: 'blur' }]
}

const statusMap = {
  PENDING: { label: '待审核', type: 'warning' },
  OPEN: { label: '营业中', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
  SUSPENDED: { label: '已暂停', type: 'danger' },
  CLOSED: { label: '已关闭', type: 'info' }
}

const canCreateShop = computed(() => !!store.merchant && store.merchant.status === 'NORMAL')

async function load () {
  loading.value = true
  try {
    shops.value = await merchantApi.shops()
  } finally {
    loading.value = false
  }
}

function openCreate () {
  Object.assign(form, { shopName: '', logoUrl: '', bannerUrl: '', announcement: '', description: '' })
  dialogVisible.value = true
}

async function createShop () {
  await formRef.value.validate()
  creating.value = true
  try {
    await merchantApi.createShop(form)
    ElMessage.success('店铺已提交审核')
    dialogVisible.value = false
    await load()
    await store.fetchShops()
  } finally {
    creating.value = false
  }
}

onMounted(async () => {
  await Promise.all([store.fetchMerchant(), store.fetchShops(), load()])
})
</script>

<template>
  <div>
    <div class="mm-card">
      <div class="head">
        <div>
          <h2 class="mm-title">我的店铺</h2>
          <div class="mm-muted">
            当前商家主体：{{ store.merchant?.merchantName || '-' }}，一个账号可经营多家店铺
          </div>
        </div>
        <el-button type="primary" :disabled="!canCreateShop" @click="openCreate">创建店铺</el-button>
      </div>

      <div v-loading="loading">
        <el-empty v-if="!shops.length" description="还没有店铺，点击右上角创建第一家店铺吧" />
        <div v-else class="shop-grid">
          <div v-for="shop in shops" :key="shop.id" class="shop-card" @click="router.push(`/merchant/shops/${shop.id}`)">
            <div class="shop-head">
              <div class="shop-avatar">{{ shop.shopName.slice(0, 1) }}</div>
              <div class="shop-info">
                <div class="shop-name">{{ shop.shopName }}</div>
                <div class="mm-muted">{{ shop.shopType === 'SELF' ? '平台自营' : '第三方店铺' }} · {{ shop.identityName }}</div>
              </div>
            </div>
            <div class="shop-foot">
              <el-tag :type="statusMap[shop.status]?.type">{{ statusMap[shop.status]?.label || shop.status }}</el-tag>
              <span class="mm-muted">ID: {{ shop.id }}</span>
            </div>
            <el-alert
              v-if="shop.status === 'REJECTED' && shop.rejectReason"
              :title="`驳回原因：${shop.rejectReason}`"
              type="error"
              :closable="false"
              show-icon
              class="reject"
            />
          </div>
        </div>
      </div>
    </div>

    <el-dialog v-model="dialogVisible" title="创建店铺" width="520px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="店铺名称" prop="shopName">
          <el-input v-model="form.shopName" maxlength="100" placeholder="例如：小猫严选数码店" />
        </el-form-item>
        <el-form-item label="Logo 地址">
          <el-input v-model="form.logoUrl" placeholder="图片 URL（选填）" />
        </el-form-item>
        <el-form-item label="Banner 地址">
          <el-input v-model="form.bannerUrl" placeholder="图片 URL（选填）" />
        </el-form-item>
        <el-form-item label="店铺公告">
          <el-input v-model="form.announcement" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
        <el-form-item label="店铺简介">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="1000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createShop">提交审核</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 8px;
}

.head .mm-title {
  margin-bottom: 6px;
}

.shop-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 16px;
  margin-top: 16px;
}

.shop-card {
  border: 1px solid transparent;
  border-radius: var(--mm-radius-lg);
  padding: 18px;
  cursor: pointer;
  transition: all 0.2s;
  background: #fff;
  box-shadow: var(--mm-shadow-1);
}

.shop-card:hover {
  border-color: var(--mm-primary-7);
  box-shadow: var(--mm-shadow-hover);
  transform: translateY(-3px);
}

.shop-head {
  display: flex;
  gap: 12px;
  align-items: center;
}

.shop-avatar {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: var(--mm-gradient-primary);
  box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.24);
  color: var(--mm-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  font-weight: 700;
  flex-shrink: 0;
}

.shop-name {
  font-weight: 600;
  font-size: 16px;
  margin-bottom: 4px;
}

.shop-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 16px;
}

.reject {
  margin-top: 10px;
}
</style>