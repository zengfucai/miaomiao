<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { merchantApi } from '../../api'
import { uploadImageFile } from '../../utils/upload'
import { resolveFileUrl } from '../../config'
import { formatTime } from '../../utils/format'
import { useUserStore } from '../../stores/user'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const store = useUserStore()
const loading = ref(true)
const loaded = ref(false)
const submitting = ref(false)
const agreed = ref(false)
const licenseUploading = ref(false)
const logoUploading = ref(false)
const merchant = ref(null)
const applications = ref([])
const formRef = ref()

const currentStep = computed(() => {
  if (merchant.value?.status === 'NORMAL') return 3
  if (applications.value[0]?.status === 'PENDING') return 2
  if (form.licenseNo && form.licenseImage) return 1
  return 0
})
const steps = ['填资料', '传资质', '资质核验 / 异常复核']

const form = reactive({
  merchantName: '',
  merchantType: 'INDIVIDUAL',
  contactName: '',
  contactPhone: '',
  shopName: '',
  shopLogo: '',
  licenseNo: '',
  licenseImage: '',
  description: ''
})

const rules = {
  merchantName: [{ required: true, message: '请输入商家名称', trigger: 'blur' }],
  shopName: [
    { required: true, message: '请输入店铺名称', trigger: 'blur' },
    { min: 2, max: 60, message: '店铺名称需为 2~60 个字', trigger: 'blur' }
  ],
  shopLogo: [{ required: true, message: '请上传店铺 Logo', trigger: 'change' }],
  contactName: [{ required: true, message: '请输入联系人', trigger: 'blur' }],
  contactPhone: [
    { required: true, message: '请输入联系电话', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }
  ],
  licenseNo: [
    { required: true, message: '请填写统一社会信用代码或身份证号', trigger: 'blur' },
    { pattern: /^[0-9A-Za-z]{18}$/, message: '证件号应为 18 位数字/字母', trigger: 'blur' }
  ],
  licenseImage: [{ required: true, message: '请上传营业执照或身份证照片', trigger: 'change' }]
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

async function uploadLicense (options) {
  licenseUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    form.licenseImage = url
    formRef.value?.validateField('licenseImage').catch(() => {})
    ElMessage.success('资质图片上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || '图片上传失败，请重试')
    options.onError?.(e)
  } finally {
    licenseUploading.value = false
  }
}

async function uploadShopLogo (options) {
  logoUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    form.shopLogo = url
    formRef.value?.validateField('shopLogo').catch(() => {})
    ElMessage.success('店铺 Logo 上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || 'Logo 上传失败，请重试')
    options.onError?.(e)
  } finally {
    logoUploading.value = false
  }
}

async function submit () {
  if (submitting.value) return
  await formRef.value.validate()
  if (!/^(\/|https?:\/\/)/.test(String(form.licenseImage || '')) || String(form.licenseImage).includes('[object')) {
    ElMessage.error('资质图片地址无效，请重新上传后再提交')
    return
  }
  if (!agreed.value) {
    ElMessage.warning('请先阅读并同意《商家入驻协议》')
    return
  }
  submitting.value = true
  try {
    const res = await merchantApi.apply(form)
    if (res?.status === 'PENDING') {
      ElMessage.warning('资料已提交，证件或资质照片需人工复核，店铺暂未开通')
    } else {
      ElMessage.success('系统预审已通过，店铺已自动开通')
    }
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
          <li>0 元开店 · 资质自动核验</li>
          <li>多店铺统一工作台</li>
          <li>订单、售后、财务一站式管理</li>
        </ul>
        <router-link to="/merchant/login" class="as-login">已有商家账号？去登录 →</router-link>
      </aside>
      <div class="mm-card" v-loading="loading">
      <h2 class="mm-title">商家入驻</h2>
      <div class="mm-steps-v2 apply-steps" aria-label="入驻步骤">
        <template v-for="(st, idx) in steps" :key="st">
          <span class="step" :class="{ active: currentStep === idx, done: currentStep > idx }"><b>{{ idx + 1 }}</b>{{ st }}</span>
          <span v-if="idx < steps.length - 1" class="sep"></span>
        </template>
      </div>
      <div class="review-sla">提交后系统按证件类型校验号码与资质照片：核验通过自动开店；证件存疑或资料不一致会转人工复核并说明原因。</div>
      <MmSkeleton v-if="!loaded" type="list" :count="4" />

      <el-result
        v-else-if="merchant && merchant.status === 'NORMAL'"
        icon="success"
        title="您已完成商家入驻"
        :sub-title="`商家主体：${merchant.merchantName}（${merchant.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体'}）`"
      >
        <template #extra>
          <el-button type="primary" @click="$router.push('/merchant/shops')">进入商家工作台管理店铺</el-button>
        </template>
      </el-result>

      <template v-else-if="loaded">
        <el-alert
          v-if="applications.length && applications[0].status === 'PENDING'"
          title="您的入驻申请正在审核中，店铺暂未开通（第二家店需单独审核）。"
          type="warning"
          :closable="false"
          show-icon
          class="mb16"
        >
          <template #default>证件号码或资质照片存疑时转人工复核，不会自动开店；审核结果以站内通知为准。</template>
        </el-alert>

        <el-form v-if="!(applications.length && applications[0].status === 'PENDING')" ref="formRef" :model="form" :rules="rules" label-width="110px" class="apply-form">
          <el-form-item label="商家名称" prop="merchantName">
            <el-input v-model="form.merchantName" placeholder="展示给买家的经营主体名称" maxlength="100" />
          </el-form-item>
          <el-form-item label="店铺名称" prop="shopName">
            <el-input v-model="form.shopName" placeholder="买家看到的店铺名称，提交后自动开店" maxlength="60" />
          </el-form-item>
          <el-form-item label="店铺 Logo" prop="shopLogo">
            <div class="license-upload">
              <el-upload :show-file-list="false" :http-request="uploadShopLogo" accept="image/*">
                <el-button :loading="logoUploading">上传店铺 Logo</el-button>
              </el-upload>
              <img v-if="form.shopLogo" :src="resolveFileUrl(form.shopLogo)" class="license-preview" alt="店铺 Logo 预览" />
              <span class="upload-tip">建议 1:1，清晰即可</span>
            </div>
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
          <el-form-item :label="form.merchantType === 'ENTERPRISE' ? '信用代码' : '身份证号'" prop="licenseNo">
            <el-input
              v-model="form.licenseNo"
              :placeholder="form.merchantType === 'ENTERPRISE' ? '18 位统一社会信用代码（与营业执照一致）' : '本人 18 位有效身份证号'"
              maxlength="18"
            />
            <div class="upload-tip">系统会校验号码格式与校验位；伪造、借用证件将被拒绝入驻并记录风险。</div>
          </el-form-item>
          <el-form-item label="资质上传" prop="licenseImage">
            <div class="license-upload">
              <el-upload :show-file-list="false" :http-request="uploadLicense" accept="image/*">
                <el-button :loading="licenseUploading">上传营业执照 / 身份证</el-button>
              </el-upload>
              <img v-if="form.licenseImage" :src="resolveFileUrl(form.licenseImage)" class="license-preview" alt="资质预览" />
              <span class="upload-tip">支持 JPG/PNG，建议清晰完整</span>
            </div>
          </el-form-item>
          <el-form-item label="资质说明">
            <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="简单介绍经营范围" />
          </el-form-item>
          <el-form-item>
            <el-checkbox v-model="agreed" class="agree-check">我已阅读并同意<router-link to="/merchant-agreement" target="_blank" class="agree-link">《商家入驻协议》</router-link>与平台经营规范</el-checkbox>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="submitting" :disabled="!agreed" @click="submit">提交入驻申请</el-button>
          </el-form-item>
        </el-form>

        <template v-if="applications.length">
          <el-divider content-position="left">申请记录</el-divider>
          <el-table :data="applications" size="small">
            <el-table-column prop="merchantName" label="商家名称" min-width="140" />
            <el-table-column prop="shopName" label="店铺名称" min-width="140" />
            <el-table-column prop="merchantType" label="类型" width="110">
              <template #default="{ row }">{{ row.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <MmStatusTag :value="row.status" />
              </template>
            </el-table-column>
            <el-table-column prop="rejectReason" label="驳回原因" min-width="160" />
            <el-table-column label="提交时间" width="170"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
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

.apply-steps { margin: 6px 0 10px; padding: 12px 14px; background: var(--mm-bg-subtle); border-radius: var(--mm-radius-md); }
.review-sla { margin-bottom: 16px; font-size: 12px; color: var(--mm-text-3); }
.apply-form :deep(.el-form-item__label) { width: 98px; justify-content: flex-start; text-align: left; padding-right: 12px; }
.license-upload { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.license-preview { width: 72px; height: 72px; object-fit: cover; border-radius: var(--mm-radius-sm); border: 1px solid var(--mm-border); }
.upload-tip { font-size: 12px; color: var(--mm-text-3); }
.agree-check { white-space: normal; height: auto; line-height: 1.5; }
.agree-link { color: var(--mm-color-primary); text-decoration: none; }

</style>
