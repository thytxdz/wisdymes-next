// 页面使用统计接口（匿名：只统计次数，不记录是谁）。
import type { components } from './schema'
import { request } from './http'

export type PageUsage = components['schemas']['PageUsage']

export const pageUsageApi = {
  /** 打开页面时调用一次；失败不影响使用，所以不提示错误 */
  view: (pageKey: string) =>
    request<void>('POST', '/api/platform/page-usage/views', { body: { pageKey } }).catch(() => undefined),
  usage: (days: number) => request<PageUsage[]>('GET', '/api/platform/page-usage', { query: { days } }),
}
