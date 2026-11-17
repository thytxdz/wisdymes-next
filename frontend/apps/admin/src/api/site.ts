// 工厂信息接口。类型来自后端生成的 schema.d.ts。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type SiteView = Schemas['SiteView']
export type UpdateSite = Schemas['UpdateSite']

const BASE = '/api/platform/site'

export const siteApi = {
  get: () => request<SiteView>('GET', BASE),
  update: (body: UpdateSite) => request<SiteView>('PUT', BASE, { body }),
}
