// 一级模块的图标（目录收起后只显示图标，鼠标移上去弹出菜单）。
// 只给一级模块配图标，数量少，每个都要容易区分。新增一级模块时在这里补一个；
// 客户在“菜单定制”里自己建的模块，或者没配图标的，用默认图标。
import { Box, Grid, House, Setting } from '@element-plus/icons-vue'
import type { Component } from 'vue'

export const HOME_ICON: Component = House

const MODULE_ICONS: Record<string, Component> = {
  masterdata: Box,
  system: Setting,
}

export const DEFAULT_MODULE_ICON: Component = Grid

export function moduleIcon(key: string): Component {
  return MODULE_ICONS[key] ?? DEFAULT_MODULE_ICON
}
