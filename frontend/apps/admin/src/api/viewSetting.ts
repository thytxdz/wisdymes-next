// 页面设置（查询条件、表格列），每个用户各自一份。内容格式见 components/list/types.ts。
import type { ViewSettings } from '@/components/list/types'
import { request } from './http'

const base = (viewKey: string) => `/api/platform/view-settings/${viewKey}`

export const viewSettingApi = {
  get: (viewKey: string) => request<ViewSettings>('GET', base(viewKey)),
  save: (viewKey: string, settings: ViewSettings) => request<void>('PUT', base(viewKey), { body: settings }),
  reset: (viewKey: string) => request<void>('DELETE', base(viewKey)),
}
