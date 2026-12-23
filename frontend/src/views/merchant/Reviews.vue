<template>
  <div class="page">
    <div class="head page-head">
      <div>
        <h1 class="page-title">店铺评价管理</h1>
        <p class="mm-muted">查看买家评价并回复，提升店铺口碑</p>
      </div>
      <el-button @click="load">刷新</el-button>
    </div>
    <el-card shadow="never">
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="商品" min-width="200">
          <template #default="{ row }">
            <div class="pname">{{ row.spuName }}</div>
            <div class="sub">{{ row.skuCode }}</div>
          </template>
        </el-table-column>
        <el-table-column label="买家" prop="userName" width="120" />
        <el-table-column label="评分" width="140">
          <template #default="{ row }"><el-rate :model-value="row.rating" disabled /></template>
        </el-table-column>
        <el-table-column label="评价内容" min-width="240">
          <template #default="{ row }">
            <div>{{ row.content || '（未填写文字）' }}</div>
            <div v-if="row.reply" class="reply">商家回复：{{ row.reply }}</div>
          </template>
        </el-table-column>
        <el-table-column label="评价时间" width="160">
          <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openReply(row)">{{ row.reply ? '修改回复' : '回复' }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination background layout="total, prev, pager, next" :total="total" :page-size="size"
          :current-page="page" @current-change="(p) => { page = p; load() }" />
      </div>
    </el-card>

    <el-dialog v-model="dialog" :title="`回复评价 #${current?.id || ''}`" width="520px">
      <div class="quote">{{ current?.content || '（买家未填写文字评价）' }}</div>
      <div class="quick-replies">
        <el-button v-for="q in quickReplies" :key="q" size="small" @click="replyText = q">{{ q }}</el-button>
      </div>
      <el-input v-model="replyText" type="textarea" :rows="4" maxlength="1000" show-word-limit placeholder="请输入回复内容" />
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitReply">提交回复</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { shopOperationApi } from '../../api'

const props = defineProps({ id: { type: [String, Number], required: true } })
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const loading = ref(false)
const dialog = ref(false)
const saving = ref(false)
const current = ref(null)
const replyText = ref('')
const quickReplies = [
  '感谢您的支持，我们会继续努力！',
  '很抱歉给您带来不好的体验，已安排专人跟进处理。',
  '亲，商品已按订单发出，物流信息可在订单里查看哦。',
  '感谢反馈，已记录并优化，欢迎继续监督。'
]

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '-' }
async function load () {
  loading.value = true
  try {
    const res = await shopOperationApi.reviews(props.id, { page: page.value, size })
    list.value = res.list || []
    total.value = res.total || 0
  } catch (e) { ElMessage.error(e.message || '加载失败') }
  finally { loading.value = false }
}
function openReply (row) { current.value = row; replyText.value = row.reply || ''; dialog.value = true }
async function submitReply () {
  if (!replyText.value.trim()) return ElMessage.warning('请输入回复内容')
  saving.value = true
  try {
    await shopOperationApi.replyReview(props.id, current.value.id, replyText.value.trim())
    ElMessage.success('回复成功')
    dialog.value = false
    await load()
  } catch (e) { ElMessage.error(e.message || '回复失败') }
  finally { saving.value = false }
}
onMounted(load)
</script>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 16px; }
.head .page-title { margin: 0 0 6px; }
.head p { margin: 0; }
.pname { font-weight: 600; color: var(--mm-text-1); }
.sub { font-size: 12px; color: var(--mm-text-3); margin-top: 2px; }
.reply { margin-top: 6px; padding: 6px 10px; background: var(--mm-color-primary-softer); color: var(--mm-color-primary); border-radius: var(--mm-radius-sm); font-size: 13px; border-left: 3px solid var(--mm-primary-5); }
.pager { display: flex; justify-content: flex-end; margin-top: 16px; }
.quick-replies { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 10px; }
.quote { background: var(--mm-bg-page); border-radius: var(--mm-radius-md); padding: 10px 12px; color: var(--mm-text-2); margin-bottom: 12px; font-size: 13px; }
</style>