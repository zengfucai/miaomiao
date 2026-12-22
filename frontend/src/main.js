import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import Vant from 'vant'

import 'element-plus/dist/index.css'
import 'vant/lib/index.css'
import './styles/tokens.css'
import './style.css'

import App from './App.vue'
import MmStatusTag from './components/ui/MmStatusTag.vue'
import MmCopyId from './components/ui/MmCopyId.vue'
import router from './router'
import { setUnauthorizedHandler } from './api/http'
import { useUserStore } from './stores/user'

const app = createApp(App)
const pinia = createPinia()
app.use(pinia)
app.use(router)
app.use(ElementPlus, { locale: zhCn })
app.use(Vant)
app.component('MmStatusTag', MmStatusTag)
app.component('MmCopyId', MmCopyId)

// 401 统一处理：清空当前门户登录态并引导回到对应登录页，避免伪装成网络错误
let redirecting = false
setUnauthorizedHandler(() => {
  if (redirecting) return
  const store = useUserStore(pinia)
  store.clear()
  const path = window.location.pathname
  const isLoginPage = path === '/login' || path === '/admin/login' || path === '/merchant/login' || path === '/forgot-password' || path === '/register'
  const isPublicBrowse = path === '/' || path === '/403' || path.startsWith('/products') || path.startsWith('/shops/')
  if (isLoginPage || isPublicBrowse) return
  redirecting = true
  const full = window.location.pathname + window.location.search
  const target = path.startsWith('/admin')
    ? `/admin/login?redirect=${encodeURIComponent(full)}`
    : path.startsWith('/merchant')
      ? `/merchant/login?redirect=${encodeURIComponent(full)}`
      : `/login?redirect=${encodeURIComponent(full)}`
  window.setTimeout(() => window.location.assign(target), 450)
})

app.mount('#app')
