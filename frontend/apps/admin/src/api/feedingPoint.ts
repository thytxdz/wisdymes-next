// 上料点接口（2026-11-22 决策）：
// - 设备型号上定上料点模板，这个型号的每台设备自动带出上料点（编码 = 设备编码-模板编码），不手工改；
// - 公共上料点手工建：几台设备共用（关联的设备要做同一道工序）；
// - 允许的物料：具体物料或物料组；同一台设备的同一个物料可以配在多个上料点（A/B 轴接带）。
import { request } from './http'
import type { DataStatus } from '@/components/status/dataStatus'

export type FeedingKind = 'EQUIPMENT' | 'PUBLIC'

export interface FpRef {
  id: string
  code: string
  name: string | null
  status: DataStatus
}

export interface FpOperation {
  id: string
  code: string
  names: Record<string, string>
  status: DataStatus
}

/** 允许的物料或物料组（二选一） */
export interface Allowed {
  materialId: string | null
  materialGroupId: string | null
  code?: string | null
  name?: string | null
}

export interface FeedingPointView {
  id: string
  code: string
  name: string
  kind: FeedingKind
  templateId: string | null
  operationId: string | null
  operationCode: string | null
  operationNames: Record<string, string>
  lineId: string | null
  lineName: string | null
  /** 设备上料点：所属设备；公共上料点：关联的设备 */
  equipment: FpRef[]
  allowed: Allowed[]
  status: DataStatus
  remark: string | null
  version: number
  updatedBy: string
  updatedAt: string
}

export interface FpTemplate {
  id: string | null
  code: string
  name: string
  operationId: string | null
  allowed: Allowed[]
  equipmentCount?: number
}

export interface FpModel {
  id: string
  code: string
  name: string | null
  operationIds: string[]
  equipmentCount: number
  templateCount: number
  status: DataStatus
}

export interface FpEquipment {
  id: string
  code: string
  name: string | null
  modelId: string | null
  operationIds: string[]
  lineIds: string[]
  status: DataStatus
}

export interface FpFormOptions {
  models: FpModel[]
  equipment: FpEquipment[]
  operations: FpOperation[]
  lines: FpRef[]
  materials: FpRef[]
  materialGroups: FpRef[]
}

export interface PublicPointBody {
  code: string
  name: string
  operationId: string | null
  lineId: string | null
  equipmentIds: string[]
  allowed: Allowed[]
  remark: string | null
}

const BASE = '/api/masterdata/feeding-points'

export const feedingPointApi = {
  list: () => request<FeedingPointView[]>('GET', BASE),
  formOptions: () => request<FpFormOptions>('GET', `${BASE}/form-options`),
  create: (body: PublicPointBody) => request<FeedingPointView>('POST', BASE, { body }),
  update: (id: string, body: PublicPointBody & { version: number }) => request<FeedingPointView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
  templates: (modelId: string) => request<FpTemplate[]>('GET', `${BASE}/templates/${modelId}`),
  saveTemplates: (modelId: string, templates: FpTemplate[]) =>
    request<FpTemplate[]>('PUT', `${BASE}/templates/${modelId}`, {
      body: {
        templates: templates.map((t) => ({
          id: t.id,
          code: t.code,
          name: t.name,
          operationId: t.operationId,
          allowed: t.allowed.map((a) => ({ materialId: a.materialId, materialGroupId: a.materialGroupId })),
        })),
      },
    }),
}

/** 允许物料下拉的值：物料 m:<id>，物料组 g:<id> */
export const allowedKey = (a: Allowed) => (a.materialId ? `m:${a.materialId}` : `g:${a.materialGroupId}`)
export const allowedFromKey = (key: string): Allowed =>
  key.startsWith('m:') ? { materialId: key.slice(2), materialGroupId: null } : { materialId: null, materialGroupId: key.slice(2) }
