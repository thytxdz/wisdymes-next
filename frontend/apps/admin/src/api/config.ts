// 系统配置接口（含"登录与安全设置"）。配置项由后端代码声明，这里只读取和保存值。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type ConfigGroupView = Schemas['ConfigGroupView']
export type ConfigSectionView = Schemas['ConfigSectionView']
export type ConfigItemView = Schemas['ConfigItemView']
/** 配置值：开关是布尔值，整数是数字，文本和下拉是字符串 */
export type ConfigValue = boolean | number | string

const BASE = '/api/platform/config'

export const configApi = {
  list: (standalone: boolean) => request<ConfigGroupView[]>('GET', BASE, { query: { standalone } }),
  get: (group: string) => request<ConfigGroupView>('GET', `${BASE}/${group}`),
  save: (group: string, items: { key: string; value: ConfigValue; version?: number | null }[]) =>
    request<ConfigGroupView>('PUT', `${BASE}/${group}`, { body: { items } }),
  reset: (group: string, keys: string[]) =>
    request<ConfigGroupView>('POST', `${BASE}/${group}/reset`, { body: { keys } }),
}
