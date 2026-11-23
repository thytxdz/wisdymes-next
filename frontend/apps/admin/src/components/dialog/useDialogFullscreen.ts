// 弹窗的"全屏"按钮（2026-11-21）：内容多的弹窗点一下铺满窗口（和旧系统一样）。
// 记住用户上次的选择（按弹窗分开，只存在这台浏览器里）；浏览器不让存也不影响使用。
import { ref } from 'vue'

export function useDialogFullscreen(key: string) {
  const storageKey = `${key}.dialog.fullscreen`
  const fullscreen = ref(read())

  function read() {
    try {
      return localStorage.getItem(storageKey) === '1'
    } catch {
      return false
    }
  }

  function toggle() {
    fullscreen.value = !fullscreen.value
    try {
      localStorage.setItem(storageKey, fullscreen.value ? '1' : '0')
    } catch {
      // 存不了就算了，只影响下次打开时的默认值
    }
  }

  return { fullscreen, toggle }
}
