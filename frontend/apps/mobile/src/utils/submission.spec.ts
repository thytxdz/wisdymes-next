import { describe, expect, it } from 'vitest'
import { ApiError, NetworkError } from '@/api/http'
import { newRequestId, Submission } from './submission'

describe('Submission（防重复提交）', () => {
  it('请求号是 UUID v4 格式，每次不同', () => {
    const a = newRequestId()
    expect(a).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
    expect(newRequestId()).not.toBe(a)
  })

  it('网络失败：保留请求号，重试用同一个', async () => {
    const s = new Submission()
    const used: string[] = []
    const first = await s.run(async (id) => {
      used.push(id)
      throw new NetworkError('network')
    })
    expect(first.kind).toBe('network')
    expect(s.pendingRetry).toBe(true)
    const second = await s.run(async (id) => {
      used.push(id)
      return 'done'
    })
    expect(second).toEqual({ kind: 'ok', value: 'done' })
    expect(used[0]).toBe(used[1])
  })

  it('成功或被服务器拒绝后，下次提交换新的请求号', async () => {
    const s = new Submission()
    const before = s.requestId
    const rejected = await s.run(async () => {
      throw new ApiError(400, 'production.feeding.blocked', '不能上料')
    })
    expect(rejected).toEqual({ kind: 'rejected', message: '不能上料' })
    expect(s.requestId).not.toBe(before)
    const id2 = s.requestId
    await s.run(async () => 1)
    expect(s.requestId).not.toBe(id2)
  })
})
