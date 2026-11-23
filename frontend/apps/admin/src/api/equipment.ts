// 设备台账接口（2026-11-21 决策，第 1 批）。
// - 厂家、设备类别、能做的工序、告警代码都跟着设备型号；
// - 生产设备挂在工位上（多对多），只能挂型号能做的工序对应的工位，产线、车间、工序从工位推出来；
//   非生产设备填所在车间、环境区；
// - 资产状态：安装调试 → 在用 ⇄ 闲置 → 报废 → 已处置；现在手动改，每次改动记一条记录。
import { download, request } from './http'
import type { DataStatus } from '@/components/status/dataStatus'
import type { EquipmentCategory } from './equipmentModel'

export type AssetStatus = 'COMMISSIONING' | 'IN_USE' | 'IDLE' | 'SCRAPPED' | 'DISPOSED'
export const ASSET_STATUSES: AssetStatus[] = ['COMMISSIONING', 'IN_USE', 'IDLE', 'SCRAPPED', 'DISPOSED']
/** 报废、已处置的设备不能挂工位 */
export const mountable = (s: AssetStatus) => s !== 'SCRAPPED' && s !== 'DISPOSED'

export interface StationRef {
  id: string
  code: string
  name: string
  lineCode: string
  lineName: string
  workshopName: string | null
  operationId: string | null
  operationCode: string | null
  operationNames: Record<string, string>
  status: DataStatus
}

export interface EquipmentView {
  id: string
  code: string
  name: string | null
  modelId: string | null
  modelCode: string | null
  modelName: string | null
  category: EquipmentCategory | null
  supplierName: string | null
  grade: string | null
  assetStatus: AssetStatus
  assetNo: string | null
  serialNo: string | null
  manufactureDate: string | null
  arrivalDate: string | null
  acceptanceDate: string | null
  stations: StationRef[]
  workshopId: string | null
  workshopName: string | null
  envZoneId: string | null
  envZoneName: string | null
  responsibleUserId: string | null
  responsibleUserName: string | null
  departmentId: string | null
  departmentName: string | null
  status: DataStatus
  missing: string[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

export interface ModelOption {
  id: string
  code: string
  name: string | null
  category: EquipmentCategory
  supplierName: string | null
  operationIds: string[]
  status: DataStatus
}

export interface PlaceOption {
  id: string
  code: string
  name: string | null
  status: DataStatus
}

export interface EquipmentFormOptions {
  models: ModelOption[]
  stations: StationRef[]
  workshops: PlaceOption[]
  envZones: PlaceOption[]
  users: PlaceOption[]
  departments: PlaceOption[]
}

export interface AssetLog {
  fromStatus: AssetStatus | null
  toStatus: AssetStatus
  changedOn: string
  remark: string | null
  changedBy: string
  changedAt: string
}

export interface EquipmentBody {
  code: string
  name: string | null
  modelId: string | null
  grade: string | null
  assetNo: string | null
  serialNo: string | null
  manufactureDate: string | null
  arrivalDate: string | null
  acceptanceDate: string | null
  stationIds: string[]
  workshopId: string | null
  envZoneId: string | null
  responsibleUserId: string | null
  departmentId: string | null
  remark: string | null
  ext: Record<string, unknown>
}

/** 可以批量修改的字段（一批设备通常相同的信息） */
export type BatchField = 'MODEL' | 'GRADE' | 'WORKSHOP' | 'ENV_ZONE' | 'RESPONSIBLE_USER' | 'DEPARTMENT'
export const BATCH_FIELDS: BatchField[] = ['MODEL', 'GRADE', 'WORKSHOP', 'ENV_ZONE', 'RESPONSIBLE_USER', 'DEPARTMENT']

/** 只改 fields 里列出的字段；列出了但值为空 = 清空 */
export interface BatchUpdate {
  ids: string[]
  fields: BatchField[]
  modelId: string | null
  grade: string | null
  workshopId: string | null
  envZoneId: string | null
  responsibleUserId: string | null
  departmentId: string | null
}

export interface ImportResult {
  created: number
  updated: number
  errors: string[]
}

const BASE = '/api/masterdata/equipment'

export const equipmentApi = {
  list: () => request<EquipmentView[]>('GET', BASE),
  get: (id: string) => request<EquipmentView>('GET', `${BASE}/${id}`),
  formOptions: () => request<EquipmentFormOptions>('GET', `${BASE}/form-options`),
  assetLogs: (id: string) => request<AssetLog[]>('GET', `${BASE}/${id}/asset-logs`),
  create: (body: EquipmentBody & { assetStatus: AssetStatus; activate: boolean }) =>
    request<EquipmentView>('POST', BASE, { body }),
  update: (id: string, body: EquipmentBody & { version: number }) =>
    request<EquipmentView>('PUT', `${BASE}/${id}`, { body }),
  changeAssetStatus: (id: string, body: { assetStatus: AssetStatus; changedOn: string | null; remark: string | null }) =>
    request<EquipmentView>('POST', `${BASE}/${id}/asset-status`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
  batchUpdate: (body: BatchUpdate) => request<void>('POST', `${BASE}/batch-update`, { body }),
  exportExcel: () => download(`${BASE}/export`),
  downloadTemplate: () => download(`${BASE}/import-template`),
  importExcel: (file: File, activate: boolean) => {
    const form = new FormData()
    form.append('file', file)
    return request<ImportResult>('POST', `${BASE}/import`, { body: form, query: { activate } })
  },
}
