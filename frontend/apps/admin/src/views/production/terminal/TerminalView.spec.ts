import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { terminalApi, type TerminalContext } from '@/api/terminal'
import { useSessionStore } from '@/stores/session'
import TerminalView from './TerminalView.vue'

vi.mock('vue-router', () => ({
  useRoute: () => ({ params: { stationCode: 'WIND-01' } }),
  useRouter: () => ({ replace: vi.fn() }),
}))

function context(operator: boolean): TerminalContext {
  return {
    stationCode: 'WIND-01',
    lineCode: 'M1-ASSY',
    lineName: '装配线',
    operation: { id: '7', code: 'WIND', names: { 'zh-CN': '卷绕' }, codingPoint: false, ngCodes: [], resultParams: [] },
    equipment: [
      {
        id: '23',
        code: 'EQ023',
        name: '1 号卷绕机',
        batch: {
          id: '30',
          code: 'B261126001',
          status: 'IN_PROGRESS',
          orderCode: 'PO2611260001',
          productCode: 'CV13',
          productName: 'CV13 电芯',
          activatedAt: '2026-11-25T08:00:00Z',
          activatedBy: 'leader',
        },
      },
    ],
    operator: operator
      ? { employeeId: '9', employeeNo: 'E001', name: '张三', teamCode: 'T1', teamName: '卷绕白班', signedOnAt: '2026-11-25T08:00:00Z' }
      : null,
    productionDay: '2026-11-25',
    shiftCode: 'D',
    counters: { in: '3', ok: '2', ng: '1' },
  }
}

vi.mock('@/api/terminal', () => ({
  terminalApi: {
    stations: vi.fn().mockResolvedValue([]),
    context: vi.fn(),
    wip: vi.fn().mockResolvedValue([]),
    passes: vi.fn().mockResolvedValue([]),
    signOn: vi.fn(),
    signOff: vi.fn(),
    event: vi.fn(),
  },
}))

function mountTerminal(permissions: string[] = ['execution.terminal.use']) {
  const pinia = createPinia()
  setActivePinia(pinia)
  useSessionStore().me = {
    username: 'station01',
    displayName: '工位 1',
    locale: 'zh-CN',
    mustChangePassword: false,
    permissions,
    passwordNotice: null,
    passwordExpiresInDays: null,
  }
  return mount(TerminalView, { global: { plugins: [pinia, i18n, ElementPlus] } })
}

async function scan(wrapper: ReturnType<typeof mountTerminal>, value: string) {
  const input = wrapper.get('input[data-test="scan"]')
  await input.setValue(value)
  await input.trigger('keyup', { key: 'Enter' })
  await flushPromises()
}

describe('TerminalView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    window.localStorage.clear()
  })

  it('没有人登录时扫码框用来刷工牌', async () => {
    vi.mocked(terminalApi.context).mockResolvedValue(context(false))
    vi.mocked(terminalApi.signOn).mockResolvedValue(context(true))
    const wrapper = mountTerminal()
    await flushPromises()
    expect(wrapper.get('[data-test="station-code"]').text()).toBe('WIND-01')
    expect(wrapper.get('[data-test="batch"]').text()).toContain('B261126001')
    // 没有激活权限：不显示激活按钮
    expect(wrapper.find('[data-test="activate"]').exists()).toBe(false)

    await scan(wrapper, 'BADGE-01')
    expect(terminalApi.signOn).toHaveBeenCalledWith('WIND-01', 'BADGE-01')
    expect(terminalApi.event).not.toHaveBeenCalled()
    expect(wrapper.get('[data-test="operator"]').text()).toContain('张三')
  })

  it('一步过站：扫码后按 OK 发给 eip，显示结果；被拒绝显示原因', async () => {
    vi.mocked(terminalApi.context).mockResolvedValue(context(true))
    vi.mocked(terminalApi.event).mockResolvedValueOnce({
      eventId: 'e1',
      duplicate: false,
      status: 'OK',
      errorCode: null,
      message: null,
      results: [{ code: 'C001', status: 'OK', state: 'WAITING', operation: 'WIND', errorCode: null, message: null }],
    })
    const wrapper = mountTerminal(['execution.terminal.use', 'production.activation.read', 'production.activation.activate'])
    await flushPromises()
    expect(wrapper.find('[data-test="activate"]').exists()).toBe(true)

    await scan(wrapper, 'C001')
    const request = vi.mocked(terminalApi.event).mock.calls[0]!
    expect(request[0]).toBe('WIND-01')
    expect(request[1]).toMatchObject({ equipmentCode: 'EQ023', type: 'PASS', units: [{ code: 'C001', result: 'OK' }] })
    expect(wrapper.get('[data-test="banner"]').classes()).toContain('ok')

    vi.mocked(terminalApi.event).mockResolvedValueOnce({
      eventId: 'e2',
      duplicate: false,
      status: 'REJECTED',
      errorCode: null,
      message: null,
      results: [
        {
          code: 'C002',
          status: 'REJECTED',
          state: null,
          operation: null,
          errorCode: 'execution.wrongOperation',
          message: 'C002：这里是工序 WIND，在制品下一道应该是 XRAY',
        },
      ],
    })
    await scan(wrapper, 'C002')
    const banner = wrapper.get('[data-test="banner"]')
    expect(banner.classes()).toContain('rejected')
    expect(banner.text()).toContain('下一道应该是 XRAY')
  })
})
