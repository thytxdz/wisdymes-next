// 工艺流程接口（2026-11-20 决策，同日改为"分段正向搭建"）：一个流程 = 1～多段 + 0～多条 NG 分支。
// 段 = 在同一组产线上连续做完的几道工序，做完流向"下一段"的第一步；几段流向同一段就是合并（Y 型）。
// 同一道工序在一个流程里只出现一次。只有草稿能改，启用过的版本要复制为新版本再改。
import type { components } from './schema'
import type { Polarity } from './operation'
import { request } from './http'

type Schemas = components['schemas']
export type BranchKind = Schemas['BranchView']['kind']
export type NgEnd = NonNullable<Schemas['BranchView']['endType']>
export type DataStatus = Schemas['RouteView']['status']
export type BranchInput = Schemas['BranchInput']
export type StepInput = Schemas['StepInput']
export type TimeLimitInput = Schemas['TimeLimitInput']
export type CreateRoute = Schemas['CreateRoute']
export type UpdateRoute = Schemas['UpdateRoute']

export interface LineRef {
  id: string
  code: string
  name: string | null
  status: DataStatus
}

/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export interface StepView {
  operationId: string
  operationCode: string | null
  operationNames: Record<string, string>
  operationPolarity: Polarity | null
  operationStatus: DataStatus | null
  judgeable: boolean
  seq: number
  safeTransferMinutes: number | null
  minProcessSeconds: number | null
  maxProcessSeconds: number | null
  cycleSeconds: number | null
  wipUnit: string | null
  semiUnit: string | null
  semiFactor: number | null
  finishedUnit: string | null
  finishedFactor: number | null
  yieldPercent: number | null
  maxRefeeds: number | null
  remark: string | null
}

export interface BranchView {
  id: string
  kind: BranchKind
  sortOrder: number
  outputMaterialId: string | null
  outputMaterialCode: string | null
  outputMaterialName: string | null
  /** 段：流向第几段（branches 里的下标），空 = 最后一段 */
  next: number | null
  /** NG 分支：从哪一步的 NG 出来 */
  targetOperationId: string | null
  endType: NgEnd | null
  returnOperationId: string | null
  lines: LineRef[]
  steps: StepView[]
}

/**
 * 跨工序时间限制：起始工序完成 → 结束工序进站，最短、最长（分钟）。
 * 结束工序在起始工序后面、不相邻；两道都不能是 NG 分支里的步骤。
 */
export interface TimeLimitView {
  fromOperationId: string
  fromOperationCode: string | null
  toOperationId: string
  toOperationCode: string | null
  minMinutes: number | null
  maxMinutes: number | null
  remark: string | null
}

export interface CoverageGap {
  operationId: string
  operationCode: string
  lineId: string
  lineCode: string
}

export interface RouteView {
  id: string
  productId: string
  productCode: string | null
  productName: string | null
  revision: string
  names: Record<string, string>
  status: DataStatus
  missing: string[]
  stepCount: number
  lines: LineRef[]
  branches: BranchView[]
  timeLimits: TimeLimitView[]
  gaps: CoverageGap[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

export interface ProductOption {
  id: string
  code: string
  name: string | null
  spec: string | null
  status: DataStatus
}

export interface OperationChoice {
  id: string
  code: string
  names: Record<string, string>
  polarity: Polarity
  areaName: string | null
  status: DataStatus
  /** 有参与判定的产品结果参数，可以拉出 NG 分支 */
  judgeable: boolean
  /** 有这道工序的启用工位的产线 */
  lineIds: string[]
}

/** 计量单位（步骤的在制品、半成品、成品单位） */
export interface UnitOption {
  code: string
  names: Record<string, string>
  status: DataStatus
}

export interface FormOptions {
  products: ProductOption[]
  operations: OperationChoice[]
  lines: LineRef[]
  units: UnitOption[]
}

export const NG_ENDS: NgEnd[] = ['RETURN', 'HOLD']

const BASE = '/api/masterdata/routes'

export const routeApi = {
  list: () => request<RouteView[]>('GET', BASE),
  formOptions: () => request<FormOptions>('GET', `${BASE}/form-options`),
  get: (id: string) => request<RouteView>('GET', `${BASE}/${id}`),
  create: (body: CreateRoute) => request<RouteView>('POST', BASE, { body }),
  update: (id: string, body: UpdateRoute) => request<RouteView>('PUT', `${BASE}/${id}`, { body }),
  /** 复制为新版本；productId 不填 = 同一个产品 */
  copy: (id: string, revision: string, productId?: string) =>
    request<RouteView>('POST', `${BASE}/${id}/copy`, { body: { revision, productId } }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}
