// 产品和物料是同一张物料表（2026-11-17 决策，对齐 ISA-95：成品、半成品也是 Material Definition），
// 页面分两个入口：
// - 产品：自己生产的，不再区分成品和半成品（电芯既是电芯段的产出，又投入模组线）。以后在这里维护产品定义（BOM、工艺流程，按产品编码 + 版本）；
// - 物料：采购来的东西（原材料、辅料、包材，靠物料组区分）和工装备件（2026-11-18 起备件归到工装备件）。
// 两个页面共用列表、表单、导入组件，只是物料类型的范围、文字和"设置"的页面标识不同。
import type { MaterialType } from '@/api/material'

export type MaterialScope = 'product' | 'material'

export interface ScopeConfig {
  /** 这个页面管理哪几种物料类型（物料组的顶层组决定物料类型，表单里只能选这些类型的物料组） */
  types: MaterialType[]
  /** 文字的翻译键前缀（product.* 或 material.*） */
  i18n: MaterialScope
  /** 用户"设置"的页面标识 */
  viewKey: string
}

export const SCOPES: Record<MaterialScope, ScopeConfig> = {
  product: {
    types: ['PRODUCT'],
    i18n: 'product',
    viewKey: 'masterdata.product.list',
  },
  material: {
    types: ['PURCHASED', 'TOOLING_SPARE'],
    i18n: 'material',
    viewKey: 'masterdata.material.list',
  },
}
