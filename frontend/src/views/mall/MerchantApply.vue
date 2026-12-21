<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { merchantApi } from '../../api'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const loading = ref(false)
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
    <div class="mm-card" v-loading="loading">
      <h2 class="mm-title">商家入驻</h2>

      <el-result
        v-if="merchant && merchant.status === 'NORMAL'"
        icon="success"
        title="您已完成商家入驻"
        :sub-title="`商家主体：${merchant.merchantName}（${merchant.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体'}）`"
      >
        <template #extra>
          <el-button type="primary" @click="$router.push('/merchant/shops')">进入商家工作台</el-button>
        </template>
      </el-result>

      <template v-else>
        <el-alert
          v-if="applications.length && applications[0].status === 'PENDING'"
          title="您有一条入驻申请正在审核中，请耐心等待平台处理。"
          type="warning"
          :closable="false"
          show-icon
          class="mb16"
        />

        <el-form ref="formRef" :model="form" :rules="rules" label-width="110px" class="apply-form">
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
</template>

<style scoped>
.mb16 {
  margin-bottom: 16px;
}

.apply-form {
  max-width: 620px;
}

@media (max-width: 600px) {
  .apply-form :deep(.el-form-item__label) {
    width: 88px !important;
  }
}
</style>