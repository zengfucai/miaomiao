<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { freightApi } from '../../api'

const props = defineProps({ id: { type: String, required: true } })
const shopId = computed(() => Number(props.id))
const router = useRouter()

const loading = ref(false)
const list = ref([])
const dialogVisible = ref(false)
const editingId = ref(null)
const saving = ref(false)
const form = reactive({
  name: '',
  chargeType: 'PIECE',
  freeEnabled: false,
  freeAmount: 99,
  rules: []
})

const regionOptions = [
  { value: 'ALL', label: '默认（全国）' }, { value: 'GUANGDONG', label: '广东' }, { value: 'GUANGXI', label: '广西' },
  { value: 'ZHEJIANG', label: '浙江' }, { value: 'JIANGSU', label: '江苏' }, { value: 'SHANGHAI', label: '上海' },
  { value: 'BEIJING', label: '北京' }, { value: 'TIANJIN', label: '天津' }, { value: 'JIANGXI', label: '江西' },
  { value: 'HUNAN', label: '湖南' }, { value: 'HUBEI', label: '湖北' }, { value: 'FUJIAN', label: '福建' },
  { value: 'SHANDONG', label: '山东' }, { value: 'HENAN', label: '河南' }, { value: 'SICHUAN', label: '四川' },
  { value: 'CHONGQING', label: '重庆' }, { value: 'YUNNAN', label: '云南' }, { value: 'SHAANXI', label: '陕西' }
]
function regionList (row) { return !row.regionCodes || row.regionCodes === 'ALL' ? ['ALL'] : String(row.regionCodes).split(',') }
function setRegions (row, vals) { row.regionCodes = (vals || []).includes('ALL') ? 'ALL' : (vals || []).join(',') }
function emptyRule () {
  return {
    regionCodes: 'ALL',
    firstUnit: 1,
    firstPrice: 5,
    additionalUnit: 1,
    additionalPrice: 2,
    freeEnabled: false
  }
}

async function load () {
  loading.value = true
  try {
    list.value = await freightApi.list(shopId.value)
  } finally {
    loading.value = false
  }
}

function openCreate () {
  editingId.value = null
  Object.assign(form, {
    name: '',
    chargeType: 'PIECE',
    freeEnabled: false,
    freeAmount: 99,
    rules: [emptyRule()]
  })
  dialogVisible.value = true
}

function openEdit (row) {
  editingId.value = row.id
  Object.assign(form, {
    name: row.name,
    chargeType: row.chargeType,
    freeEnabled: !!row.freeEnabled,
    freeAmount: row.freeAmount,
    rules: row.rules.map((r) => ({ ...r }))
  })
  dialogVisible.value = true
}

function addRule () {
  form.rules.push(emptyRule())
}

function removeRule (idx) {
  form.rules.splice(idx, 1)
}

async function save () {
  if (!form.name.trim()) {
    ElMessage.warning('请填写模板名称')
    return
  }
  if (!form.rules.length) {
    ElMessage.warning('至少一条运费规则')
    return
  }
  if (form.rules.some((r) => !regionList(r).length)) { ElMessage.warning('每条规则至少要选择一个地区'); return }
  saving.value = true
  try {
    const payload = { ...form, name: form.name.trim() }
    if (payload.name.includes('包邮')) payload.rules = payload.rules.map((r) => ({ ...r, freeEnabled: true, firstPrice: 0, additionalPrice: 0 }))
    if (!payload.freeEnabled) payload.freeAmount = null
    if (editingId.value) {
      await freightApi.update(shopId.value, editingId.value, payload)
      ElMessage.success('运费模板已更新')
    } else {
      await freightApi.create(shopId.value, payload)
      ElMessage.success('运费模板已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function disable (row) {
  await ElMessageBox.confirm(`确定停用运费模板「${row.name}」吗？`, '提示', { type: 'warning' })
  await freightApi.disable(shopId.value, row.id)
  ElMessage.success('已停用')
  await load()
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <div class="mm-card">
      <div class="head">
        <div>
          <h2 class="mm-title">运费模板</h2>
          <div class="mm-muted">实体商品下单时按模板计算运费，需包含一条默认（ALL）规则</div>
        </div>
        <div>
          <el-button @click="router.push(`/merchant/shops/${shopId}`)">返回店铺</el-button>
          <el-button type="primary" @click="openCreate">新建运费模板</el-button>
        </div>
      </div>

      <el-table :data="list" size="small" scrollbar-always-on>
        <el-table-column prop="name" label="模板名称" min-width="140" />
        <el-table-column label="计费方式" width="100">
          <template #default="{ row }">{{ row.chargeType === 'WEIGHT' ? '按重量(克)' : '按件数' }}</template>
        </el-table-column>
        <el-table-column label="满额包邮" width="130">
          <template #default="{ row }">
            {{ row.freeEnabled ? `满 ${row.freeAmount} 元包邮` : '不启用' }}
          </template>
        </el-table-column>
        <el-table-column label="规则" min-width="260">
          <template #default="{ row }">
            <div v-for="r in row.rules" :key="r.id" class="rule-line">
              <el-tag size="small" :type="r.regionCodes === 'ALL' ? 'info' : 'warning'">
                {{ r.regionCodes === 'ALL' ? '默认（全国）' : r.regionCodes.split(',').map(c => regionOptions.find(o => o.value === c)?.label || c).join('、') }}
              </el-tag>
              首 {{ r.firstUnit }} {{ row.chargeType === 'WEIGHT' ? 'g' : '件' }} {{ r.firstPrice }} 元，
              续 {{ r.additionalUnit }} {{ row.chargeType === 'WEIGHT' ? 'g' : '件' }} {{ r.additionalPrice }} 元
              <span v-if="r.freeEnabled" class="free-tag">该地区包邮</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
              {{ row.status === 'ACTIVE' ? '启用' : '已停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="row.status === 'ACTIVE'" link type="danger" @click="disable(row)">停用</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="freight-cards">
        <div v-for="row in list" :key="row.id" class="freight-card">
          <div class="freight-card-head">
            <div class="freight-name">{{ row.name }}</div>
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
              {{ row.status === 'ACTIVE' ? '启用' : '已停用' }}
            </el-tag>
          </div>
          <div class="freight-meta">
            <span>{{ row.chargeType === 'WEIGHT' ? '按重量(克)' : '按件数' }}</span>
            <span>{{ row.freeEnabled ? `满 ${row.freeAmount} 元包邮` : '不启用满额包邮' }}</span>
          </div>
          <div class="freight-rules">
            <div v-for="r in row.rules" :key="r.id" class="rule-line">
              <el-tag size="small" :type="r.regionCodes === 'ALL' ? 'info' : 'warning'">
                {{ r.regionCodes === 'ALL' ? '默认（全国）' : r.regionCodes.split(',').map(c => regionOptions.find(o => o.value === c)?.label || c).join('、') }}
              </el-tag>
              首 {{ r.firstUnit }} {{ row.chargeType === 'WEIGHT' ? 'g' : '件' }} {{ r.firstPrice }} 元，
              续 {{ r.additionalUnit }} {{ row.chargeType === 'WEIGHT' ? 'g' : '件' }} {{ r.additionalPrice }} 元
              <span v-if="r.freeEnabled" class="free-tag">该地区包邮</span>
            </div>
          </div>
          <div class="freight-actions">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="row.status === 'ACTIVE'" link type="danger" @click="disable(row)">停用</el-button>
          </div>
        </div>
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑运费模板' : '新建运费模板'" width="760px">
      <el-form label-width="100px">
        <el-form-item label="模板名称">
          <el-input v-model="form.name" maxlength="100" />
        </el-form-item>
        <el-form-item label="计费方式">
          <el-radio-group v-model="form.chargeType">
            <el-radio value="PIECE">按件数</el-radio>
            <el-radio value="WEIGHT">按重量（克）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="满额包邮">
          <el-switch v-model="form.freeEnabled" />
          <el-input-number
            v-if="form.freeEnabled"
            v-model="form.freeAmount"
            :min="0"
            :precision="2"
            :step="10"
            style="margin-left: 12px"
          />
          <span v-if="form.freeEnabled" style="margin-left: 6px">元</span>
        </el-form-item>
        <el-form-item label="地区规则">
          <div style="width: 100%">
            <div v-for="(r, idx) in form.rules" :key="idx" class="rule-edit-row">
              <el-select :model-value="regionList(r)" multiple collapse-tags collapse-tags-tooltip placeholder="选择地区" style="width: 190px" @change="(v) => setRegions(r, v)">
                <el-option v-for="opt in regionOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
              <span>首</span>
              <el-input-number v-model="r.firstUnit" :min="1" size="small" style="width: 80px" />
              <span>单元</span>
              <el-input-number v-model="r.firstPrice" :min="0" :precision="2" size="small" style="width: 90px" />
              <span>元，续</span>
              <el-input-number v-model="r.additionalUnit" :min="1" size="small" style="width: 80px" />
              <span>单元</span>
              <el-input-number v-model="r.additionalPrice" :min="0" :precision="2" size="small" style="width: 90px" />
              <span>元</span>
              <el-checkbox v-model="r.freeEnabled">包邮</el-checkbox>
              <el-button v-if="form.rules.length > 1" link type="danger" @click="removeRule(idx)">删除</el-button>
            </div>
            <el-button size="small" @click="addRule">添加地区规则</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 16px;
}

.rule-line {
  line-height: 22px;
  margin-bottom: 4px;
  font-size: 12px;
  color: var(--mm-text-secondary);
}

.free-tag {
  color: var(--mm-primary);
  margin-left: 4px;
}

.rule-edit-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
  font-size: 13px;
}


.freight-cards { display: none; }
@media (max-width: 1000px) {
  .el-table { display: none; }
  .freight-cards { display: grid; gap: 10px; margin-top: 10px; }
  .freight-card {
    border: 1px solid var(--mm-border);
    border-radius: 12px;
    padding: 12px;
    background: var(--mm-bg-card);
  }
  .freight-card-head {
    display: flex;
    justify-content: space-between;
    gap: 8px;
    align-items: flex-start;
  }
  .freight-name { font-weight: 600; }
  .freight-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 6px 14px;
    margin-top: 6px;
    font-size: 12px;
    color: var(--mm-text-secondary);
  }
  .freight-rules { margin-top: 8px; font-size: 12px; }
  .freight-actions {
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px solid var(--mm-border);
  }
}

</style>