// 左侧目录收起 / 展开。状态只存在这台电脑的浏览器里（localStorage），换电脑或清缓存后恢复为展开。
import { ref, watch } from 'vue'

export const ASIDE_COLLAPSED_KEY = 'wisdymes.asideCollapsed'

function read(): boolean {
  try {
    return localStorage.getItem(ASIDE_COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

export function useAsideCollapsed() {
  const collapsed = ref(read())
  watch(collapsed, (value) => {
    try {
      localStorage.setItem(ASIDE_COLLAPSED_KEY, value ? '1' : '0')
    } catch {
      // 浏览器禁用了本地存储：只在本次打开期间有效
    }
  })
  const toggle = () => {
    collapsed.value = !collapsed.value
  }
  return { collapsed, toggle }
}
