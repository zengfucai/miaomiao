<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

const router = useRouter()
const routeLoading = ref(false)
let finishTimer = null
let safetyTimer = null

router.beforeEach((to, from, next) => {
  if (to.fullPath !== from.fullPath) {
    routeLoading.value = true
    if (safetyTimer) window.clearTimeout(safetyTimer)
    safetyTimer = window.setTimeout(() => { routeLoading.value = false }, 12000)
  }
  next()
})

router.afterEach(() => {
  if (finishTimer) window.clearTimeout(finishTimer)
  finishTimer = window.setTimeout(() => { routeLoading.value = false }, 120)
})

router.onError(() => { routeLoading.value = false })

onBeforeUnmount(() => {
  if (finishTimer) window.clearTimeout(finishTimer)
  if (safetyTimer) window.clearTimeout(safetyTimer)
})
</script>

<template>
  <div v-if="routeLoading" class="route-progress" aria-hidden="true"><span /></div>
  <div v-if="routeLoading" class="route-loading-page" role="status" aria-live="polite">
    <div class="route-loading-card">
      <span class="route-spinner" aria-hidden="true" />
      <strong>页面加载中…</strong>
      <span class="route-loading-hint">正在读取账号与页面数据，请稍候</span>
      <i class="route-skeleton w80" />
      <i class="route-skeleton w60" />
      <i class="route-skeleton w90" />
    </div>
  </div>
  <el-config-provider :locale="zhCn">
    <router-view />
  </el-config-provider>
</template>

<style>
.route-progress {
  position: fixed;
  z-index: 9999;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
  overflow: hidden;
  background: rgba(255, 122, 69, 0.16);
}

.route-progress span {
  display: block;
  width: 38%;
  height: 100%;
  border-radius: 3px;
  background: linear-gradient(90deg, #ff7a45, #ffb36b);
  animation: route-progress-move 0.9s ease-in-out infinite;
}

@keyframes route-progress-move {
  0% { transform: translateX(-110%); }
  100% { transform: translateX(320%); }
}

.route-loading-page {
  position: fixed;
  inset: 0;
  z-index: 9998;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: #f7f5f3;
}
.route-loading-card {
  width: min(92vw, 420px);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 28px 30px;
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 14px 40px rgba(16, 24, 40, 0.1);
  color: #2f2a26;
}
.route-loading-card strong { font-size: 16px; }
.route-loading-hint { color: #8a817a; font-size: 13px; }
.route-spinner {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: 3px solid rgba(255, 122, 69, 0.2);
  border-top-color: #ff7a45;
  animation: route-spin 0.8s linear infinite;
  margin-bottom: 4px;
}
@keyframes route-spin { to { transform: rotate(360deg); } }
.route-skeleton {
  display: block;
  height: 12px;
  width: 100%;
  margin-top: 4px;
  border-radius: 999px;
  background: linear-gradient(90deg, #f2efec 25%, #e9e4df 37%, #f2efec 63%);
  background-size: 400% 100%;
  animation: route-skeleton-shimmer 1.2s ease infinite;
}
.route-skeleton.w60 { width: 60%; align-self: flex-start; }
.route-skeleton.w80 { width: 80%; align-self: flex-start; }
.route-skeleton.w90 { width: 90%; align-self: flex-start; }
@keyframes route-skeleton-shimmer {
  0% { background-position: 100% 0; }
  100% { background-position: 0 0; }
}

/* 通用表格/弹窗适配：窄屏不裁切右侧关键列，表格横向滚动条常显 */
.el-dialog { max-width: calc(100vw - 24px); }
.el-dialog__body { overflow-x: auto; }
.el-table .cell { word-break: break-word; }
.el-table .el-scrollbar__bar.is-horizontal { height: 8px; opacity: 1; }
.el-table .el-scrollbar__thumb { background: rgba(90, 70, 55, 0.35); }
</style>
