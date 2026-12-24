<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { adminApi } from '../../api'
import { actionLabels as extraActions, formatTime } from '../../utils/format'

const tab = ref('audit')
const loading = ref(true)
const logs = ref([])
const total = ref(0)
const query = reactive({ action: '', page: 1, size: 20 })
const loginLogs = ref([])
const alerts = ref([])

const targetTypeLabels = {
  ORDER: '订单', PRODUCT: '商品', SHOP: '店铺', MERCHANT: '商家', USER: '用户',
  COUPON: '优惠券', ACTIVITY: '活动', WITHDRAW: '提现', SETTLEMENT: '结算',
  RECHARGE: '充值', REVIEW: '评价', AFTERSALE: '售后', CATEGORY: '分类',
  BRAND: '品牌', SYSTEM: '系统', ROLE: '角色'
}
const actionLabels = { ...extraActions,
  USER_STATUS_UPDATE: '修改用户状态',
  USER_ROLE_ASSIGN: '分配平台角色',
  ROLE_PERMISSION_UPDATE: '修改角色权限',
  MERCHANT_APPROVE: '通过商家入驻',
  MERCHANT_REJECT: '驳回商家入驻',
  SHOP_APPROVE: '通过店铺审核',
  SHOP_REJECT: '驳回店铺审核',
  SHOP_STATUS_UPDATE: '修改店铺状态',
  SHOP_STAFF_INVITE: '邀请店铺员工',
  SHOP_STAFF_UPDATE: '修改店铺员工',
  ORDER_FORCE_REFUND: '强制退款',
  WALLET_ADJUST: '调整钱包余额',
  PRODUCT_FREEZE: '冻结商品',
  RECHARGE_APPROVE: '充值入账',
  RECHARGE_REJECT: '驳回充值'
}

async function loadAudit () {
  loading.value = true
  try {
    const data = await adminApi.auditLogs({ ...query, action: query.action || undefined })
    logs.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function loadAlerts () {
  try {
    alerts.value = await adminApi.auditAlerts()
  } catch (e) {
    alerts.value = []
  }
}

async function exportLogs () {
  try {
    const blob = await adminApi.exportAuditLogs({ action: query.action || undefined })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `audit-logs-${new Date().toISOString().slice(0, 10)}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('审计日志已导出')
  } catch (e) {
    ElMessage.error(e?.message || '导出失败')
  }
}

async function loadLogin () {
  loading.value = true
  try {
    loginLogs.value = await adminApi.loginLogs()
  } finally {
    loading.value = false
  }
}

function switchTab () {
  if (tab.value === 'audit') loadAudit()
  else loadLogin()
}

onMounted(() => {
  loadAudit()
  loadAlerts()
})
</script>

<template>
  <div class="mm-card">
    <h2 class="mm-title">审计与登录日志</h2>
    <el-tabs v-model="tab" @tab-change="switchTab">
      <el-tab-pane label="操作日志" name="audit">
        <el-alert
          v-if="alerts.length"
          type="warning"
          show-icon
          :closable="false"
          style="margin-bottom: 12px"
          title="近 24 小时高风险操作提醒"
        >
          <template #default>
            <span v-for="(item, idx) in alerts" :key="item.action">
              {{ idx ? '；' : '' }}{{ actionLabels[item.action] || item.action }} {{ item.count }} 次
            </span>
          </template>
        </el-alert>
        <div class="mm-toolbar">
          <el-select v-model="query.action" placeholder="全部动作" clearable style="width: 200px" @change="() => { query.page = 1; loadAudit() }">
            <el-option v-for="(label, key) in actionLabels" :key="key" :label="label" :value="key" />
          </el-select>
          <el-button @click="exportLogs">导出 CSV</el-button>
        </div>
        <MmSkeleton v-if="loading" type="list" :count="4" />
        <el-table v-else :data="logs" size="small">
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="operatorName" label="操作人" width="110" />
          <el-table-column label="动作" width="140">
            <template #default="{ row }">{{ actionLabels[row.action] || row.action }}</template>
          </el-table-column>
          <el-table-column label="对象类型" width="130">
            <template #default="{ row }">{{ targetTypeLabels[row.targetType] || row.targetType }}</template>
          </el-table-column>
          <el-table-column prop="targetId" label="对象ID" width="80" />
          <el-table-column prop="detail" label="详情" min-width="180" show-overflow-tooltip />
          <el-table-column label="变更前" min-width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.beforeValue || '—' }}</template>
          </el-table-column>
          <el-table-column label="变更后" min-width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.afterValue || '—' }}</template>
          </el-table-column>
          <el-table-column prop="ip" label="IP" width="130" />
          <el-table-column label="时间" width="170"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
        </el-table>
        <div class="mm-pagination">
          <el-pagination
            v-model:current-page="query.page"
            v-model:page-size="query.size"
            :total="total"
            layout="total, prev, pager, next"
            @current-change="loadAudit"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="登录日志" name="login">
        <MmSkeleton v-if="loading" type="list" :count="4" />
        <el-table v-else :data="loginLogs" size="small">
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="username" label="用户名" width="130" />
          <el-table-column label="结果" width="90">
            <template #default="{ row }">
              <el-tag :type="row.success ? 'success' : 'danger'">{{ row.success ? '成功' : '失败' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="failReason" label="失败原因" min-width="150" />
          <el-table-column prop="ip" label="IP" width="140" />
          <el-table-column label="时间" width="170"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>
