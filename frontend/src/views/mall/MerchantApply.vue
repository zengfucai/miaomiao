<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { merchantApi } from '../../api'
import { useUserStore } from '../../stores/user'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const store = useUserStore()
const loading = ref(true)
const loaded = ref(false)
const submitting = ref(false)
const merchant = ref(null)
const applications = ref([])
const formRef = ref()

const form = reactive({
  merchantName: '',
  merchantType: 'INDIVIDUAL',
  contactName: '',
  contactPhone: '',
  licenseNo: '',
  licenseImage: '',
  description: ''
})

const rules = {
  merchantName: [{ required: true, message: '请输入商家名称', trigger: 'blur' }],
  contactName: [{ required: true, message: '请输入联系人', trigger: 'blur' }],
  contactPhone: [
    { required: true, message: '请输入联系电话', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }
  ]
}

const statusMap = {
  PENDING: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已通过', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' }
}

async function load () {
  loading.value = true
  try {
    const [m, apps] = await Promise.all([
      merchantApi.my().catch(() => null),
      merchantApi.applications()
    ])
    merchant.value = m
    applications.value = apps || []
  } finally {
    loading.value = false
    loaded.value = true
  }
}

async function submit () {
  await formRef.value.validate()
  submitting.value = true
  try {
    await merchantApi.apply(form)
    ElMessage.success('入驻申请已提交，请等待平台审核')
    await load()
    await store.fetchMerchant()
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="mm-page">
    <div class="apply-wrap">
      <aside class="apply-aside">
        <div class="as-eyebrow">MIAOMIAO MERCHANT</div>
        <h1>开店好生意<br>从喵喵购物开始</h1>
        <p>免费入驻，触达全平台买家，实体商品与虚拟商品都能卖。</p>
        <ul>
          <li>0 元开店 · 平台审核</li>
          <li>多店铺统一工作台</li>
          <li>订单、售后、财务一站式管理</li>
        </ul>
        <router-link to="/merchant/login" class="as-login">已有商家账号？去登录 →</router-link>
      </aside>
      <div class="mm-card" v-loading="loading">
      <h2 class="mm-title">商家入驻</h2>
      <MmSkeleton v-if="!loaded" type="list" :count="4" />

      <el-result
        v-else-if="merchant && merchant.status === 'NORMAL'"
        icon="success"
        title="您已完成商家入驻"
        :sub-title="`商家主体：${merchant.merchantName}（${merchant.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体'}）`"
      >
        <template #extra>
          <el-button type="primary" @click="$router.push('/merchant/shops')">下一步：进入商家工作台创建店铺</el-button>
        </template>
      </el-result>

      <template v-else-if="loaded">
        <el-alert
          v-if="applications.length && applications[0].status === 'PENDING'"
          title="您有一条入驻申请正在审核中，请耐心等待平台处理。"
          type="warning"
          :closable="false"
          show-icon
          class="mb16"
        />

        <el-form v-if="!(applications.length && applications[0].status === 'PENDING')" ref="formRef" :model="form" :rules="rules" label-width="110px" class="apply-form">
          <el-form-item label="商家名称" prop="merchantName">
            <el-input v-model="form.merchantName" placeholder="展示给买家的经营主体名称" maxlength="100" />
          </el-form-item>
          <el-form-item label="主体类型">
            <el-radio-group v-model="form.merchantType">
              <el-radio value="INDIVIDUAL">个人 / 个体工商户</el-radio>
              <el-radio value="ENTERPRISE">企业</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="联系人" prop="contactName">
            <el-input v-model="form.contactName" maxlength="50" />
          </el-form-item>
          <el-form-item label="联系电话" prop="contactPhone">
            <el-input v-model="form.contactPhone" maxlength="11" placeholder="11位手机号" />
          </el-form-item>
          <el-form-item label="证件号">
            <el-input v-model="form.licenseNo" placeholder="营业执照号 / 身份证号（选填）" maxlength="64" />
          </el-form-item>
          <el-form-item label="资质说明">
            <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="简单介绍经营范围" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="submitting" @click="submit">提交入驻申请</el-button>
          </el-form-item>
        </el-form>

        <template v-if="applications.length">
          <el-divider content-position="left">申请记录</el-divider>
          <el-table :data="applications" size="small">
            <el-table-column prop="merchantName" label="商家名称" min-width="140" />
            <el-table-column prop="merchantType" label="类型" width="110">
              <template #default="{ row }">{{ row.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="statusMap[row.status]?.type">{{ statusMap[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="rejectReason" label="驳回原因" min-width="160" />
            <el-table-column prop="createdAt" label="提交时间" width="170" />
          </el-table>
        </template>
      </template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.apply-wrap { display: grid; grid-template-columns: 320px minmax(0, 1fr); gap: var(--mm-space-4); max-width: 1000px; margin: 0 auto; align-items: start; }
.apply-aside { position: sticky; top: 144px; min-height: 460px; border-radius: var(--mm-radius-lg); padding: 34px 28px; background: var(--mm-gradient-primary); color: #fff; box-shadow: 0 12px 26px rgba(140, 40, 0, 0.2); display: flex; flex-direction: column; }
.as-eyebrow { font-size: var(--mm-font-xs); letter-spacing: 1.5px; opacity: 0.82; font-weight: 700; }
.apply-aside h1 { font-size: 28px; line-height: 1.35; margin: 18px 0 12px; font-weight: 800; }
.apply-aside p { margin: 0 0 22px; font-size: var(--mm-font-sm); line-height: 1.8; opacity: 0.92; }
.apply-aside ul { list-style: none; margin: 0 0 28px; padding: 0; display: flex; flex-direction: column; gap: 12px; font-size: var(--mm-font-sm); }
.apply-aside li { display: flex; align-items: center; gap: 8px; }
.apply-aside li::before { content: "✓"; width: 20px; height: 20px; border-radius: 50%; background: rgba(255, 255, 255, 0.22); display: inline-flex; align-items: center; justify-content: center; font-size: 12px; flex-shrink: 0; }
.as-login { margin-top: auto; display: inline-flex; align-items: center; justify-content: center; min-height: var(--mm-control-h-pc); padding: 0 var(--mm-space-4); border-radius: var(--mm-radius-pill); background: rgba(255, 255, 255, 0.94); color: var(--mm-color-primary); font-weight: 700; font-size: var(--mm-font-sm); }
.mb16 {
  margin-bottom: 16px;
}

.apply-form {
  max-width: 620px;
}

@media (max-width: 860px) {
  .apply-wrap { grid-template-columns: 1fr; }
  .apply-aside { position: static; min-height: 0; padding: 24px 20px; }
  .apply-aside h1 { font-size: 22px; margin: 12px 0 8px; }
}
@media (max-width: 600px) {
  .apply-form :deep(.el-form-item__label) {
    width: 88px !important;
  }
}
</style>