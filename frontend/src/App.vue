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
</style>
