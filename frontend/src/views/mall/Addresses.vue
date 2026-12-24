<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { Plus, Location, Edit, Delete } from '@element-plus/icons-vue'
import { addressApi } from '../../api'
import AddressFormDialog from '../../components/AddressFormDialog.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'

const router = useRouter()
const loading = ref(true)
const error = ref(false)
const busyId = ref(null)
const addresses = ref([])
const dialogVisible = ref(false)
const editing = ref(null)

async function load () {
  loading.value = true
  error.value = false
  try {
    addresses.value = await addressApi.list()
  } catch (e) {
    error.value = true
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
  if (busyId.value) return
  busyId.value = a.id
  try {
    await addressApi.setDefault(a.id)
    ElMessage.success('已设为默认地址')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '设置失败，请稍后再试')
  } finally {
    busyId.value = null
  }
}

function remove (a) {
  ElMessageBox.confirm(`确定删除收货人「${a.receiverName}」的地址吗？`, '删除地址', { type: 'warning' })
    .then(async () => {
      try {
        await addressApi.remove(a.id)
        ElMessage.success('地址已删除')
        await load()
      } catch (e) {
        ElMessage.error(e?.message || '删除失败，请稍后再试')
      }
    })
    .catch(() => {})
}

onMounted(load)
</script>

<template>
  <div class="mm-page address-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">收货地址</h1>
        <div class="mm-muted">最多保存 20 个地址，结算时可快速选择</div>
      </div>
      <div class="head-actions">
        <MmButton @click="router.push('/orders')">我的订单</MmButton>
        <MmButton type="primary" :icon="Plus" @click="openCreate">新增地址</MmButton>
      </div>
    </div>

    <!-- 加载中：骨架屏 -->
    <MmSkeleton v-if="loading" type="list" :count="3" />

    <!-- 加载失败：错误重试 -->
    <div v-else-if="error" class="state-card">
      <MmError title="地址加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="load" />
    </div>

    <!-- 空状态 -->
    <div v-else-if="!addresses.length" class="state-card">
      <MmEmpty icon="location" title="还没有收货地址" description="添加一个收货地址，下单时就能直接选用">
        <MmButton type="primary" :icon="Plus" @click="openCreate">新增地址</MmButton>
      </MmEmpty>
    </div>

    <!-- 地址列表 -->
    <div v-else class="address-grid">
      <div v-for="a in addresses" :key="a.id" class="address-card" :class="{ default: a.isDefault }">
        <div class="card-top">
          <div class="receiver">
            <span class="name">{{ a.receiverName }}</span>
            <span class="phone">{{ a.phone }}</span>
            <span v-if="a.isDefault" class="default-tag">默认</span>
          </div>
          <div class="actions">
            <el-button text :icon="Edit" @click="openEdit(a)">编辑</el-button>
            <el-button text type="danger" :icon="Delete" :disabled="busyId === a.id" @click="remove(a)">删除</el-button>
          </div>
        </div>
        <div class="addr-text">
          <el-icon><Location /></el-icon>
          <span>{{ a.province }} {{ a.city }} {{ a.district }} {{ a.detail }}</span>
        </div>
        <div class="card-foot">
          <span class="region">运费地区：{{ a.province || '全国默认' }}</span>
          <MmButton
            v-if="!a.isDefault"
            type="text"
            size="sm"
            :loading="busyId === a.id"
            @click="setDefault(a)"
          >设为默认</MmButton>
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
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
  flex-wrap: wrap;
}

.page-title {
  margin: 0 0 var(--mm-space-1);
}

.head-actions {
  display: flex;
  gap: var(--mm-space-2);
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  min-height: 240px;
}

.address-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: var(--mm-space-4);
}

.address-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  border: 1px solid transparent;
  padding: var(--mm-space-4);
  transition: border-color var(--mm-transition), box-shadow var(--mm-transition), transform var(--mm-transition);
}

.address-card:hover {
  box-shadow: var(--mm-shadow-hover);
  transform: translateY(-2px);
}

.address-card.default {
  border-color: var(--mm-primary-6);
  background: linear-gradient(180deg, var(--mm-color-primary-softer) 0%, var(--mm-bg-card) 45%);
}

.card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
}

.receiver {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
}

.receiver .name {
  font-size: var(--mm-font-md);
  font-weight: 600;
  color: var(--mm-text-1);
}

.receiver .phone {
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
}

.default-tag {
  padding: 0 var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-warning);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-xs);
  font-weight: 600;
  line-height: 1.6;
}

.actions {
  display: flex;
  flex-shrink: 0;
  margin-left: auto;
}

.addr-text {
  display: flex;
  gap: var(--mm-space-2);
  margin: var(--mm-space-3) 0;
  line-height: 1.6;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
}

.addr-text .el-icon {
  margin-top: 3px;
  color: var(--mm-color-primary);
  flex-shrink: 0;
}

.card-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-top: 1px dashed var(--mm-border);
  padding-top: var(--mm-space-2);
  min-height: var(--mm-control-h-pc);
}

.region {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

@media (max-width: 767px) {
  .head-actions {
    width: 100%;
  }

  .head-actions > :deep(.mm-btn) {
    flex: 1;
  }

  .address-grid {
    grid-template-columns: 1fr;
    gap: var(--mm-space-3);
  }

  .address-card {
    padding: var(--mm-space-3);
  }

  .addr-text {
    margin: var(--mm-space-2) 0;
  }
}
</style>
