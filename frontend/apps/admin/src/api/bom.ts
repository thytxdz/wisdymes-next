// BOM 接口（2026-11-21 决策）：一张 BOM = 一个产品（成品或半成品）+ 用途（标准 / 返工）+ 版本。
// 多层：子项可以是半成品，半成品按它自己当前使用的 BOM 展开（下计划时拆成独立的下层工单）。
// 标准用量 = 理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)；固定损耗每张工单一次。
// 草稿、启用、停用的版本都能改（ERP 同版本更新时也直接覆盖），改动记在变更记录里；只有草稿能删除。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type BomUsage = Schemas['BomView']['usage']
export type BomSource = Schemas['BomView']['source']
export type DataStatus = Schemas['BomView']['status']

export const BOM_USAGES: BomUsage[] = ['STANDARD', 'REWORK']

/** 生成的类型把可以为空的字段写成了必有的，这里改正（下同） */
export interface AlternateView {
  priority: number
  materialId: string
  materialCode: string | null
  materialName: string | null
  materialStatus: DataStatus | null
  quantity: number | null
  unit: string | null
  processLoss: number | null
  operationalLoss: number | null
  fixedLoss: number | null
  standardQuantity: number | null
  remark: string | null
}

export interface ItemView {
  lineNo: number
  operationId: string | null
  operationCode: string | null
  operationNames: Record<string, string>
  operationStatus: DataStatus | null
  materialId: string
  materialCode: string | null
  materialName: string | null
  materialType: string | null
  materialStatus: DataStatus | null
  quantity: number | null
  unit: string | null
  processLoss: number | null
  operationalLoss: number | null
  fixedLoss: number | null
  standardQuantity: number | null
  allowMix: boolean
  remark: string | null
  alternates: AlternateView[]
}

export interface BomView {
  id: string
  materialId: string
  materialCode: string | null
  materialName: string | null
  materialSpec: string | null
  usage: BomUsage
  revision: string
  baseQuantity: number
  baseUnit: string | null
  effectiveDate: string | null
  status: DataStatus
  source: BomSource
  /** 当前使用的版本：同一产品 + 用途里，已启用、生效日期不晚于今天的版本中最新的那个 */
  current: boolean
  missing: string[]
  itemCount: number
  items: ItemView[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

export interface AlternateInput {
  materialId: string
  quantity: number | null
  unit: string | null
  processLoss: number | null
  operationalLoss: number | null
  fixedLoss: number | null
  remark: string | null
}

export interface ItemInput {
  operationId: string | null
  materialId: string
  quantity: number | null
  unit: string | null
  processLoss: number | null
  operationalLoss: number | null
  fixedLoss: number | null
  allowMix: boolean
  remark: string | null
  alternates: AlternateInput[]
}

interface BomBody {
  revision: string
  baseQuantity: number | null
  baseUnit: string | null
  effectiveDate: string | null
  items: ItemInput[]
  remark: string | null
  ext: Record<string, unknown>
}

export interface CreateBom extends BomBody {
  materialId: string
  usage: BomUsage
  activate: boolean
}

export interface UpdateBom extends BomBody {
  version: number
}

export interface MaterialOption {
  id: string
  code: string
  name: string | null
  spec: string | null
  /** PRODUCT 产品（成品、半成品）、PURCHASED 物料 */
  type: string
  status: DataStatus
  /** 基本单位 */
  unit: string | null
  /** BOM 默认单位，为空表示用基本单位 */
  bomUnit: string | null
  /** 物料自己维护了换算的单位（跨类别，例如卷、桶） */
  extraUnits: string[]
}

export interface OperationOption {
  id: string
  code: string
  names: Record<string, string>
  status: DataStatus
}

export interface UnitOption {
  code: string
  names: Record<string, string>
  /** 类别；同类别（不是包装类）的单位之间自动换算 */
  category: string | null
  status: DataStatus
}

export interface FormOptions {
  materials: MaterialOption[]
  operations: OperationOption[]
  units: UnitOption[]
}

/** 产出这个产品的工艺流程段里的工序，按流程分组 */
export interface OperationGroup {
  routeId: string
  routeLabel: string
  routeStatus: DataStatus
  operationIds: string[]
}

/** 多层展开的一个节点：quantity 是做 1 个顶层产品（顶层 BOM 基本单位）需要多少 */
export interface TreeNode {
  materialId: string
  materialCode: string | null
  materialName: string | null
  materialType: string | null
  operationCode: string | null
  quantity: number | null
  unit: string | null
  bomId: string | null
  bomRevision: string | null
  noBom: boolean
  error: string | null
  children: TreeNode[]
}

export interface Change {
  /** HEADER 表头，或"行号/物料编码"、"行号/物料编码/替代料编码" */
  target: string
  /** 字段名；ADDED / REMOVED 表示整行新增或删除 */
  field: string
  before: string | null
  after: string | null
}

export interface ChangeView {
  action: 'CREATE' | 'COPY' | 'UPDATE' | 'ACTIVATE' | 'DEACTIVATE'
  source: BomSource
  changes: Change[]
  changedBy: string
  changedAt: string
}

const BASE = '/api/masterdata/boms'

export const bomApi = {
  list: () => request<BomView[]>('GET', BASE),
  formOptions: () => request<FormOptions>('GET', `${BASE}/form-options`),
  operationGroups: (materialId: string) =>
    request<OperationGroup[]>('GET', `${BASE}/operation-groups?materialId=${encodeURIComponent(materialId)}`),
  get: (id: string) => request<BomView>('GET', `${BASE}/${id}`),
  tree: (id: string) => request<TreeNode[]>('GET', `${BASE}/${id}/tree`),
  changes: (id: string) => request<ChangeView[]>('GET', `${BASE}/${id}/changes`),
  create: (body: CreateBom) => request<BomView>('POST', BASE, { body }),
  update: (id: string, body: UpdateBom) => request<BomView>('PUT', `${BASE}/${id}`, { body }),
  /** 复制为新版本；materialId 不填 = 同一个产品 */
  copy: (id: string, revision: string, materialId?: string) =>
    request<BomView>('POST', `${BASE}/${id}/copy`, { body: { revision, materialId } }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}
