<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Location, Edit, Delete } from '@element-plus/icons-vue'
import { addressApi } from '../../api'
import AddressFormDialog from '../../components/AddressFormDialog.vue'

const router = useRouter()
const loading = ref(true)
const addresses = ref([])
const dialogVisible = ref(false)
const editing = ref(null)

async function load () {
  loading.value = true
  try {
    addresses.value = await addressApi.list()
  } finally {
    loading.value = false
  }
}

function openCreate () {
  editing.value = null
  dialogVisible.value = true
}

function openEdit (a) {
  editing.value = a
  dialogVisible.value = true
}

async function setDefault (a) {
  await addressApi.setDefault(a.id)
  ElMessage.success('已设为默认地址')
  await load()
}

function remove (a) {
  ElMessageBox.confirm(`确定删除收货人「${a.receiverName}」的地址吗？`, '删除地址', { type: 'warning' })
    .then(async () => {
      await addressApi.remove(a.id)
      ElMessage.success('地址已删除')
      await load()
    })
    .catch(() => {})
}

onMounted(load)
</script>

<template>
  <div class="mm-page address-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">📍 收货地址</h1>
        <div class="mm-muted">最多保存 20 个地址，结算时可快速选择</div>
      </div>
      <div class="head-actions">
        <el-button @click="router.push('/orders')">我的订单</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增地址</el-button>
      </div>
    </div>

    <div v-if="loading" class="mm-card" style="min-height: 180px" v-loading="true"></div>

    <div v-else-if="!addresses.length" class="mm-card empty-box">
      <div class="empty-emoji">📦</div>
      <div class="empty-title">还没有收货地址</div>
      <div class="mm-muted">添加一个收货地址，下单时就能直接选用</div>
      <el-button type="primary" round :icon="Plus" style="margin-top: 16px" @click="openCreate">新增地址</el-button>
    </div>

    <div v-else class="address-grid">
      <div v-for="a in addresses" :key="a.id" class="mm-card address-card" :class="{ default: a.isDefault }">
        <div class="card-top">
          <div class="receiver">
            <span class="name">{{ a.receiverName }}</span>
            <span class="phone">{{ a.phone }}</span>
            <el-tag v-if="a.isDefault" size="small" type="warning" effect="dark" round>默认</el-tag>
          </div>
          <div class="actions">
            <el-button text :icon="Edit" @click="openEdit(a)">编辑</el-button>
            <el-button text type="danger" :icon="Delete" @click="remove(a)">删除</el-button>
          </div>
        </div>
        <div class="addr-text">
          <el-icon><Location /></el-icon>
          <span>{{ a.province }} {{ a.city }} {{ a.district }} {{ a.detail }}</span>
        </div>
        <div class="card-foot">
          <span class="mm-muted">运费地区：{{ a.provinceCode }}</span>
          <el-button v-if="!a.isDefault" text type="primary" @click="setDefault(a)">设为默认</el-button>
        </div>
      </div>
    </div>

    <AddressFormDialog v-model="dialogVisible" :address="editing" @saved="load" />
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 12px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}
.page-title {
  margin: 0 0 6px;
  font-size: 24px;
}
.head-actions {
  display: flex;
  gap: 8px;
}
.empty-box {
  text-align: center;
  padding: 56px 20px;
}
.empty-emoji {
  font-size: 44px;
  margin-bottom: 10px;
}
.empty-title {
  font-size: 17px;
  font-weight: 600;
  margin-bottom: 6px;
}
.address-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 16px;
}
.address-grid .mm-card + .mm-card {
  margin-top: 0;
}
.address-card {
  border: 1.5px solid transparent;
  transition: all 0.2s;
}
.address-card:hover {
  box-shadow: 0 6px 20px rgba(31, 35, 41, 0.09);
}
.address-card.default {
  border-color: var(--mm-primary);
  background: linear-gradient(180deg, #fffaf6 0%, #fff 45%);
}
.card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.receiver {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.receiver .name {
  font-size: 16px;
  font-weight: 600;
}
.receiver .phone {
  color: var(--mm-text-secondary);
  font-size: 14px;
}
.actions {
  display: flex;
  flex-shrink: 0;
}
.addr-text {
  display: flex;
  gap: 6px;
  margin: 14px 0;
  line-height: 1.6;
  font-size: 14px;
  color: var(--mm-text);
}
.addr-text .el-icon {
  margin-top: 3px;
  color: var(--mm-primary);
  flex-shrink: 0;
}
.card-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-top: 1px dashed var(--mm-border);
  padding-top: 10px;
}

.card-top {
  flex-wrap: wrap;
}

.actions {
  margin-left: auto;
}

@media (max-width: 768px) {
  .page-title {
    font-size: 20px;
  }

  .head-actions {
    width: 100%;
  }

  .head-actions :deep(.el-button) {
    flex: 1;
    margin-left: 0;
  }

  .address-grid {
    grid-template-columns: 1fr;
    gap: 12px;
  }

  .address-card {
    padding: 14px;
  }

  .receiver {
    gap: 6px 10px;
  }

  .actions :deep(.el-button) {
    padding: 4px 6px;
    min-height: 32px;
  }

  .addr-text {
    font-size: 13px;
    margin: 10px 0;
  }

  .card-foot {
    font-size: 12px;
  }
}
</style>