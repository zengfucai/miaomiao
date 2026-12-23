<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { invoiceApi } from '../../api'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const props = defineProps({ id: { type: String, required: true } })
const router = useRouter()
const shopId = props.id
const loading = ref(true)
const list = ref([])
const total = ref(0)
const query = reactive({ status: '', page: 1, size: 20 })

async function load () {
  loading.value = true
  try {
    const data = await invoiceApi.list(shopId, { ...query })
    list.value = data.list || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error(e.message || '发票列表加载失败')
  } finally {
    loading.value = false
  }
}

async function issue (row) {
  const { value } = await ElMessageBox.prompt(
    `订单：${row.orderNo || '—'}\n抬头：${row.title}\n税号：${row.taxNo || '—'}\n邮箱：${row.email || '—'}\n金额：¥${Number(row.amount || 0).toFixed(2)}`,
    '回填发票号',
    {
      inputPlaceholder: '请输入已开具的发票号',
      inputValidator: (v) => (v && v.trim().length > 0 ? true : '发票号不能为空')
    }
  )
  await invoiceApi.issue(shopId, row.id, { invoiceNo: value.trim() })
  ElMessage.success('已标记开票，并通知买家')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="mm-card">
    <div class="head">
      <div>
        <h2 class="mm-title">发票管理</h2>
        <div class="mm-muted">买家下单填写抬头后，支付成功系统自动生成开票信息并开具电子发票，发票号即时回填；商家端保留完整开票记录，供财务核对。</div>
      </div>
      <div>
        <el-button @click="router.push(`/merchant/shops/${shopId}`)">返回店铺</el-button>
        <el-button type="primary" @click="router.push(`/merchant/shops/${shopId}/finance`)">财务结算</el-button>
      </div>
    </div>

    <div class="mm-toolbar">
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width:140px" @change="query.page = 1; load()">
        <el-option label="待开票" value="PENDING" />
        <el-option label="已开票" value="ISSUED" />
      </el-select>
      <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
    </div>

    <MmSkeleton v-if="loading" type="list" :count="4" />
    <template v-else>
      <el-table :data="list" empty-text="暂无开票申请">
        <el-table-column prop="orderNo" label="订单号" min-width="170" show-overflow-tooltip />
        <el-table-column prop="title" label="发票抬头" min-width="160" show-overflow-tooltip />
        <el-table-column prop="taxNo" label="税号" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.taxNo || '—' }}</template>
        </el-table-column>
        <el-table-column prop="email" label="接收邮箱" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ row.email || '—' }}</template>
        </el-table-column>
        <el-table-column label="金额" width="110">
          <template #default="{ row }">¥{{ Number(row.amount || 0).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ISSUED' ? 'success' : 'warning'">{{ row.status === 'ISSUED' ? '已开票' : '待开票' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="invoiceNo" label="发票号" min-width="140">
          <template #default="{ row }">{{ row.invoiceNo || '—' }}</template>
        </el-table-column>
        <el-table-column prop="createdAt" label="申请时间" width="160" />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="row.status === 'ISSUED'" @click="issue(row)">
              {{ row.status === 'ISSUED' ? '已开票' : '回填发票号' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination
          v-model:current-page="query.page"
          :page-size="query.size"
          :total="total"
          layout="prev, pager, next, total"
          @current-change="load"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 14px; }
.mm-muted { font-size: 12px; color: var(--mm-text-3); margin-top: 4px; max-width: 700px; line-height: 1.6; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }
</style>
