<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { adminApi } from '../../api'

const loading = ref(false)
const roles = ref([])
const permissions = ref([])
const activeRole = ref(null)
const checkedIds = ref([])
const saving = ref(false)

const groupedPermissions = computed(() => {
  const groups = {}
  for (const p of permissions.value) {
    const key = `${p.scope} · ${p.module}`
    if (!groups[key]) groups[key] = []
    groups[key].push(p)
  }
  return groups
})

const isSuperAdmin = computed(() => activeRole.value?.code === 'SUPER_ADMIN')

async function load () {
  loading.value = true
  try {
    const [r, p] = await Promise.all([adminApi.roles(), adminApi.permissions()])
    roles.value = r
    permissions.value = p
    if (!activeRole.value && r.length) {
      selectRole(r[0])
    } else if (activeRole.value) {
      activeRole.value = r.find((x) => x.id === activeRole.value.id) || r[0]
      checkedIds.value = [...(activeRole.value?.permissionIds || [])]
    }
  } finally {
    loading.value = false
  }
}

function selectRole (role) {
  activeRole.value = role
  checkedIds.value = [...(role.permissionIds || [])]
}

async function save () {
  if (isSuperAdmin.value) return
  saving.value = true
  try {
    await adminApi.updateRolePermissions(activeRole.value.id, checkedIds.value)
    ElMessage.success('角色权限已保存')
    await load()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="role-layout" v-loading="loading">
    <div class="mm-card role-list">
      <h2 class="mm-title">角色列表</h2>
      <el-alert type="info" :closable="false" class="mb16" title="系统预置角色，不支持新建或删除；可在右侧调整已有角色的权限，新增角色需扩展权限树后开放。" />
      <div
        v-for="r in roles"
        :key="r.id"
        class="role-item"
        :class="{ active: activeRole?.id === r.id }"
        @click="selectRole(r)"
      >
        <div class="role-name">
          {{ r.name }}
          <el-tag size="small" :type="r.scope === 'PLATFORM' ? 'danger' : r.scope === 'SHOP' ? 'success' : 'info'">
            {{ r.scope === 'PLATFORM' ? '平台' : r.scope === 'SHOP' ? '店铺' : '会员' }}
          </el-tag>
        </div>
        <div class="mm-muted">{{ r.code }}</div>
      </div>
    </div>

    <div class="mm-card role-detail" v-if="activeRole">
      <div class="detail-head">
        <div>
          <h2 class="mm-title">{{ activeRole.name }} · 权限配置</h2>
          <div class="mm-muted">{{ activeRole.description }}</div>
        </div>
        <el-button v-if="!isSuperAdmin" type="primary" :loading="saving" @click="save">保存权限</el-button>
      </div>

      <el-alert
        v-if="isSuperAdmin"
        type="info"
        :closable="false"
        title="超级管理员固定拥有全部平台权限，不可在此修改。"
        class="mb16"
      />
      <el-alert
        v-else-if="activeRole.scope === 'MEMBER'"
        type="info"
        :closable="false"
        title="买家/商家为身份类角色，本身不绑定后台权限项。"
        class="mb16"
      />

      <div v-for="(items, group) in groupedPermissions" :key="group" class="perm-group">
        <div class="group-title">{{ group }}</div>
        <el-checkbox-group v-model="checkedIds" :disabled="isSuperAdmin || activeRole.scope === 'MEMBER'">
          <el-checkbox v-for="p in items" :key="p.id" :value="p.id" class="perm-item">
            {{ p.name }} <span class="mm-muted">({{ p.code }})</span>
          </el-checkbox>
        </el-checkbox-group>
      </div>
    </div>
  </div>
</template>

<style scoped>
.role-layout {
  display: grid;
  grid-template-columns: 280px 1fr;
  gap: 16px;
  align-items: start;
}

.role-item {
  padding: 12px;
  border-radius: var(--mm-radius-md);
  cursor: pointer;
  border: 1px solid transparent;
  margin-bottom: 6px;
  transition: background var(--mm-transition), box-shadow var(--mm-transition);
}

.role-item:hover {
  background: var(--mm-bg-page);
}

.role-item.active {
  background: var(--mm-color-primary-softer);
  border-color: var(--mm-primary-7);
  box-shadow: inset 3px 0 0 var(--mm-color-primary);
}

.role-name {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  margin-bottom: 4px;
}

.detail-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}

.mb16 {
  margin-bottom: 16px;
}

.perm-group {
  margin-bottom: 18px;
}

.group-title {
  font-weight: 600;
  margin-bottom: 8px;
  color: var(--mm-text);
}

.perm-item {
  display: inline-flex;
  min-width: 240px;
  margin-bottom: 4px;
}

@media (max-width: 768px) {
  .role-layout {
    grid-template-columns: 1fr;
  }
}
</style>
