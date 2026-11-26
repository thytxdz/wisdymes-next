import { describe, expect, it } from 'vitest'
import type { TerminalParam } from '@/api/terminal'
import { collectParams, loadPrefs, needsResultDialog, newEventId, savePrefs, toneOf } from './terminalModel'

function memory() {
  const data = new Map<string, string>()
  return {
    getItem: (k: string) => data.get(k) ?? null,
    setItem: (k: string, v: string) => void data.set(k, v),
  }
}

const param = (code: string, dataType: string, required = false): TerminalParam => ({
  code,
  names: {},
  dataType,
  unit: null,
  decimals: null,
  required,
})

describe('terminalModel', () => {
  it('本机设置：默认一步过站，存了再读回来；内容损坏、存储不可用时用默认值', () => {
    const storage = memory()
    expect(loadPrefs(storage)).toEqual({ station: null, mode: 'PASS', equipment: {} })
    savePrefs({ station: 'WIND-01', mode: 'IN', equipment: { 'WIND-01': 'EQ023' } }, storage)
    expect(loadPrefs(storage)).toEqual({ station: 'WIND-01', mode: 'IN', equipment: { 'WIND-01': 'EQ023' } })

    storage.setItem('wisdymes.terminal', '{not json')
    expect(loadPrefs(storage).mode).toBe('PASS')
    storage.setItem('wisdymes.terminal', JSON.stringify({ station: 'X', mode: 'WRONG' }))
    expect(loadPrefs(storage)).toEqual({ station: 'X', mode: 'PASS', equipment: {} })

    const broken = {
      getItem: () => {
        throw new Error('blocked')
      },
      setItem: () => {
        throw new Error('blocked')
      },
    }
    expect(loadPrefs(broken).station).toBeNull()
    expect(() => savePrefs({ station: 'A', mode: 'PASS', equipment: {} }, broken)).not.toThrow()
  })

  it('结果参数：数值转数字、是否转布尔、没填的不发；必填没填、数字格式不对要提示', () => {
    const defs = [param('thickness', 'NUMBER', true), param('note', 'TEXT'), param('pass', 'BOOLEAN', true)]
    expect(collectParams(defs, { thickness: ' 1.25 ', note: '  ', pass: false })).toEqual({
      params: { thickness: 1.25, pass: false },
      missing: [],
      invalid: [],
    })
    const bad = collectParams(defs, { thickness: 'abc' })
    expect(bad.invalid).toEqual(['thickness'])
    expect(bad.missing).toEqual(['pass'])
    expect(collectParams(defs, {}).missing).toEqual(['thickness', 'pass'])
  })

  it('处理结果的颜色、什么时候弹出结果窗口、事件编号是 UUID', () => {
    expect(toneOf({ status: 'OK' })).toBe('ok')
    expect(toneOf({ status: 'PARTIAL' })).toBe('partial')
    expect(toneOf({ status: 'REJECTED' })).toBe('rejected')
    expect(needsResultDialog('IN', [param('a', 'TEXT')])).toBe(false)
    expect(needsResultDialog('PASS', [param('a', 'TEXT')])).toBe(true)
    expect(needsResultDialog('OUT', [])).toBe(false)
    expect(newEventId()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })
})
