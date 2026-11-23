// 设备型号接口（2026-11-21 决策）：厂家选供应商（类型里有"设备"的）；一个型号可以做多道工序
// （例如同一型号的 OCV 测试仪做 OCV1 和 OCV2）。配方按"产品 + 工序 + 设备型号"维护。
// 以后做设备模块时扩充：设备挂在型号下、不同厂家的参数编码映射。
import { request } from './http'
import type { DataStatus } from '@/components/status/dataStatus'

export interface ModelOperation {
  id: string
  code: string
  names: Record<string, string>
  status: DataStatus
}

export interface ModelSupplier {
  id: string
  code: string
  name: string | null
  status: DataStatus
}

/** 设备类别：只有生产类型号要求选工序 */
export type EquipmentCategory = 'PRODUCTION' | 'INSPECTION' | 'ENVIRONMENT' | 'ENERGY' | 'AUXILIARY'
export const EQUIPMENT_CATEGORIES: EquipmentCategory[] = ['PRODUCTION', 'INSPECTION', 'ENVIRONMENT', 'ENERGY', 'AUXILIARY']

export type AlarmLevel = 'INFO' | 'WARNING' | 'FAULT'
export const ALARM_LEVELS: AlarmLevel[] = ['INFO', 'WARNING', 'FAULT']

/** 告警代码：告警号是设备厂家定的，按型号维护 */
export interface ModelAlarm {
  code: string
  /** 各语言的告警内容 */
  names: Record<string, string>
  /** INFO 提示、WARNING 告警（不停机）、FAULT 故障停机 */
  level: AlarmLevel
  /** 处理建议 */
  handling: string | null
}

export interface EquipmentModelView {
  id: string
  code: string
  name: string | null
  category: EquipmentCategory
  supplierId: string | null
  supplierCode: string | null
  supplierName: string | null
  /** 能做的工序（按选择的先后） */
  operations: ModelOperation[]
  alarmCount: number
  /** 告警代码（列表里为空，取单条时才带） */
  alarms: ModelAlarm[]
  status: DataStatus
  missing: string[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

interface EquipmentModelBody {
  code: string
  name: string | null
  category: EquipmentCategory
  supplierId: string | null
  operationIds: string[]
  alarms: ModelAlarm[]
  remark: string | null
  ext: Record<string, unknown>
}

const BASE = '/api/masterdata/equipment-models'

export const equipmentModelApi = {
  list: () => request<EquipmentModelView[]>('GET', BASE),
  get: (id: string) => request<EquipmentModelView>('GET', `${BASE}/${id}`),
  /** 弹窗里的选项：工序、设备厂家（供应商类型里有"设备"的） */
  formOptions: () => request<{ operations: ModelOperation[]; suppliers: ModelSupplier[] }>('GET', `${BASE}/form-options`),
  create: (body: EquipmentModelBody & { activate: boolean }) => request<EquipmentModelView>('POST', BASE, { body }),
  update: (id: string, body: EquipmentModelBody & { version: number }) =>
    request<EquipmentModelView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}
