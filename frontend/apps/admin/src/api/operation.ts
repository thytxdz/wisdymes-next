// 工序接口（2026-11-19 决策）：工序只定义"这一步做什么、有哪些参数"，和产品无关。参数随工序一起保存，
// 2026-11-21 改成三类（对齐客户的控制计划）：产品特性（已经产出的产品，放工艺标准）、过程特性（正在加工的状态）、
// 设备设定（这两类放配方）。
import type { components } from './schema'
import { download, request } from './http'

type Schemas = components['schemas']
export type Polarity = Schemas['OperationView']['polarity']
export type ParamType = Schemas['ParamView']['paramType']
export type ParamDataType = Schemas['ParamView']['dataType']
export type ParamSource = NonNullable<Schemas['ParamView']['source']>
export type CollectMode = NonNullable<Schemas['ParamView']['collectMode']>
/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export type ParamView = Omit<
  Schemas['ParamView'],
  'unit' | 'decimals' | 'source' | 'collectMode' | 'settingCode' | 'remark'
> & {
  unit: string | null
  decimals: number | null
  source: ParamSource | null
  collectMode: CollectMode | null
  settingCode: string | null
  remark: string | null
}
export type StationRef = Omit<Schemas['OperationStationRef'], 'name' | 'lineCode' | 'lineName'> & {
  name: string | null
  lineCode: string | null
  lineName: string | null
}
export type OperationView = Omit<
  Schemas['OperationView'],
  'areaId' | 'areaCode' | 'areaName' | 'remark' | 'params' | 'stations' | 'paramCounts'
> & {
  areaId: string | null
  areaCode: string | null
  areaName: string | null
  remark: string | null
  params: ParamView[]
  stations: StationRef[]
  paramCounts: Partial<Record<ParamType, number>>
}
export type ParamInput = Schemas['ParamInput']
export type CreateOperation = Schemas['CreateOperation']
export type UpdateOperation = Schemas['UpdateOperation']
export type OperationOption = Schemas['OperationOption']
export type ImportResult = Schemas['OperationImportResult']
export interface AreaOption {
  id: string
  code: string
  name: string | null
  status: 'DRAFT' | 'ACTIVE' | 'INACTIVE'
}

export const POLARITIES: Polarity[] = ['CATHODE', 'ANODE', 'NONE']
/** 页签顺序 */
export const PARAM_TYPES: ParamType[] = ['PRODUCT', 'PROCESS', 'SETTING']
export const DATA_TYPES: ParamDataType[] = ['NUMBER', 'TEXT', 'BOOLEAN']
export const SOURCES: ParamSource[] = ['EQUIPMENT', 'MANUAL']
export const COLLECT_MODES: CollectMode[] = ['PER_UNIT', 'SAMPLED']
export const PARAM_UNIT_DICT = 'masterdata.paramUnit'

const BASE = '/api/masterdata/operations'

export const operationApi = {
  list: () => request<OperationView[]>('GET', BASE),
  options: () => request<OperationOption[]>('GET', `${BASE}/options`),
  areaOptions: () => request<AreaOption[]>('GET', `${BASE}/area-options`),
  get: (id: string) => request<OperationView>('GET', `${BASE}/${id}`),
  create: (body: CreateOperation) => request<OperationView>('POST', BASE, { body }),
  update: (id: string, body: UpdateOperation) => request<OperationView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
  exportExcel: () => download(`${BASE}/export`),
  exportParams: () => download(`${BASE}/params/export`),
  downloadTemplate: () => download(`${BASE}/import-template`),
  downloadParamTemplate: () => download(`${BASE}/params/import-template`),
  importExcel: (file: File, activate: boolean) => {
    const form = new FormData()
    form.append('file', file)
    return request<ImportResult>('POST', `${BASE}/import`, { body: form, query: { activate } })
  },
  importParams: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return request<ImportResult>('POST', `${BASE}/params/import`, { body: form })
  },
}
