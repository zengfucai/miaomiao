<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { qaApi } from '../../api'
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
    const data = await qaApi.shopList(shopId, { ...query })
    list.value = data.list || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error(e.message || '问答加载失败')
  } finally {
    loading.value = false
  }
}

async function answer (row) {
  const { value } = await ElMessageBox.prompt(
    `商品：${row.productName || '—'}\n问题：${row.question}`,
    '回复买家提问',
    {
      inputType: 'textarea',
      inputValue: row.answer || '',
      inputValidator: (v) => (v && v.trim().length >= 2 ? true : '回复至少填写 2 个字')
    }
  )
  await qaApi.answer(shopId, row.id, { answer: value.trim() })
  ElMessage.success('回复已发布')
  await load()
}

function statusText (row) {
  if (row.hidden) return '问题已隐藏'
  if (row.answerHidden) return '回复已隐藏'
  if (!row.answer) return '待回复'
  return '已回复'
}

onMounted(load)
</script>

<template>
  <div class="mm-card">
    <div class="qa-head">
      <div>
        <h2 class="mm-title">商品问答</h2>
        <div class="mm-muted">买家提问发布即展示；命中敏感词会自动隐藏并进入平台异常清单。回复买家后会在商品页展示。</div>
      </div>
      <div>
        <el-button @click="router.push(`/merchant/shops/${shopId}`)">返回店铺</el-button>
        <el-button type="primary" @click="router.push(`/merchant/shops/${shopId}/products`)">商品管理</el-button>
      </div>
    </div>

    <div class="mm-toolbar">
      <el-select v-model="query.status" placeholder="全部问答" clearable style="width:140px" @change="query.page = 1; load()">
        <el-option label="待回复" value="UNANSWERED" />
        <el-option label="已隐藏" value="HIDDEN" />
      </el-select>
      <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
    </div>

    <MmSkeleton v-if="loading" type="list" :count="4" />
    <template v-else>
      <el-table :data="list" empty-text="暂无商品问答">
        <el-table-column prop="productName" label="商品" min-width="180" show-overflow-tooltip />
        <el-table-column prop="question" label="买家提问" min-width="260" show-overflow-tooltip />
        <el-table-column prop="answer" label="商家回复" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">{{ row.answer || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.hidden || row.answerHidden ? 'danger' : (row.answer ? 'success' : 'warning')">
              {{ statusText(row) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="提问时间" width="160" />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="row.hidden" @click="answer(row)">
              {{ row.answer ? '修改回复' : '回复' }}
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
.qa-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 14px; }
.mm-muted { font-size: 12px; color: var(--mm-text-3); margin-top: 4px; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }
</style>
