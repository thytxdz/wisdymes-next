// 生产管理接口（2026-11-24 决策）：生产计划 → 生产订单 → 生产工单（订单按 BOM 层级拆）→ 生产批次（挂在订单下、跨工段）。
// 类型全部来自后端生成的 schema.d.ts；可能为空的字段这里改正。
import type { components, paths } from './schema'
import { request } from './http'

type Schemas = components['schemas']

export type OrderStatus = Schemas['OrderView']['status']
export type BatchStatus = Schemas['BatchView']['status']
export type BatchMode = Schemas['OrderView']['batchMode']
export type SplitReason = NonNullable<Schemas['SplitInput']['reason']>
export type ProductRef = Omit<Schemas['ProductRef'], 'name' | 'spec' | 'unit'> & {
  name: string | null
  spec: string | null
  unit: string | null
}

type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

// ---------- 计划 ----------
export type PlanItemView = Nullable<Schemas['PlanItemView'], 'productCode' | 'productName' | 'unit' | 'remark'>
export type PlanView = Omit<Nullable<Schemas['PlanView'], 'remark'>, 'items'> & { items: PlanItemView[] }
export type PlanInput = Schemas['PlanInput']
export type PlanOption = Schemas['PlanOption']

// ---------- 订单 ----------
export type OrderView = Omit<
  Nullable<
    Schemas['OrderView'],
    | 'planId'
    | 'planCode'
    | 'planStart'
    | 'planEnd'
    | 'shortReason'
    | 'releasedBy'
    | 'releasedAt'
    | 'completedBy'
    | 'completedAt'
    | 'remark'
  >,
  'product'
> & { product: ProductRef }
export type OrderInput = Schemas['OrderInput']
export type OrderSearch = NonNullable<paths['/api/planning/orders']['get']['parameters']['query']>
export type OrderPage = Omit<Schemas['PageResultOrderView'], 'items'> & { items: OrderView[] }
export type OrderDetail = { order: OrderView; workOrders: WorkOrderView[]; batches: BatchView[] }
export type ReleaseNode = Omit<Nullable<Schemas['ReleaseNode'], 'bomRevision'>, 'material'> & { material: ProductRef }
export type RouteOption = Schemas['RouteOption']

// ---------- 工单 ----------
export type WorkOrderView = Omit<
  Nullable<
    Schemas['WorkOrderView'],
    'orderId' | 'orderCode' | 'parentId' | 'bomRevision' | 'routeRevision' | 'planStart' | 'planEnd' | 'shortReason' | 'remark'
  >,
  'material'
> & { material: ProductRef }
export type WorkOrderInput = Schemas['WorkOrderInput']
export type WorkOrderSearch = NonNullable<paths['/api/planning/work-orders']['get']['parameters']['query']>
export type WorkOrderPage = Omit<Schemas['PageResultWorkOrderView'], 'items'> & { items: WorkOrderView[] }
export type BomLineView = Nullable<
  Schemas['BomLineView'],
  | 'operationCode'
  | 'materialName'
  | 'materialType'
  | 'quantity'
  | 'unit'
  | 'processLoss'
  | 'operationalLoss'
  | 'fixedLoss'
  | 'standardQuantity'
  | 'requiredQuantity'
  | 'childWorkOrderId'
  | 'childWorkOrderCode'
>
export type StepView = Nullable<Schemas['OrderStepView'], 'yieldPercent' | 'wipUnit'>
export type WorkOrderDetail = { workOrder: WorkOrderView; bom: BomLineView[]; steps: StepView[]; batches: BatchView[] }

// ---------- 批次 ----------
export type BatchWorkOrderView = Omit<Schemas['BatchWorkOrderView'], 'material'> & { material: ProductRef }
export type MaterialChangeView = Nullable<Schemas['MaterialChangeView'], 'operationCode' | 'fromMaterialId' | 'fromMaterialCode' | 'remark'>
export type BatchView = Omit<
  Nullable<
    Schemas['BatchView'],
    | 'orderId'
    | 'orderCode'
    | 'parentId'
    | 'parentCode'
    | 'unit'
    | 'planStart'
    | 'planEnd'
    | 'splitReason'
    | 'startOperationCode'
    | 'deviation'
    | 'startedAt'
    | 'releasedBy'
    | 'releasedAt'
    | 'completedBy'
    | 'completedAt'
    | 'remark'
  >,
  'product' | 'workOrders' | 'materialChanges'
> & { product: ProductRef | null; workOrders: BatchWorkOrderView[]; materialChanges: MaterialChangeView[] }
export type BatchInput = Schemas['BatchInput']
export type BatchSearch = NonNullable<paths['/api/planning/batches']['get']['parameters']['query']>
export type BatchPage = Omit<Schemas['PageResultBatchView'], 'items'> & { items: BatchView[] }
export type StepPlanView = Schemas['StepPlanView']
export type BatchDetail = { batch: BatchView; stepPlans: StepPlanView[]; children: BatchView[] }
export type SplitInput = Schemas['SplitInput']
export type SplitOption = Schemas['SplitOption']

export const ORDER_STATUSES: OrderStatus[] = ['DRAFT', 'RELEASED', 'IN_PROGRESS', 'COMPLETED']
export const BATCH_STATUSES: BatchStatus[] = ['DRAFT', 'RELEASED', 'IN_PROGRESS', 'PAUSED', 'COMPLETED']
export const SPLIT_REASONS: SplitReason[] = ['PROCESS_CHANGE', 'MATERIAL_TRIAL', 'OTHER']

const ORDERS = '/api/planning/orders'
const WORK_ORDERS = '/api/planning/work-orders'
const BATCHES = '/api/planning/batches'
const PLANS = '/api/planning/plans'

export const planApi = {
  list: (keyword?: string, date?: string) => request<PlanView[]>('GET', PLANS, { query: { keyword, date } }),
  options: () => request<PlanOption[]>('GET', `${PLANS}/options`),
  get: (id: string) => request<PlanView>('GET', `${PLANS}/${id}`),
  create: (body: PlanInput) => request<PlanView>('POST', PLANS, { body }),
  update: (id: string, body: PlanInput) => request<PlanView>('PUT', `${PLANS}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${PLANS}/${id}`),
}

export const orderApi = {
  search: (query: OrderSearch) => request<OrderPage>('GET', ORDERS, { query }),
  products: (keyword?: string) => request<ProductRef[]>('GET', `${ORDERS}/products`, { query: { keyword } }),
  materials: (keyword?: string) => request<ProductRef[]>('GET', `${ORDERS}/materials`, { query: { keyword } }),
  routes: (productId: string) => request<RouteOption[]>('GET', `${ORDERS}/products/${productId}/routes`),
  get: (id: string) => request<OrderDetail>('GET', `${ORDERS}/${id}`),
  create: (body: OrderInput) => request<OrderView>('POST', ORDERS, { body }),
  update: (id: string, body: OrderInput) => request<OrderView>('PUT', `${ORDERS}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${ORDERS}/${id}`),
  releasePreview: (id: string) => request<{ nodes: ReleaseNode[] }>('GET', `${ORDERS}/${id}/release-preview`),
  release: (id: string, body: { routes: Record<string, string>; excluded: string[]; version: number }) =>
    request<OrderDetail>('POST', `${ORDERS}/${id}/release`, { body }),
  withdraw: (id: string, version: number) => request<OrderView>('POST', `${ORDERS}/${id}/withdraw`, { body: { version } }),
  complete: (id: string, shortReason: string | null, version: number) =>
    request<OrderView>('POST', `${ORDERS}/${id}/complete`, { body: { shortReason, version } }),
}

export const workOrderApi = {
  search: (query: WorkOrderSearch) => request<WorkOrderPage>('GET', WORK_ORDERS, { query }),
  get: (id: string) => request<WorkOrderDetail>('GET', `${WORK_ORDERS}/${id}`),
  create: (body: WorkOrderInput) => request<WorkOrderView>('POST', WORK_ORDERS, { body }),
  update: (id: string, body: WorkOrderInput) => request<WorkOrderView>('PUT', `${WORK_ORDERS}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${WORK_ORDERS}/${id}`),
  releasePreview: (id: string) => request<{ nodes: ReleaseNode[] }>('GET', `${WORK_ORDERS}/${id}/release-preview`),
  release: (id: string, body: { routes: Record<string, string>; excluded: string[]; version: number }) =>
    request<WorkOrderDetail>('POST', `${WORK_ORDERS}/${id}/release`, { body }),
  withdraw: (id: string, version: number) =>
    request<WorkOrderView>('POST', `${WORK_ORDERS}/${id}/withdraw`, { body: { version } }),
  complete: (id: string, shortReason: string | null, version: number) =>
    request<WorkOrderView>('POST', `${WORK_ORDERS}/${id}/complete`, { body: { shortReason, version } }),
}

export type BatchAction = 'release' | 'withdraw' | 'pause' | 'resume' | 'complete'

export const batchApi = {
  search: (query: BatchSearch) => request<BatchPage>('GET', BATCHES, { query }),
  get: (id: string) => request<BatchDetail>('GET', `${BATCHES}/${id}`),
  create: (body: BatchInput) => request<BatchView>('POST', BATCHES, { body }),
  update: (id: string, body: BatchInput) => request<BatchView>('PUT', `${BATCHES}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BATCHES}/${id}`),
  act: (id: string, action: BatchAction, version: number) =>
    request<BatchView>('POST', `${BATCHES}/${id}/${action}`, { body: { version } }),
  splitOptions: (id: string) => request<SplitOption[]>('GET', `${BATCHES}/${id}/split-options`),
  split: (body: SplitInput) => request<BatchView>('POST', `${BATCHES}/split`, { body }),
}

/** 批次在这个状态下能做哪些动作（按钮还要再看权限） */
export function batchActions(status: BatchStatus): BatchAction[] {
  switch (status) {
    case 'DRAFT':
      return ['release']
    case 'RELEASED':
      return ['withdraw', 'pause', 'complete']
    case 'IN_PROGRESS':
      return ['pause', 'complete']
    case 'PAUSED':
      return ['resume', 'complete']
    default:
      return []
  }
}

/** 数量显示：去掉多余的 0，千分位 */
export function qty(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === '') return ''
  const n = Number(value)
  return Number.isFinite(n) ? n.toLocaleString(undefined, { maximumFractionDigits: 3 }) : String(value)
}

// ---------- 工单工艺快照（2026-11-29）：下达时复制工艺标准和配方成 v1；变更就升版，新版立即生效，旧版失效 ----------
type NullableSpec<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }
export type SpecRevision = NullableSpec<Schemas['RevisionView'], 'standardRevision' | 'reason'>
export type SpecItem = NullableSpec<
  Schemas['SpecItem'],
  | 'unit'
  | 'lower'
  | 'target'
  | 'upper'
  | 'targetText'
  | 'recipeType'
  | 'recipeRevision'
  | 'equipmentModelCode'
  | 'equipmentRecipeCode'
>
export type OperationSpec = Omit<Schemas['OperationSpec'], 'limits' | 'settings'> & {
  limits: SpecItem[]
  settings: SpecItem[]
}
export interface SpecItemChange {
  itemId: string
  lower: number | null
  target: number | null
  upper: number | null
  targetText: string | null
}

export const workOrderSpecApi = {
  revisions: (id: string) => request<SpecRevision[]>('GET', `${WORK_ORDERS}/${id}/spec-revisions`),
  items: (id: string, revision: number) =>
    request<OperationSpec[]>('GET', `${WORK_ORDERS}/${id}/spec-revisions/${revision}`),
  upgrade: (id: string, reason: string, changes: SpecItemChange[]) =>
    request<SpecRevision>('POST', `${WORK_ORDERS}/${id}/spec-revisions`, { body: { reason, changes } }),
}
