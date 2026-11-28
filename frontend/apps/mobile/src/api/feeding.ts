// 上料、下料（2026-11-26）：和管理端、工位终端同一套接口；上料、下料带防重复提交的请求号。
import type { components } from '@admin-api/schema'
import { request } from './http'

type Schemas = components['schemas']

export type FeedingPoint = Schemas['FeedingPointContext']
export type FeedingLoad = Schemas['FeedingLoadView']
export type LotCandidate = Schemas['FeedingLotCandidate']
export type LoadResult = Schemas['FeedingLoadResult']
export interface LoadInput {
  pointCode: string
  lotNo: string
  materialId?: string
  quantity?: number
  previousRemaining?: number
}

const FEEDING = '/api/production/feeding'

export const feedingApi = {
  point: (code: string) => request<FeedingPoint>('GET', `${FEEDING}/points/${encodeURIComponent(code)}`),
  lots: (pointCode: string, lotNo: string) =>
    request<LotCandidate[]>('GET', `${FEEDING}/lots`, { query: { pointCode, lotNo } }),
  load: (body: LoadInput, requestId: string) =>
    request<LoadResult>('POST', `${FEEDING}/load`, { body, headers: { 'Idempotency-Key': requestId } }),
  unload: (loadId: string, remaining: number | undefined, requestId: string) =>
    request<FeedingLoad>('POST', `${FEEDING}/unload`, {
      body: { loadId, remaining },
      headers: { 'Idempotency-Key': requestId },
    }),
}
