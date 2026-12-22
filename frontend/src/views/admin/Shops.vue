<script setup>
import { onMounted, reactive, ref } from 'vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '../../api'

const loading = ref(true)
const list = ref([])
const total = ref(0)
const query = reactive({ status: '', keyword: '', page: 1, size: 10 })

const statusMap = {
  PENDING: { label: '待审核', type: 'warning' },
  OPEN: { label: '营业中', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
  SUSPENDED: { label: '已暂停', type: 'danger' },
  CLOSED: { label: '已关闭', type: 'info' }
}

async function load () {
  loading.value = true
  try {
    const data = await adminApi.shops({ ...query })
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
  await ElMessageBox.confirm(`确定通过店铺「${row.shopName}」的开店审核吗？`, '审核确认', { type: 'warning' })
  await adminApi.approveShop(row.id)
  ElMessage.success('店铺已通过审核并开业')
  await load()
}

async function reject (row) {
  const { value } = await ElMessageBox.prompt('请输入驳回原因', '驳回开店申请', {
    inputValidator: (v) => (!!v && v.trim().length > 0 ? true : '驳回原因不能为空')
  })
  await adminApi.rejectShop(row.id, value)
  ElMessage.success('已驳回')
  await load()
}

async function changeStatus (row, status, label) {
  const reason = status === 'OPEN' ? '' : await ElMessageBox.prompt(`确定将店铺「${row.shopName}」设为${label}吗？请填写原因：`, '状态变更', {
    inputValidator: (v) => (!!v && v.trim().length > 0 ? true : '请填写原因')
  }).then((r) => r.value)
  await adminApi.updateShopStatus(row.id, status, reason)
  ElMessage.success('店铺状态已更新')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="mm-card">
    <h2 class="mm-title">店铺管理</h2>
    <div class="mm-toolbar">
      <el-input v-model="query.keyword" placeholder="店铺名称" clearable style="width: 200px" @keyup.enter="search" />
      <el-select v-model="query.status" placeholder="店铺状态" clearable style="width: 140px" @change="search">
        <el-option v-for="(v, k) in statusMap" :key="k" :label="v.label" :value="k" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
    </div>

    <MmSkeleton v-if="loading" type="list" :count="5" />
    <el-table v-else :data="list" empty-text="暂无数据">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="shopName" label="店铺名称" min-width="150" />
      <el-table-column prop="merchantName" label="商家主体" min-width="140" />
      <el-table-column label="类型" width="100">
        <template #default="{ row }">
          <el-tag :type="row.shopType === 'SELF' ? 'danger' : 'info'">{{ row.shopType === 'SELF' ? '平台自营' : '第三方' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusMap[row.status]?.type">{{ statusMap[row.status]?.label || row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="rejectReason" label="驳回/处理原因" min-width="140" />
      <el-table-column prop="createdAt" label="创建时间" width="170" />
      <el-table-column label="操作" width="200">
        <template #default="{ row }">
          <template v-if="row.status === 'PENDING'">
            <el-button link type="primary" @click="approve(row)">通过</el-button>
            <el-button link type="danger" @click="reject(row)">驳回</el-button>
          </template>
          <template v-else-if="row.shopType !== 'SELF'">
            <el-button v-if="row.status === 'OPEN'" link type="warning" @click="changeStatus(row, 'SUSPENDED', '暂停')">暂停</el-button>
            <el-button v-if="row.status === 'OPEN'" link type="danger" @click="changeStatus(row, 'CLOSED', '关闭')">关闭</el-button>
            <el-button v-if="row.status !== 'OPEN'" link type="success" @click="changeStatus(row, 'OPEN', '恢复营业')">恢复营业</el-button>
          </template>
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