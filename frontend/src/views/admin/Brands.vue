<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { adminCatalogApi } from '../../api'

const loading = ref(false)
const list = ref([])
const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)
const form = reactive({ name: '', logoUrl: '', description: '' })

async function load () {
  loading.value = true
  try {
    list.value = await adminCatalogApi.brands()
  } finally {
    loading.value = false
  }
}

function openCreate () {
  editingId.value = null
  Object.assign(form, { name: '', logoUrl: '', description: '' })
  dialogVisible.value = true
}

function openEdit (row) {
  editingId.value = row.id
  Object.assign(form, { name: row.name, logoUrl: row.logoUrl || '', description: row.description || '' })
  dialogVisible.value = true
}

async function save () {
  if (!form.name.trim()) return ElMessage.warning('请填写品牌名称')
  saving.value = true
  try {
    const payload = { name: form.name.trim(), logoUrl: form.logoUrl, description: form.description }
    if (editingId.value) {
      await adminCatalogApi.updateBrand(editingId.value, payload)
      ElMessage.success('品牌已更新')
    } else {
      await adminCatalogApi.createBrand(payload)
      ElMessage.success('品牌已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function toggleStatus (row) {
  const next = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  await adminCatalogApi.updateBrand(row.id, {
    name: row.name,
    logoUrl: row.logoUrl,
    description: row.description,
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
        <h2 class="mm-title">品牌管理</h2>
        <div class="mm-muted">停用的品牌商家不可选择、前台不展示</div>
      </div>
      <el-button type="primary" @click="openCreate">新增品牌</el-button>
    </div>

    <el-table :data="list" size="small">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="name" label="品牌名称" min-width="160" />
      <el-table-column prop="description" label="品牌介绍" min-width="240" show-overflow-tooltip />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'">
            {{ row.status === 'ACTIVE' ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.status === 'ACTIVE' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑品牌' : '新增品牌'" width="480px">
      <el-form label-width="90px">
        <el-form-item label="品牌名称">
          <el-input v-model="form.name" maxlength="80" />
        </el-form-item>
        <el-form-item label="Logo 地址">
          <el-input v-model="form.logoUrl" placeholder="图片 URL（可选）" />
        </el-form-item>
        <el-form-item label="品牌介绍">
          <el-input v-model="form.description" type="textarea" :rows="2" />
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
</style>