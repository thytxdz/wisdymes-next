// 登录日志接口。
import type { components, paths } from './schema'
import { request } from './http'

export type LoginLogView = components['schemas']['LoginLogView']
export type LoginLogPage = components['schemas']['PageResultLoginLogView']
export type LoginLogSearch = NonNullable<paths['/api/platform/login-logs']['get']['parameters']['query']>

export const LOGIN_EVENTS = ['LOGIN', 'LOGIN_FAILED', 'LOCKED', 'LOGOUT', 'REPLACED', 'TERMINATED'] as const

export const loginLogApi = {
  search: (query: LoginLogSearch) => request<LoginLogPage>('GET', '/api/platform/login-logs', { query }),
}
