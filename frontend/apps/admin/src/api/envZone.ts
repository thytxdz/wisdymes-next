// 区域（环境区）接口：区域本身，以及区域覆盖的工位（带有效期）。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
/** 环境标准：每一项上下限都可以不填（null），不填就不检查 */
export type Limits = { [K in keyof Schemas['Limits']]: number | null }
export type EnvZoneView = Omit<Schemas['EnvZoneView'], 'limits' | 'name'> & { limits: Limits; name: string | null }
export type CreateEnvZone = Omit<Schemas['CreateEnvZone'], 'limits'> & { limits: Limits }
export type UpdateEnvZone = Omit<Schemas['UpdateEnvZone'], 'limits'> & { limits: Limits }
export type CoverageView = Omit<Schemas['CoverageView'], 'validTo' | 'lineCode' | 'lineName'> & {
  validTo: string | null
  lineCode: string | null
  lineName: string | null
}
/** 选择用的选项（厂区、工位）；工位的 description 是"产线 / 车间" */
export type ChoiceView = Omit<Schemas['ChoiceView'], 'description'> & { description: string | null }

const BASE = '/api/masterdata/env-zones'

export const envZoneApi = {
  list: () => request<EnvZoneView[]>('GET', BASE),
  sites: () => request<ChoiceView[]>('GET', `${BASE}/sites`),
  stationOptions: (id: string) => request<ChoiceView[]>('GET', `${BASE}/${id}/station-options`),
  create: (body: CreateEnvZone) => request<EnvZoneView>('POST', BASE, { body: body as Schemas['CreateEnvZone'] }),
  update: (id: string, body: UpdateEnvZone) =>
    request<EnvZoneView>('PUT', `${BASE}/${id}`, { body: body as Schemas['UpdateEnvZone'] }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
  stations: (id: string) => request<CoverageView[]>('GET', `${BASE}/${id}/stations`),
  addStations: (id: string, stationIds: string[], validFrom: string | null) =>
    request<CoverageView[]>('POST', `${BASE}/${id}/stations`, { body: { stationIds, validFrom: validFrom ?? undefined } }),
  endCoverage: (id: string, coverageId: string, validTo: string | null) =>
    request<CoverageView[]>('POST', `${BASE}/${id}/stations/${coverageId}/end`, { body: { validTo: validTo ?? undefined } }),
  removeCoverage: (id: string, coverageId: string) =>
    request<CoverageView[]>('DELETE', `${BASE}/${id}/stations/${coverageId}`),
}
