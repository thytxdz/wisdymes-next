import { afterEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { ApiError, request } from './http'

afterEach(() => {
  vi.unstubAllGlobals()
  document.cookie = 'XSRF-TOKEN=; max-age=0'
  i18n.global.locale.value = 'zh-CN'
})

function stubFetch(status: number, body: unknown) {
  const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

describe('request', () => {
  it('修改类请求带上防伪令牌和当前语言', async () => {
    document.cookie = 'XSRF-TOKEN=abc123'
    i18n.global.locale.value = 'en-US'
    const fetchMock = stubFetch(200, { id: 1 })

    await request('POST', '/api/x', { body: { a: 1 } })

    const [, init] = fetchMock.mock.calls[0]!
    expect(init.headers['X-XSRF-TOKEN']).toBe('abc123')
    expect(init.headers['Accept-Language']).toBe('en-US')
    expect(init.body).toBe('{"a":1}')
  })

  it('查询参数里的空值不发送', async () => {
    const fetchMock = stubFetch(200, {})
    await request('GET', '/api/x', { query: { keyword: '', type: undefined, page: 1 } })
    expect(fetchMock.mock.calls[0]![0]).toBe('/api/x?page=1')
  })

  it('出错时抛出带后端说明和字段错误的 ApiError', async () => {
    stubFetch(400, {
      code: 'platform.request.invalid',
      message: '填写的内容有误',
      fieldErrors: [{ field: 'name', message: '不能为空' }],
    })
    const error = (await request('POST', '/api/x', { body: {} }).catch((e: unknown) => e)) as ApiError
    expect(error).toBeInstanceOf(ApiError)
    expect(error.message).toBe('填写的内容有误')
    expect(error.fieldErrors[0]?.field).toBe('name')
  })
})
