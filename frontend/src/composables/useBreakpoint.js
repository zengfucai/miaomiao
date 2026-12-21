import { computed, ref } from 'vue'

/**
 * 断点：< 768px 视为手机端（Vant 组件 + 底部 Tab），>= 768px 视为 PC 端（Element Plus + 顶部导航）。
 * 模块级单例，全站共用同一个监听。
 */
const media = typeof window !== 'undefined' && window.matchMedia
  ? window.matchMedia('(max-width: 767px)')
  : null

const isMobile = ref(media ? media.matches : false)

if (media) {
  const onChange = (e) => { isMobile.value = e.matches }
  if (media.addEventListener) media.addEventListener('change', onChange)
  else if (media.addListener) media.addListener(onChange)
}

export function useBreakpoint () {
  return {
    isMobile,
    isPc: computed(() => !isMobile.value)
  }
}