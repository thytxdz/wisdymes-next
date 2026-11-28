// 一级模块的图标（目录收起后只显示图标，鼠标移上去弹出菜单）。
// 只给一级模块配图标，数量少，每个都要容易区分。新增一级模块时在这里补一个；
// 客户在“菜单定制”里自己建的模块，或者没配图标的，用默认图标。
import { Box, Calendar, Finished, Grid, House, Odometer, Setting, Tools } from '@element-plus/icons-vue'
import type { Component } from 'vue'

export const HOME_ICON: Component = House

const MODULE_ICONS: Record<string, Component> = {
  masterdata: Box,
  planning: Calendar,
  production: Odometer, // 生产管理（生产执行 + 线边库，2026-11-25 定，页面还没做）
  equipment: Tools, // 设备运维（工装、点检保养校验、维修，2026-11-26）
  quality: Finished, // 质量管理（冻结与放行、不良品处置，2026-11-26）
  system: Setting,
}

export const DEFAULT_MODULE_ICON: Component = Grid

export function moduleIcon(key: string): Component {
  return MODULE_ICONS[key] ?? DEFAULT_MODULE_ICON
}
