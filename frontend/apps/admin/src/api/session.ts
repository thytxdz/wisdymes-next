// 在线用户接口。
import type { components } from './schema'
import { request } from './http'

export type OnlineSession = components['schemas']['OnlineSession']

export const sessionApi = {
  list: () => request<OnlineSession[]>('GET', '/api/platform/sessions'),
  terminate: (sessionId: string) => request<void>('DELETE', `/api/platform/sessions/${sessionId}`),
}
