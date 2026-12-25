<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { adminCatalogApi } from '../../api'

const loading = ref(false)
const tree = ref([])
function childProductCount (row) {
  return (row.children || []).reduce((sum, c) => sum + Number(c.productCount || 0), 0)
}
function directProductCount (row) {
  return Math.max(0, Number(row.productCount || 0) - childProductCount(row))
}
const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)
const form = reactive({
  parentId: 0,
  parentName: '顶级分类',
  name: '',
  sort: 0,
  icon: '',
  commissionRate: null
})

async function load () {
  loading.value = true
  try {
    tree.value = await adminCatalogApi.categories()
  } finally {
    loading.value = false
  }
}

function openCreate (parent) {
  editingId.value = null
  Object.assign(form, {
    parentId: parent ? parent.id : 0,
    parentName: parent ? parent.name : '顶级分类',
    name: '',
    sort: 0,
    icon: '',
    commissionRate: null
  })
  dialogVisible.value = true
}

function openEdit (row) {
  editingId.value = row.id
  Object.assign(form, {
    parentId: row.parentId,
    parentName: row.parentId === 0 ? '顶级分类' : `父分类 #${row.parentId}`,
    name: row.name,
    sort: row.sort,
    icon: row.icon || '',
    commissionRate: row.commissionRate == null ? null : Number(row.commissionRate)
  })
  dialogVisible.value = true
}

async function save () {
  if (!form.name.trim()) return ElMessage.warning('请填写分类名称')
  saving.value = true
  try {
    const payload = {
      parentId: form.parentId,
      name: form.name.trim(),
      sort: form.sort,
      icon: form.icon,
      commissionRate: form.commissionRate
    }
    if (editingId.value) {
      await adminCatalogApi.updateCategory(editingId.value, { ...payload, status: undefined })
      ElMessage.success('分类已更新')
    } else {
      await adminCatalogApi.createCategory(payload)
      ElMessage.success('分类已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function toggleStatus (row) {
  const next = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  await adminCatalogApi.updateCategory(row.id, {
    name: row.name,
    sort: row.sort,
    icon: row.icon,
    commissionRate: row.commissionRate,
    status: next
  })
  ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="mm-card" v-loading="loading">
    <div class="head">
      <div>
        <h2 class="mm-title">商品分类</h2>
        <div class="mm-muted">最多三级分类；停用后商家发布商品时不可选，前台不展示</div>
      </div>
      <el-button type="primary" @click="openCreate(null)">新增顶级分类</el-button>
    </div>

    <el-table :data="tree" row-key="id" default-expand-all size="small">
      <el-table-column label="分类名称" min-width="240">
        <template #default="{ row }">
          <span class="cat-name" :class="{ parent: (row.children || []).length }">{{ row.name }}</span>
          <span class="cat-count" :title="`在售商品 ${row.productCount || 0} 件 = 直属 ${directProductCount(row)} 件 + 子分类 ${(row.children || []).length} 个（共 ${childProductCount(row)} 件）`">{{ row.productCount || 0 }}</span>
          <span v-if="(row.children || []).length" class="cat-split">= 直属 {{ directProductCount(row) }} + 子类 {{ childProductCount(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="level" label="层级" width="70" />
      <el-table-column prop="sort" label="排序" width="70" />
      <el-table-column label="佣金比例" width="100">
        <template #default="{ row }">{{ row.commissionRate == null ? '-' : row.commissionRate }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <MmStatusTag :value="row.status" :label="row.status === 'ACTIVE' ? '启用' : '停用'" :tone="row.status === 'ACTIVE' ? 'success' : 'neutral'" />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220">
        <template #default="{ row }">
          <el-button v-if="row.level < 3" link type="primary" @click="openCreate(row)">新增子分类</el-button>
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.status === 'ACTIVE' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑分类' : '新增分类'" width="480px">
      <el-form label-width="90px">
        <el-form-item label="上级分类">
          <span>{{ form.parentName }}</span>
        </el-form-item>
        <el-form-item label="分类名称">
          <el-input v-model="form.name" maxlength="50" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" />
        </el-form-item>
        <el-form-item label="佣金比例">
          <el-input-number v-model="form.commissionRate" :min="0" :max="1" :step="0.01" :precision="4" />
          <span class="mm-muted" style="margin-left: 8px">0~1，可留空</span>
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
  margin-bottom: 14px;
  gap: 12px;
}

.cat-name { font-weight: 500; }
.cat-name.parent { font-weight: 700; color: var(--mm-text-1); }
.cat-split { margin-left: 6px; color: var(--mm-text-3); font-size: 11px; }
.cat-count { display: inline-flex; align-items: center; justify-content: center; min-width: 18px; height: 18px; margin-left: 6px; padding: 0 5px; border-radius: 999px; background: var(--mm-bg-subtle); color: var(--mm-text-3); font-size: 11px; font-weight: 600; }
:deep(.el-table__expand-icon) { color: var(--mm-text-2); }

</style>