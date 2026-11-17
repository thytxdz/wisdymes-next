import { beforeEach, describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import { ASIDE_COLLAPSED_KEY, useAsideCollapsed } from './useAsideCollapsed'

describe('useAsideCollapsed', () => {
  beforeEach(() => localStorage.clear())

  it('默认展开', () => {
    expect(useAsideCollapsed().collapsed.value).toBe(false)
  })

  it('收起后记住，下次打开仍然收起', async () => {
    const { toggle } = useAsideCollapsed()
    toggle()
    await nextTick()
    expect(localStorage.getItem(ASIDE_COLLAPSED_KEY)).toBe('1')
    expect(useAsideCollapsed().collapsed.value).toBe(true)
  })

  it('再点一次展开', async () => {
    localStorage.setItem(ASIDE_COLLAPSED_KEY, '1')
    const { collapsed, toggle } = useAsideCollapsed()
    toggle()
    await nextTick()
    expect(collapsed.value).toBe(false)
    expect(localStorage.getItem(ASIDE_COLLAPSED_KEY)).toBe('0')
  })
})
