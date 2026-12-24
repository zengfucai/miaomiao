<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { shopApi, appealApi } from '../../api'
import { uploadImageFile } from '../../utils/upload'
import { resolveFileUrl } from '../../config'
import { formatTime } from '../../utils/format'
import { useUserStore } from '../../stores/user'

const props = defineProps({ id: { type: String, required: true } })
const shopId = computed(() => Number(props.id))
const router = useRouter()
const store = useUserStore()

const loading = ref(false)
const shop = ref(null)
const appealVisible = ref(false)
const appealSubmitting = ref(false)
const appealForm = reactive({ targetType: 'SHOP', targetId: null, reason: '' })
const shopForm = reactive({ shopName: '', logoUrl: '', bannerUrl: '', announcement: '', description: '' })
const savingShop = ref(false)
const logoUploading = ref(false)
async function uploadLogo(options) {
  logoUploading.value = true
  try {
    const url = await uploadImageFile(options.file)
    shopForm.logoUrl = url
    ElMessage.success('店铺 Logo 上传成功')
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || 'Logo 上传失败')
    options.onError?.(e)
  } finally {
    logoUploading.value = false
  }
}

const staffList = ref([])
const roles = ref([])
const staffError = ref('')
const inviteVisible = ref(false)
const inviteForm = reactive({ username: '', roleCodes: [], title: '' })
const inviteSubmitting = ref(false)
const rolePresets = [
  { label: '商品运营', title: '商品运营', keywords: ['商品', '运营'] },
  { label: '订单客服', title: '订单客服', keywords: ['订单', '客服', '售后', '履约'] },
  { label: '财务', title: '财务', keywords: ['财务'] }
]

function applyRolePreset (preset) {
  const codes = roles.value
    .filter((r) => r.code !== 'SHOP_OWNER' && preset.keywords.some((k) => `${r.name}${r.code}`.includes(k)))
    .map((r) => r.code)
  if (!codes.length) return ElMessage.warning('未找到匹配的预设角色')
  inviteForm.roleCodes = codes
  inviteForm.title = preset.title
}

const statusMap = {
  PENDING: { label: '处理中', type: 'warning' },
  OPEN: { label: '营业中', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
  SUSPENDED: { label: '已暂停', type: 'danger' },
  CLOSED: { label: '已关闭', type: 'info' }
}

const staffStatusMap = {
  INVITED: { label: '待对方确认', type: 'warning' },
  ACTIVE: { label: '在职', type: 'success' },
  EXPIRED: { label: '已过期', type: 'info' },
  REJECTED: { label: '已拒绝', type: 'danger' },
  REMOVED: { label: '已移除', type: 'info' }
}

function invitedRoleLabel (row) {
  const label = String(row.roleNames || row.roleName || '店员')
  return label.includes('店主') || label.includes('负责人') ? '店主' : '店员'
}
function staffStatus (row) {
  return staffStatusMap[row.status] || { label: row.status, type: 'info' }
}

function inviteRemaining (row) {
  const seconds = Number(row.expiresInSeconds)
  if (Number.isFinite(seconds)) {
    const days = Math.ceil(seconds / 86400)
    return days > 0 ? `剩余 ${days} 天` : '已到期'
  }
  if (!row.expiresAt) return ''
  const days = Math.ceil((new Date(row.expiresAt).getTime() - Date.now()) / 86400000)
  if (!Number.isFinite(days)) return ''
  return days > 0 ? `剩余 ${days} 天` : '已到期'
}

// 店主拥有全部权限；店员按后端返回的权限集合判断（仅用于界面提示，最终由后端强制校验）
const isOwner = computed(() => shop.value?.identity === 'OWNER')
const identityText = computed(() => isOwner.value ? '店主' : '店员')
const has = (perm) => isOwner.value || store.hasPermission(perm)

async function load () {
  loading.value = true
  try {
    const detail = await shopApi.detail(shopId.value)
    shop.value = detail
    Object.assign(shopForm, {
      shopName: detail.shopName,
      logoUrl: detail.logoUrl || '',
      bannerUrl: detail.bannerUrl || '',
      announcement: detail.announcement || '',
      description: detail.description || ''
    })
    roles.value = await shopApi.roles(shopId.value).catch(() => [])
    await loadStaff()
  } catch (e) {
    router.replace('/merchant/shops')
  } finally {
    loading.value = false
  }
}

async function loadStaff () {
  staffError.value = ''
  try {
    staffList.value = await shopApi.staff(shopId.value)
  } catch (e) {
    staffList.value = []
    staffError.value = e.message || '无权限查看店员'
  }
}

function openAppeal () {
  appealForm.targetType = 'SHOP'
  appealForm.targetId = shopId.value
  appealForm.reason = ''
  appealVisible.value = true
}

async function submitAppeal () {
  if (appealForm.reason.trim().length < 10) return ElMessage.warning('请至少填写 10 个字的申诉理由')
  appealSubmitting.value = true
  try {
    await appealApi.submit(shopId.value, { ...appealForm, targetId: shopId.value })
    ElMessage.success('申诉已提交，平台会尽快处理')
    appealVisible.value = false
  } finally {
    appealSubmitting.value = false
  }
}

async function saveShop () {
  if (!shopForm.shopName.trim()) {
    ElMessage.warning('店铺名称不能为空')
    return
  }
  savingShop.value = true
  try {
    await shopApi.update(shopId.value, shopForm)
    ElMessage.success('店铺资料已保存')
    await load()
  } finally {
    savingShop.value = false
  }
}

async function openInvite (row = null) {
  inviteForm.username = row?.username || ''
  inviteForm.roleCodes = row?.roleCode && row.roleCode !== 'SHOP_OWNER' ? [row.roleCode] : []
  inviteForm.title = row?.title || ''
  inviteVisible.value = true
}

async function submitInvite () {
  if (inviteSubmitting.value) return
  if (!inviteForm.username.trim()) {
    ElMessage.warning('请输入用户名')
    return
  }
  if (!inviteForm.roleCodes.length) {
    ElMessage.warning('请至少选择一个角色')
    return
  }
  inviteSubmitting.value = true
  try {
    await shopApi.invite(shopId.value, { username: inviteForm.username.trim(), roleCodes: inviteForm.roleCodes, roleCode: inviteForm.roleCodes[0], title: inviteForm.title })
    ElMessage.success('邀请已发送，对方在个人中心确认后生效')
    inviteVisible.value = false
    await loadStaff()
  } finally {
    inviteSubmitting.value = false
  }
}

async function changeStaffRole (row, roleCode) {
  await shopApi.updateStaff(shopId.value, row.id, { roleCode })
  ElMessage.success('角色已更新')
  await loadStaff()
}

async function toggleStaff (row) {
  if (row.status !== 'ACTIVE') {
    openInvite(row)
    return
  }
  await ElMessageBox.confirm(`确定移除店员 ${row.nickname || row.username} 吗？`, '提示', { type: 'warning' })
  await shopApi.updateStaff(shopId.value, row.id, { status: 'REMOVED' })
  ElMessage.success('已移除')
  await loadStaff()
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <div class="mm-card">
      <div class="head">
        <div>
          <h2 class="mm-title">{{ shop?.shopName || '店铺详情' }}</h2>
          <div class="mm-muted">
            商家主体：{{ shop?.merchantName }} · 我的身份：{{ identityText }}
          </div>
        </div>
        <div class="shop-nav">
          <el-button v-if="has('shop:product:manage')" type="primary" @click="router.push(`/merchant/shops/${shopId}/products`)">商品管理</el-button>
          <el-button v-if="has('shop:product:manage')" @click="router.push(`/merchant/shops/${shopId}/qa`)">商品问答</el-button>
          <el-button v-if="has('shop:setting:manage')" @click="router.push(`/merchant/shops/${shopId}/freight`)">运费模板</el-button>
          <el-button v-if="has('shop:setting:manage')" @click="router.push(`/merchant/shops/${shopId}/reviews`)">评价管理</el-button>
          <el-button v-if="has('shop:setting:manage')" @click="router.push(`/merchant/shops/${shopId}/coupons`)">优惠券</el-button>
          <el-button v-if="has('shop:order:manage') || has('shop:ship:manage')" @click="router.push(`/merchant/shops/${shopId}/orders`)">订单履约</el-button>
          <el-button v-if="has('shop:aftersale:manage')" @click="router.push(`/merchant/shops/${shopId}/aftersales`)">售后处理</el-button>
          <el-button v-if="has('shop:finance:view') || has('shop:finance:operate')" @click="router.push(`/merchant/shops/${shopId}/finance`)">财务结算</el-button>
          <el-button v-if="has('shop:finance:view') || has('shop:finance:operate')" @click="router.push(`/merchant/shops/${shopId}/invoices`)">发票管理</el-button>
          <el-tag v-if="shop" :type="statusMap[shop.status]?.type" size="large">
            {{ statusMap[shop.status]?.label || shop.status }}
          </el-tag>
          <el-button v-if="shop && shop.status !== 'OPEN'" type="warning" plain @click="openAppeal">提交申诉</el-button>
        </div>
      </div>
      <el-alert
        v-if="shop?.status === 'REJECTED' && shop?.rejectReason"
        :title="`审核驳回原因：${shop.rejectReason}`"
        type="error"
        :closable="false"
        show-icon
        class="mb16"
      />
      <el-alert
        v-if="shop?.listingLimit"
        type="warning"
        :closable="false"
        show-icon
        class="mb16"
        :title="`店铺上架受限：当前最多在售 ${shop.listingLimit} 件`"
      >
        <div>原因：{{ shop.listingLimitReason || '店铺违规累计触发在售数量限制' }}</div>
        <div>解除方式：{{ shop.listingLimitRelease || '提交申诉，平台复核通过后解除；无自动到期' }}</div>
        <div v-if="shop.listingLimitSince">触发时间：{{ String(shop.listingLimitSince).replace('T', ' ').slice(0, 19) }}</div>
      </el-alert>
    </div>

    <div v-if="has('shop:setting:manage')" class="mm-card">
      <h3 class="sub-title">店铺资料</h3>
      <el-form :model="shopForm" label-width="96px" class="form">
        <el-form-item label="店铺名称">
          <el-input v-model="shopForm.shopName" :disabled="!has('shop:setting:manage')" maxlength="100" />
        </el-form-item>
        <el-form-item label="店铺 Logo">
          <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
            <el-upload :show-file-list="false" :http-request="uploadLogo" accept="image/*" :disabled="!has('shop:setting:manage')">
              <el-button size="small" :loading="logoUploading" :disabled="!has('shop:setting:manage')">上传 Logo</el-button>
            </el-upload>
            <img v-if="shopForm.logoUrl && !shopForm.logoUrl.includes('[object')" :src="resolveFileUrl(shopForm.logoUrl)" style="width:48px;height:48px;object-fit:cover;border-radius:8px;border:1px solid var(--mm-border)" alt="Logo 预览" />
            <span class="mm-muted" style="font-size:12px">建议 1:1 高清图片，JPG/PNG/WEBP ≤ 5MB</span>
          </div>
        </el-form-item>
        <el-form-item label="Banner 地址">
          <el-input v-model="shopForm.bannerUrl" :disabled="!has('shop:setting:manage')" />
        </el-form-item>
        <el-form-item label="店铺公告">
          <el-input v-model="shopForm.announcement" type="textarea" :rows="2" :disabled="!has('shop:setting:manage')" />
        </el-form-item>
        <el-form-item label="店铺简介">
          <el-input v-model="shopForm.description" type="textarea" :rows="3" :disabled="!has('shop:setting:manage')" />
        </el-form-item>
        <el-form-item v-if="has('shop:setting:manage')">
          <el-button type="primary" :loading="savingShop" @click="saveShop">保存修改</el-button>
        </el-form-item>
        <el-alert v-else title="你没有店铺设置权限，如需修改请联系店主授权。" type="info" :closable="false" />
      </el-form>
    </div>

    <div v-if="has('shop:staff:manage')" class="mm-card">
      <div class="staff-head">
        <h3 class="sub-title">店铺店员与权限</h3>
        <el-button v-if="has('shop:staff:manage')" type="primary" @click="openInvite()">邀请店员</el-button>
      </div>

      <el-alert
        title="邀请 7 天内有效；对方在「个人中心 - 店铺邀请」接受后才生效。拒绝或过期后需重新邀请。"
        type="info"
        :closable="false"
        show-icon
        class="staff-tip"
      />

      <el-alert v-if="staffError" :title="staffError" type="warning" :closable="false" show-icon />
      <el-table v-else :data="staffList" size="small" scrollbar-always-on>
        <el-table-column label="店员" min-width="118">
          <template #default="{ row }">
            <div>{{ row.nickname || row.username }}</div>
            <div class="mm-muted">@{{ row.username }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="title" label="岗位" width="96">
          <template #default="{ row }">{{ row.title || '-' }}</template>
        </el-table-column>
        <el-table-column label="角色（权限组）" min-width="142">
          <template #default="{ row }">
            <el-tag v-if="row.status === 'INVITED'" type="warning">
              {{ invitedRoleLabel(row) }} · 待确认
            </el-tag>
            <el-select
              v-else-if="has('shop:staff:manage') && row.roleCode !== 'SHOP_OWNER' && row.status === 'ACTIVE'"
              :model-value="row.roleCode"
              size="small"
              @change="(val) => changeStaffRole(row, val)"
            >
              <el-option v-for="r in roles" :key="r.code" :label="r.name" :value="r.code" :disabled="r.code === 'SHOP_OWNER'" />
            </el-select>
            <el-tag v-else>{{ row.roleName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="邀请时间" width="142">
          <template #default="{ row }">
            <div>{{ formatTime(row.invitedAt || row.createdAt) }}</div>
            <div v-if="row.status === 'INVITED' && row.expiresAt" class="mm-muted">{{ inviteRemaining(row) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="94">
          <template #default="{ row }">
            <el-tag :type="staffStatus(row).type">{{ staffStatus(row).label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="has('shop:staff:manage')" label="操作" width="92">
          <template #default="{ row }">
            <el-button v-if="row.roleCode !== 'SHOP_OWNER'" link type="primary" @click="toggleStaff(row)">
              {{ row.status === 'ACTIVE' ? '移除' : row.status === 'INVITED' ? '重发邀请' : '重新邀请' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="!staffError" class="staff-cards">
        <div v-for="row in staffList" :key="row.id" class="staff-card">
          <div class="staff-card-head">
            <div>
              <div class="staff-name">{{ row.nickname || row.username }}</div>
              <div class="mm-muted">@{{ row.username }}<template v-if="row.title"> · {{ row.title }}</template></div>
            </div>
            <el-tag :type="staffStatus(row).type">{{ staffStatus(row).label }}</el-tag>
          </div>
          <div class="staff-role">
            <el-tag v-if="row.status === 'INVITED'" type="warning">
              {{ invitedRoleLabel(row) }} · 待确认
            </el-tag>
            <el-select
              v-else-if="has('shop:staff:manage') && row.roleCode !== 'SHOP_OWNER' && row.status === 'ACTIVE'"
              :model-value="row.roleCode"
              size="small"
              @change="(val) => changeStaffRole(row, val)"
            >
              <el-option v-for="r in roles" :key="r.code" :label="r.name" :value="r.code" :disabled="r.code === 'SHOP_OWNER'" />
            </el-select>
            <el-tag v-else>{{ row.roleName }}</el-tag>
          </div>
          <div class="staff-time">
            {{ formatTime(row.invitedAt || row.createdAt) }}
            <span v-if="row.status === 'INVITED' && row.expiresAt"> · {{ inviteRemaining(row) }}</span>
          </div>
          <div class="staff-actions">
            <el-button v-if="row.roleCode !== 'SHOP_OWNER'" link type="primary" @click="toggleStaff(row)">
              {{ row.status === 'ACTIVE' ? '移除' : row.status === 'INVITED' ? '重发邀请' : '重新邀请' }}
            </el-button>
          </div>
        </div>
      </div>
    </div>

    <el-dialog v-model="inviteVisible" title="邀请店员加入店铺" width="460px">
      <el-form :model="inviteForm" label-width="80px">
        <el-form-item label="用户名">
          <el-input v-model="inviteForm.username" placeholder="对方在喵喵购物的注册用户名" />
        </el-form-item>
        <el-form-item label="角色预设">
          <el-button v-for="p in rolePresets" :key="p.label" size="small" @click="applyRolePreset(p)">{{ p.label }}</el-button>
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="inviteForm.roleCodes" multiple collapse-tags collapse-tags-tooltip placeholder="可同时选择多个角色" style="width: 100%">
            <el-option
              v-for="r in roles.filter((x) => x.code !== 'SHOP_OWNER')"
              :key="r.code"
              :label="r.name"
              :value="r.code"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="岗位名称">
          <el-input v-model="inviteForm.title" placeholder="选填，如：商品专员" maxlength="50" />
        </el-form-item>
      </el-form>
      <el-alert
        title="角色权限说明：商品运营=商品+库存；订单履约=订单+发货+售后+客服；店铺财务=财务查看+财务操作；客服=客服管理"
        type="info"
        :closable="false"
      />
      <template #footer>
        <el-button @click="inviteVisible = false">取消</el-button>
        <el-button type="primary" :loading="inviteSubmitting" @click="submitInvite">确认邀请</el-button>
      </template>
    </el-dialog>
  </div>
    <el-dialog v-model="appealVisible" title="店铺处置申诉" width="480px" append-to-body>
      <el-alert title="请写明被处置的情况和申诉理由，平台会复核后回复。" type="info" :closable="false" class="mb16" />
      <el-form label-position="top">
        <el-form-item label="申诉理由" required>
          <el-input v-model="appealForm.reason" type="textarea" :rows="5" maxlength="500" show-word-limit placeholder="例如：资质已更新，申请恢复营业" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="appealVisible = false">取消</el-button>
        <el-button type="primary" :loading="appealSubmitting" @click="submitAppeal">提交申诉</el-button>
      </template>
    </el-dialog>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}

.head .mm-title {
  margin-bottom: 6px;
}

.shop-nav {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.mb16 {
  margin-top: 12px;
}

.sub-title {
  margin: 0 0 16px;
  font-size: 16px;
}

.form {
  max-width: 640px;
}

.staff-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.staff-head .sub-title {
  margin: 0;
}

.staff-tip {
  margin-bottom: 12px;
}

.staff-cards { display: none; }
@media (max-width: 1000px) {
  .el-table { display: none; }
  .staff-cards { display: grid; gap: 10px; margin-top: 10px; }
  .staff-card {
    border: 1px solid var(--mm-border);
    border-radius: 12px;
    padding: 12px;
    background: var(--mm-bg-card);
  }
  .staff-card-head {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 8px;
  }
  .staff-name { font-weight: 600; }
  .staff-role, .staff-time { margin-top: 6px; font-size: 12px; }
  .staff-actions {
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px solid var(--mm-border);
  }
}
</style>
