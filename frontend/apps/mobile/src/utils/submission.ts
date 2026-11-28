// 防重复提交（2026-11-26）：每次新的提交生成一个请求号（Idempotency-Key）。
// 服务器回复了（成功或被拒绝）→ 下次提交换新的请求号；网络断了（不知道服务器有没有处理）→ 保留请求号，
// 用户点"重试"时用同一个，服务器只会处理一次。
import { ApiError, NetworkError } from '@/api/http'

/** 生成请求号。不用 crypto.randomUUID：PDA 用 http://局域网地址 打开时不是安全上下文，没有这个函数 */
export function newRequestId(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 0x0f) | 0x40
  bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

export type Outcome<T> =
  | { kind: 'ok'; value: T }
  | { kind: 'rejected'; message: string }
  | { kind: 'network' }

export class Submission {
  private id = newRequestId()
  /** 上一次是不是网络失败（页面据此显示"重试"） */
  pendingRetry = false

  get requestId() {
    return this.id
  }

  /** 内容变了（换了批次、改了数量）：以前的请求号作废 */
  reset() {
    this.id = newRequestId()
    this.pendingRetry = false
  }

  async run<T>(send: (requestId: string) => Promise<T>): Promise<Outcome<T>> {
    try {
      const value = await send(this.id)
      this.reset()
      return { kind: 'ok', value }
    } catch (error) {
      if (error instanceof NetworkError) {
        this.pendingRetry = true
        return { kind: 'network' }
      }
      this.reset()
      return { kind: 'rejected', message: error instanceof ApiError ? error.message : String(error) }
    }
  }
}
