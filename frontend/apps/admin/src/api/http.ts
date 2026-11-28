// 调用后端接口的唯一入口。页面不要直接用 fetch，统一走这里：
// 自动带上防伪令牌和当前语言，出错时抛出 ApiError（message 已由后端按用户语言翻译好）。
import { i18n } from '@/locales'

export interface FieldError {
  field: string
  message: string
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly fieldErrors: FieldError[] = [],
  ) {
    super(message)
  }
}

/** 未登录（401）时调用，由路由模块注册为"跳到登录页"。code 说明原因，例如 platform.auth.sessionReplaced */
let onUnauthenticated: (code: string) => void = () => {}
export function setUnauthenticatedHandler(handler: (code: string) => void) {
  onUnauthenticated = handler
}

/** 查询参数。数组按同一个参数名重复传（types=A&types=B），后端用 List 接收 */
type Query = Record<string, string | number | boolean | undefined | null | readonly (string | number)[]>

interface RequestOptions {
  query?: Query
  /** 普通对象按 JSON 发送；FormData 按文件上传发送 */
  body?: unknown
  /** 额外的请求头，例如防重复提交的 Idempotency-Key */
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
    if (Array.isArray(value)) value.forEach((v) => params.append(key, String(v)))
    else if (value !== undefined && value !== null && value !== '') params.append(key, String(value))
  }
  const text = params.toString()
  return text ? `${path}?${text}` : path
}

async function send(method: string, path: string, options: RequestOptions = {}): Promise<Response> {
  const headers: Record<string, string> = { ...options.headers, 'Accept-Language': i18n.global.locale.value }
  let body: BodyInit | undefined
  if (options.body instanceof FormData) {
    body = options.body
  } else if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.body)
  }
  const token = xsrfToken()
  if (method !== 'GET' && token) headers['X-XSRF-TOKEN'] = decodeURIComponent(token)

  const response = await fetch(buildUrl(path, options.query), { method, headers, body, credentials: 'same-origin' })
  if (response.ok) return response

  const error = await response.json().catch(() => ({}))
  if (response.status === 401 && !path.startsWith('/api/auth/login')) onUnauthenticated(error.code ?? '')
  throw new ApiError(
    response.status,
    error.code ?? 'http.' + response.status,
    error.message ?? response.statusText,
    error.fieldErrors ?? [],
  )
}

export async function request<T>(method: string, path: string, options?: RequestOptions): Promise<T> {
  const response = await send(method, path, options)
  return response.status === 204 ? (undefined as T) : ((await response.json()) as T)
}

/** 下载文件（导出、模板），文件名取自服务端返回的 Content-Disposition。 */
export async function download(path: string, query?: Query): Promise<void> {
  const response = await send('GET', path, { query })
  const disposition = response.headers.get('Content-Disposition') ?? ''
  const match = /filename\*=UTF-8''([^;]+)/.exec(disposition) ?? /filename="?([^";]+)"?/.exec(disposition)
  const filename = match?.[1] ? decodeURIComponent(match[1]) : 'download'
  const url = URL.createObjectURL(await response.blob())
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}
