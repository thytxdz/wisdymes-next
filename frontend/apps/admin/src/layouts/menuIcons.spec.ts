import { describe, expect, it } from 'vitest'
import { DEFAULT_MODULE_ICON, moduleIcon } from './menuIcons'
import { MENU } from './menu'

describe('menuIcons', () => {
  it('代码里声明的一级模块都有自己的图标，而且互不相同', () => {
    const icons = MENU.map((group) => moduleIcon(group.key))
    expect(icons).not.toContain(DEFAULT_MODULE_ICON)
    expect(new Set(icons).size).toBe(icons.length)
  })

  it('客户自己建的模块用默认图标', () => {
    expect(moduleIcon('custom.12345')).toBe(DEFAULT_MODULE_ICON)
  })
})
