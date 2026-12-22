<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '../../api'
import { useUserStore } from '../../stores/user'
import { formatTime } from '../../utils/format'

const store = useUserStore()
const loading = ref(false)
const list = ref([])
const total = ref(0)
const query = reactive({ keyword: '', status: '', page: 1, size: 10 })

const roleDialog = ref(false)
const roleTarget = ref(null)
const platformRoles = ref([])
const selectedRoles = ref([])
const savingRoles = ref(false)

const canManageRoles = () => store.hasPermission('admin:role:manage')

async function load () {
  loading.value = true
  try {
    const data = await adminApi.users({ ...query })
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

async function toggleStatus (row) {
  const next = row.status === 'NORMAL' ? 'DISABLED' : 'NORMAL'
  await ElMessageBox.confirm(
    next === 'DISABLED' ? `确定禁用用户 ${row.username} 吗？禁用后无法登录。` : `确定恢复用户 ${row.username} 吗？`,
    '提示',
    { type: 'warning' }
  )
  await adminApi.updateUserStatus(row.id, next)
  ElMessage.success('操作成功')
  await load()
}

async function openRoles (row) {
  try {
    if (!platformRoles.value.length) {
      platformRoles.value = (await adminApi.roles()).filter((r) => r.scope === 'PLATFORM')
    }
  } catch (e) {
    // 无角色管理权限时只读展示
    platformRoles.value = []
  }
  roleTarget.value = row
  selectedRoles.value = (row.roles || []).filter((r) => r.scope === 'PLATFORM').map((r) => r.code)
  roleDialog.value = true
}

async function saveRoles () {
  savingRoles.value = true
  try {
    await adminApi.assignRoles(roleTarget.value.id, selectedRoles.value)
    ElMessage.success('平台角色已更新')
    roleDialog.value = false
    await load()
  } finally {
    savingRoles.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="mm-card">
    <h2 class="mm-title">用户管理</h2>
    <div class="mm-toolbar">
      <el-input v-model="query.keyword" placeholder="用户名 / 昵称 / 手机号" clearable style="width: 220px" @keyup.enter="search" />
      <el-select v-model="query.status" placeholder="账号状态" clearable style="width: 140px" @change="search">
        <el-option label="正常" value="NORMAL" />
        <el-option label="已禁用" value="DISABLED" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
    </div>

    <el-table v-loading="loading" :data="loading ? [] : list" :empty-text="loading ? '加载中…' : '暂无数据'">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column label="用户" min-width="150">
        <template #default="{ row }">
          <div>{{ row.nickname || '-' }}</div>
          <div class="mm-muted">@{{ row.username }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="phone" label="手机号" width="130" />
      <el-table-column prop="email" label="邮箱" min-width="160" />
      <el-table-column label="身份 / 角色" min-width="200">
        <template #default="{ row }">
          <el-tag v-for="r in row.roles" :key="r.code" size="small" class="role-tag" :type="r.scope === 'PLATFORM' ? 'danger' : r.scope === 'MEMBER' ? 'info' : 'success'">
            {{ r.name }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 'NORMAL' ? 'success' : 'danger'">
            {{ row.status === 'NORMAL' ? '正常' : '已禁用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="注册时间" width="170"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="toggleStatus(row)">
            {{ row.status === 'NORMAL' ? '禁用' : '恢复' }}
          </el-button>
          <el-button v-if="canManageRoles()" link type="primary" @click="openRoles(row)">平台角色</el-button>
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

    <el-dialog v-model="roleDialog" title="分配平台角色" width="460px">
      <div class="mm-muted mb12">目标用户：{{ roleTarget?.nickname }}（@{{ roleTarget?.username }}）</div>
      <el-checkbox-group v-model="selectedRoles">
        <div v-for="r in platformRoles" :key="r.code" class="role-option">
          <el-checkbox :value="r.code">{{ r.name }}（{{ r.code }}）</el-checkbox>
          <div class="mm-muted">{{ r.description }}</div>
        </div>
      </el-checkbox-group>
      <el-alert
        class="mt12"
        type="warning"
        :closable="false"
        title="平台角色仅管理后台权限，商家/店铺角色由商家入驻与店铺员工体系单独管理。至少需保留一名超级管理员。"
      />
      <template #footer>
        <el-button @click="roleDialog = false">取消</el-button>
        <el-button type="primary" :loading="savingRoles" @click="saveRoles">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.role-tag {
  margin: 2px 4px 2px 0;
}

.mb12 {
  margin-bottom: 12px;
}

.mt12 {
  margin-top: 12px;
}

.role-option {
  margin-bottom: 8px;
}
</style>