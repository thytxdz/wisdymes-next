// 列表页的查询条件和表格列定义。页面只需要声明这些，查询栏、表格和"设置"弹窗由公共组件生成。

/** 下拉选项。label 是翻译键。 */
export interface FieldOption {
  value: string | number | boolean
  label: string
}

/** 一个查询条件。 */
export interface SearchField {
  key: string
  /** 翻译键 */
  label: string
  type: 'text' | 'select'
  options?: FieldOption[]
  /** 选项的 label 是数据（例如产线名称），不是翻译键，直接显示 */
  rawOptionLabels?: boolean
  /** 用户没有设置过时是否显示，默认显示 */
  visible?: boolean
  /** 输入框宽度（像素） */
  width?: number
}

/** 表格的一列。单元格内容默认显示 row[key]，需要特殊显示时在页面里用插槽 #cell-<key>。 */
export interface ListColumn {
  key: string
  /** 翻译键 */
  label: string
  width?: number
  /** 用户没有设置过时是否显示，默认显示 */
  visible?: boolean
}

/** 用户保存的页面设置（存在数据库里，只对自己生效）。 */
export interface ViewSettings {
  search?: {
    /** 查询条件的顺序和是否显示 */
    fields?: { key: string; visible: boolean }[]
    /** 查询条件的初始值，打开页面和点"重置"时使用 */
    defaults?: Record<string, unknown>
  }
  /** 表格列的顺序、是否显示、列宽 */
  columns?: { key: string; visible: boolean; width?: number }[]
}

/** 合并后实际生效的查询条件 */
export interface ResolvedField extends SearchField {
  visible: boolean
}

/** 合并后实际生效的表格列 */
export interface ResolvedColumn extends ListColumn {
  visible: boolean
}
