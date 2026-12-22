<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '../../api'

const loading = ref(false)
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

    <el-table v-loading="loading" :data="loading ? [] : list" :empty-text="loading ? '加载中…' : '暂无数据'">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="merchantName" label="商家名称" min-width="140" />
      <el-table-column prop="applicantUsername" label="申请人" width="120" />
      <el-table-column label="主体类型" width="110">
        <template #default="{ row }">{{ row.merchantType === 'ENTERPRISE' ? '企业' : '个人/个体' }}</template>
      </el-table-column>
      <el-table-column prop="contactName" label="联系人" width="100" />
      <el-table-column prop="contactPhone" label="联系电话" width="130" />
      <el-table-column prop="licenseNo" label="证件号" min-width="150" />
      <el-table-column prop="description" label="说明" min-width="160" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="statusMap[row.status]?.type">{{ statusMap[row.status]?.label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="rejectReason" label="驳回原因" min-width="140" />
      <el-table-column prop="createdAt" label="提交时间" width="170" />
      <el-table-column label="操作" width="150" fixed="right">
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