<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { adminApi } from '../../api'
import { formatTime } from '../../utils/format'
import { CircleCheck } from '@element-plus/icons-vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const loading = ref(true)
const risk = ref(null)
const ops = ref(null)
const backingUp = ref(false)

const alerts = computed(() => risk.value?.alerts || [])
const summary = computed(() => risk.value?.summary || {})
const disk = computed(() => ops.value?.disk || {})
const jvm = computed(() => ops.value?.jvm || {})
const backups = computed(() => ops.value?.backups || [])

const levelMap = {
  HIGH: { text: '高风险', type: 'danger' },
  MEDIUM: { text: '中风险', type: 'warning' },
  LOW: { text: '低风险', type: 'info' }
}

function fmtUptime (sec) {
  const s = Number(sec || 0)
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  return (d ? d + ' 天 ' : '') + h + ' 小时 ' + m + ' 分'
}

async function load () {
  loading.value = true
  try {
    const [r, o] = await Promise.allSettled([adminApi.riskOverview(), adminApi.opsStatus()])
    if (r.status === 'fulfilled') risk.value = r.value
    if (o.status === 'fulfilled') ops.value = o.value
  } finally {
    loading.value = false
  }
}

async function backupNow () {
  backingUp.value = true
  try {
    const res = await adminApi.runBackup()
    ElMessage.success(res?.message || '数据库备份完成')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '备份失败')
  } finally {
    backingUp.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="risk-page">
    <div v-if="loading" class="mm-card"><MmSkeleton type="list" :count="5" /></div>
    <div v-else>
    <div class="page-head">
      <div>
        <h2 class="mm-title">风控与系统运维</h2>
        <div class="mm-muted">异常订单检测、服务器资源与数据库备份</div>
      </div>
      <el-button type="primary" plain round :loading="backingUp" @click="backupNow">立即备份数据库</el-button>
    </div>

    <!-- 运维状态 -->
    <div class="ops-grid">
      <div class="ops-card" :class="{ warn: disk.healthy === false }">
        <div class="ops-top"><span>磁盘空间 <em class="pct">{{ disk.usedPercent ?? 0 }}%</em></span><el-tag size="small" :type="disk.healthy === false ? 'danger' : 'success'" round>{{ disk.healthy === false ? '需关注' : '正常' }}</el-tag></div>
        <div class="ops-big">{{ disk.usedPercent ?? 0 }}%</div>
        <div class="progress"><i :style="{ width: Math.min(100, Number(disk.usedPercent || 0)) + '%', background: (disk.usedPercent || 0) > 90 ? 'var(--mm-color-error)' : 'var(--mm-color-primary)' }"></i></div>
        <div class="ops-sub">已用 {{ disk.usedGb ?? 0 }}G / 共 {{ disk.totalGb ?? 0 }}G · 可用 {{ disk.freeGb ?? 0 }}G</div>
      </div>
      <div class="ops-card">
        <div class="ops-top"><span>JVM 内存 <em class="pct">{{ jvm.heapUsedPercent ?? 0 }}%</em></span><el-tag size="small" type="info" round>运行 {{ fmtUptime(jvm.uptimeSeconds) }}</el-tag></div>
        <div class="ops-big">{{ jvm.heapUsedPercent ?? 0 }}%</div>
        <div class="progress"><i :style="{ width: Math.min(100, Number(jvm.heapUsedPercent || 0)) + '%', background: 'var(--mm-color-info)' }"></i></div>
        <div class="ops-sub">已用 {{ jvm.heapUsedMb ?? 0 }}MB / 上限 {{ jvm.heapMaxMb ?? 0 }}MB · {{ jvm.availableProcessors ?? 0 }} 核</div>
      </div>
      <div class="ops-card">
        <div class="ops-top"><span>数据库与备份</span><el-tag size="small" :type="ops?.backupHealthy ? 'success' : 'warning'" round>{{ ops?.backupHealthy ? '备份正常' : '暂无近期备份' }}</el-tag></div>
        <div class="ops-big">{{ ops?.dbSizeMb ?? 0 }} <small>MB</small></div>
        <div class="ops-sub">共 {{ backups.length }} 个备份文件 · 后端日志 {{ ops?.backendLog?.sizeMb ?? 0 }}MB</div>
      </div>
    </div>

    <div class="mm-card backup-card">
      <div class="card-head">
        <h3 class="sub-title">最近数据库备份</h3>
        <span class="mm-muted">服务器每日 03:00 自动备份，保留最近 7 天</span>
      </div>
      <el-table v-if="backups.length" :data="backups" size="small">
        <el-table-column prop="name" label="文件名" min-width="220" show-overflow-tooltip />
        <el-table-column prop="sizeMb" label="大小 (MB)" width="110" />
        <el-table-column label="备份时间" width="180"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.ageHours < 48 ? 'success' : 'warning'" round>{{ row.ageHours < 48 ? '较新' : '较旧' }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <div v-else class="empty-tip">暂无备份记录，可点击右上角“立即备份数据库”</div>
    </div>

    <!-- 风控 -->
    <h3 class="sub-title section-title">风控预警</h3>
    <div class="risk-summary">
      <div class="rs-item"><b>{{ summary.totalAlerts ?? 0 }}</b><span>预警总数</span></div>
      <div class="rs-item high"><b>{{ summary.highAlerts ?? 0 }}</b><span>高风险</span></div>
      <div class="rs-item medium"><b>{{ summary.mediumAlerts ?? 0 }}</b><span>中风险</span></div>
    </div>

    <div class="mm-card">
      <div class="card-head">
        <h3 class="sub-title">异常检测结果</h3>
        <span class="mm-muted">规则：{{ (summary.riskRules || []).join(' / ') }}</span>
      </div>
      <div v-if="!alerts.length" class="empty-wrap">
        <div class="empty-icon"><el-icon><CircleCheck /></el-icon></div>
        <div>当前未检测到异常下单行为</div>
      </div>
      <div v-for="(a, i) in alerts" :key="i" class="alert-row">
        <el-tag :type="levelMap[a.level]?.type || 'info'" size="small" effect="light" round>{{ levelMap[a.level]?.text || a.level }}</el-tag>
        <div class="alert-main">
          <div class="alert-title">{{ a.title }}</div>
          <div class="alert-detail">{{ a.detail }}</div>
        </div>
      </div>
    </div>

    <div class="mm-card">
      <h3 class="sub-title">最近订单（近 7 天）</h3>
      <el-table v-if="risk?.recentOrders?.length" :data="risk.recentOrders" size="small">
        <el-table-column prop="orderNo" label="订单号" min-width="180" show-overflow-tooltip />
        <el-table-column prop="username" label="用户" width="120" />
        <el-table-column label="金额" width="110">
          <template #default="{ row }">¥{{ Number(row.paidAmount || 0).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="10 分钟内下单" width="130">
          <template #default="{ row }">
            <span :class="{ danger: Number(row.burstCount) >= 3 }">{{ row.burstCount }} 笔</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }"><MmStatusTag :value="row.status" /></template>
        </el-table-column>
        <el-table-column prop="createdAt" label="下单时间" width="170">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
      <div v-else class="empty-tip">近 7 天暂无订单</div>
    </div>
    </div>
  </div>
</template>

<style scoped>
.risk-page { padding-bottom: 28px; }
.page-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 16px; }
.ops-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(250px, 1fr)); gap: 14px; margin-bottom: 16px; }
.ops-card { background: var(--mm-bg-card); border-radius: var(--mm-radius-lg); padding: 18px 20px; box-shadow: var(--mm-shadow-1); border: 1px solid transparent; transition: box-shadow var(--mm-transition), transform var(--mm-transition); }
.ops-card:hover { box-shadow: var(--mm-shadow-hover); transform: translateY(-2px); }
.ops-card.warn { border-color: var(--mm-color-error-soft); background: var(--mm-color-error-soft); }
.ops-top { display: flex; justify-content: space-between; align-items: center; font-size: 13px; color: var(--mm-text-secondary); margin-bottom: 10px; }
.ops-big { font-size: 28px; font-weight: 800; line-height: 1.2; }
.ops-big small { font-size: 13px; font-weight: 500; color: var(--mm-text-tertiary); }
.progress { height: 7px; background: var(--mm-border); border-radius: var(--mm-radius-pill); overflow: hidden; margin: 12px 0 8px; }
.progress i { display: block; height: 100%; border-radius: var(--mm-radius-pill); transition: width .4s; }
.ops-sub { font-size: 12px; color: var(--mm-text-tertiary); }
.backup-card { padding: 20px; margin-bottom: 20px; }
.card-head { display: flex; justify-content: space-between; align-items: baseline; gap: 12px; flex-wrap: wrap; }
.section-title { margin-top: 6px; }
.risk-summary { display: flex; gap: 12px; margin-bottom: 14px; flex-wrap: wrap; }
.rs-item { background: var(--mm-bg-card); border-radius: var(--mm-radius-lg); padding: 10px 18px; box-shadow: var(--mm-shadow-1); display: flex; flex-direction: column; min-width: 96px; transition: box-shadow var(--mm-transition), transform var(--mm-transition); }
.rs-item:hover { box-shadow: var(--mm-shadow-hover); transform: translateY(-2px); }
.rs-item b { font-size: 22px; line-height: 1.2; }
.rs-item span { font-size: 12px; color: var(--mm-text-tertiary); }
.rs-item.high b { color: var(--mm-color-error); }
.rs-item.medium b { color: var(--mm-color-warning); }
.alert-row { display: flex; gap: 10px; align-items: flex-start; padding: 10px 0; border-bottom: 1px dashed var(--mm-border); }
.alert-row:last-child { border-bottom: none; }
.alert-main { flex: 1; min-width: 0; }
.alert-title { font-size: 14px; font-weight: 600; margin-bottom: 3px; }
.alert-detail { font-size: 13px; color: var(--mm-text-secondary); word-break: break-all; }
.empty-wrap { text-align: center; padding: 28px 0; color: var(--mm-text-tertiary); font-size: 14px; }
.empty-icon { font-size: 34px; margin-bottom: 8px; }
.empty-tip { color: var(--mm-text-tertiary); font-size: 13px; padding: 20px 0; text-align: center; }
.danger { color: var(--mm-color-error); font-weight: 700; }
.mm-card { margin-bottom: 16px; }
@media (max-width: 768px) {
  .ops-grid { grid-template-columns: 1fr; }
  .risk-summary { gap: 8px; }
  .rs-item { flex: 1; min-width: 0; padding: 10px; }
  .mm-card { padding: 14px; }
}

.pct { font-style: normal; font-size: 11px; font-weight: 700; color: var(--mm-text-2); margin-left: 6px; }
.progress { position: relative; height: 8px; background: #ece7e2; }
.empty-icon :deep(.el-icon) { font-size: 34px; color: var(--mm-color-success); }

</style>