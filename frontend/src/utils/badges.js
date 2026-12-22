// 顶部购物车/消息角标刷新事件，避免必须刷新页面才更新
export function refreshHeaderBadges () {
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new Event('mm:badges-refresh'))
  }
}