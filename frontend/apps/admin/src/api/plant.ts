// 工厂结构接口（厂区、工段、产线、工位、车间）。后端返回平铺的列表，树由 views/masterdata/plant/plantTree.ts 拼出来。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type PlantKind = Schemas['PlantUnitView']['kind']
export type LineType = NonNullable<Schemas['PlantUnitView']['lineType']>
/** 生成的类型把可以为空的字段写成了必有的，这里改正：只对某种节点有意义的字段，其他节点为 null */
export type PlantUnitView = Omit<Schemas['PlantUnitView'], 'name' | 'parentId' | 'workshopId' | 'operationId' | 'lineType' | 'address'> & {
  /** 草稿可以先不填名称（启用前必填） */
  name: string | null
  parentId: string | null
  workshopId: string | null
  /** 工位做的工序（只有工位有） */
  operationId: string | null
  lineType: LineType | null
  address: string | null
}
export type CreatePlantUnit = Schemas['CreatePlantUnit']
export type UpdatePlantUnit = Schemas['UpdatePlantUnit']

export const LINE_TYPES: LineType[] = ['PRODUCTION', 'TRIAL']

const BASE = '/api/masterdata/plant-units'

export const plantApi = {
  list: () => request<PlantUnitView[]>('GET', BASE),
  create: (body: CreatePlantUnit) => request<PlantUnitView>('POST', BASE, { body }),
  update: (id: string, body: UpdatePlantUnit) => request<PlantUnitView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}
