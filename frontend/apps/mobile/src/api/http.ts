// 移动端调用后端接口的唯一入口（2026-11-26，和管理端的 http.ts 同样的规则）：
// 自动带防伪令牌和当前语言，出错时抛出 ApiError（message 已由后端按用户语言翻译好）；
// 网络断了（请求没到服务器或没收到回复）抛出 NetworkError，页面据此保留请求号让用户重试。
import { i18n } from '@/locales'

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message)
  }
}

/** 网络失败：不知道服务器有没有处理，重试时必须用同一个请求号 */
export class NetworkError extends Error {}

let onUnauthenticated: () => void = () => {}
export function setUnauthenticatedHandler(handler: () => void) {
  onUnauthenticated = handler
}

type Query = Record<string, string | number | boolean | undefined | null>

interface RequestOptions {
  query?: Query
  body?: unknown
  headers?: Record<string, string>
}

function xsrfToken(): string | undefined {
  return document.cookie
    .split('; ')
    .find((c) => c.startsWith('XSRF-TOKEN='))
    ?.slice('XSRF-TOKEN='.length)
}

function buildUrl(path: string, query?: Query): string {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '') params.append(key, String(value))
  }
  const text = params.toString()
  return text ? `${path}?${text}` : path
}

export async function request<T>(method: string, path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { ...options.headers, 'Accept-Language': i18n.global.locale.value }
  let body: string | undefined
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.body)
  }
  const token = xsrfToken()
  if (method !== 'GET' && token) headers['X-XSRF-TOKEN'] = decodeURIComponent(token)

  let response: Response
  try {
    response = await fetch(buildUrl(path, options.query), { method, headers, body, credentials: 'same-origin' })
  } catch {
    throw new NetworkError('network')
  }
  if (response.ok) return response.status === 204 ? (undefined as T) : ((await response.json()) as T)
  if (response.status >= 502 && response.status <= 504) throw new NetworkError('gateway')
  const error = await response.json().catch(() => ({}))
  if (response.status === 401 && !path.startsWith('/api/auth/login')) onUnauthenticated()
  throw new ApiError(response.status, error.code ?? 'http.' + response.status, error.message ?? response.statusText)
}
