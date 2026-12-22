<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminApi } from '../../api'
import { resolveFileUrl } from '../../config'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { formatTime } from '../../utils/format'

const loading = ref(true)
const list = ref([])
const total = ref(0)
const query = reactive({ status: 'PENDING', page: 1, size: 10 })

const statusMap = {
  PENDING: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已通过', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' }
}

async function load () {
  loading.value = true
  try {
    const data = await adminApi.merchantApplications({ ...query })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function search () {
  query.page = 1
  load()
}

async function approve (row) {
  await ElMessageBox.confirm(`确定通过「${row.merchantName}」的入驻申请吗？通过后该用户将获得商家经营权限。`, '审核确认', { type: 'warning' })
  await adminApi.approveMerchant(row.id)
  ElMessage.success('已通过审核')
  await load()
}

async function reject (row) {
  const { value } = await ElMessageBox.prompt('请输入驳回原因', '驳回申请', {
    inputValidator: (v) => (!!v && v.trim().length > 0 ? true : '驳回原因不能为空')
  })
  await adminApi.rejectMerchant(row.id, value)
  ElMessage.success('已驳回')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="mm-card">
    <h2 class="mm-title">商家入驻审核</h2>
    <div class="mm-toolbar">
      <el-radio-group v-model="query.status" @change="search">
        <el-radio-button value="PENDING">待审核</el-radio-button>
        <el-radio-button value="APPROVED">已通过</el-radio-button>
        <el-radio-button value="REJECTED">已驳回</el-radio-button>
        <el-radio-button value="">全部</el-radio-button>
      </el-radio-group>
    </div>

    <MmSkeleton v-if="loading" type="list" :count="5" />
    <el-table v-else :data="list" empty-text="暂无数据">
      <el-table-column prop="id" label="ID" width="56" />
      <el-table-column prop="merchantName" label="商家名称" min-width="120" show-overflow-tooltip />
      <el-table-column prop="applicantUsername" label="申请人" width="100" show-overflow-tooltip />
      <el-table-column label="主体类型" width="88">
        <template #default="{ row }">{{ row.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体' }}</template>
      </el-table-column>
      <el-table-column prop="contactName" label="联系人" width="80" show-overflow-tooltip />
      <el-table-column prop="contactPhone" label="联系电话" width="112" />
      <el-table-column prop="licenseNo" label="证件号" min-width="130" show-overflow-tooltip />
      <el-table-column label="资质图片" width="90">
        <template #default="{ row }"><el-image v-if="row.licenseImage" :src="resolveFileUrl(row.licenseImage)" :preview-src-list="[resolveFileUrl(row.licenseImage)]" fit="cover" style="width:40px;height:40px;border-radius:6px" preview-teleported /><span v-else class="mm-muted">未上传</span></template>
      </el-table-column>
      <el-table-column prop="description" label="说明" min-width="140" show-overflow-tooltip />
      <el-table-column label="状态" width="82">
        <template #default="{ row }">
          <MmStatusTag :value="row.status" />
        </template>
      </el-table-column>
      <el-table-column prop="rejectReason" label="驳回原因" min-width="110" show-overflow-tooltip />
      <el-table-column label="提交时间" width="152"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
      <el-table-column label="操作" width="128">
        <template #default="{ row }">
          <template v-if="row.status === 'PENDING'">
            <el-button link type="primary" @click="approve(row)">通过</el-button>
            <el-button link type="danger" @click="reject(row)">驳回</el-button>
          </template>
          <span v-else class="mm-muted">已处理</span>
        </template>
      </el-table-column>
    </el-table>

    <div class="mm-pagination">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>
  </div>
</template>