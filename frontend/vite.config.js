import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

/**
 * Vite 配置：开发端口、代理目标、站点基础路径全部从环境变量读取。
 * 本地开发默认值见 frontend/.env.development，模板见 frontend/.env.example；
 * 生产构建时可通过 CI/CD 环境变量覆盖，无需修改业务代码。
 */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const devPort = env.VITE_DEV_PORT ? Number(env.VITE_DEV_PORT) : undefined
  const previewPort = env.VITE_PREVIEW_PORT ? Number(env.VITE_PREVIEW_PORT) : undefined
  const proxyTarget = (env.VITE_API_PROXY_TARGET || '').trim()
  const proxyPrefix = (env.VITE_API_PROXY_PREFIX || '/api').trim() || '/api'

  const proxy = proxyTarget
    ? {
        [proxyPrefix]: {
          target: proxyTarget,
          changeOrigin: true,
          ws: true
        }
      }
    : undefined

  return {
    base: env.VITE_APP_BASE_PATH || '/',
    plugins: [vue()],
    server: {
      host: env.VITE_DEV_HOST || undefined,
      port: devPort,
      proxy
    },
    preview: {
      host: env.VITE_PREVIEW_HOST || env.VITE_DEV_HOST || undefined,
      port: previewPort
    },
    build: {
      chunkSizeWarningLimit: 900,
      rollupOptions: {
        output: {
          manualChunks (id) {
            if (!id.includes('node_modules')) return undefined
            if (id.includes('element-plus') || id.includes('@element-plus')) return 'element-plus'
            if (id.includes('vant')) return 'vant'
            if (id.includes('/vue/') || id.includes('vue-router') || id.includes('pinia')) return 'vue-vendor'
            return 'vendor'
          }
        }
      }
    }
  }
})