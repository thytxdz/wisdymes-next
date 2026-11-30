import { describe, expect, it } from 'vitest'
import type { TraceResult, TraceStep, TraceWip } from '@/api/trace'
import { badge, defaultStep, locateWip, qty, routeRows, wipsOfStep } from './traceModel'

function step(id: string, status: string, wipCount = 1, outQty = 1, uom = 'EA'): TraceStep {
  return {
    stepId: id,
    workOrderId: 'w',
    operationId: 'o' + id,
    operationCode: 'OP' + id,
    operationNames: {},
    status,
    wipCount,
    okCount: wipCount,
    ngCount: 0,
    outQty,
    uom,
    lineNames: [],
    marking: false,
  }
}

function wip(passId: string, stepId: string, relation: string, inTime: string, certainty: TraceWip['certainty'] = 'CONFIRMED'): TraceWip {
  return {
    passId,
    inTime,
    unitId: 'u' + passId,
    code: 'C' + passId,
    stepId,
    operationCode: null,
    relation,
    certainty,
    unitState: 'DONE',
    result: 'OK',
    ngCode: null,
    outQty: 1,
    uom: 'EA',
    equipmentCode: null,
    outTime: null,
    marking: false,
  }
}

function result(steps: TraceStep[], wips: TraceWip[]): TraceResult {
  return {
    found: true,
    queryCode: 'X',
    queryKind: 'UNIT',
    productCode: null,
    productName: null,
    unitCount: 1,
    truncated: false,
    upCount: 0,
    downCount: 0,
    routes: [{ workOrderId: 'w', workOrderCode: 'WO', materialCode: null, materialName: null, stepIds: steps.map((s) => s.stepId) }],
    steps,
    wips,
    recall: null,
    lotUses: [],
  }
}

describe('traceModel', () => {
  it('lays steps out by route and skips unknown ids', () => {
    const r = result([step('1', 'done'), step('2', 'query')], [])
    r.routes[0]!.stepIds.push('missing')
    expect(routeRows(r)[0]!.steps.map((s) => s.stepId)).toEqual(['1', '2'])
  })

  it('selects the last step the queried item passed', () => {
    expect(defaultStep(result([step('1', 'query'), step('2', 'query'), step('3', 'done')], []))?.stepId).toBe('2')
    expect(defaultStep(result([step('1', 'pending', 0), step('2', 'done')], []))?.stepId).toBe('2')
  })

  it('lists the queried item first, then by in time, and filters by certainty', () => {
    const r = result([step('1', 'done')], [
      wip('a', '1', 'down', '2026-11-27T10:00:00Z'),
      wip('b', '1', 'self', '2026-11-27T12:00:00Z'),
      wip('c', '1', 'down', '2026-11-27T09:00:00Z', 'POSSIBLE'),
      wip('d', '2', 'down', '2026-11-27T08:00:00Z'),
    ])
    expect(wipsOfStep(r, '1').map((w) => w.passId)).toEqual(['b', 'c', 'a'])
    expect(wipsOfStep(r, '1', { certainty: 'POSSIBLE' }).map((w) => w.passId)).toEqual(['c'])
  })

  it('formats quantities and badges', () => {
    expect(qty(12)).toBe('12')
    expect(qty(1.23456)).toBe('1.235')
    expect(qty(null)).toBe('-')
    expect(badge(step('1', 'done', 3, 300, 'm'))).toBe('300 m')
    expect(badge(step('1', 'pending', 0))).toBe('0')
  })

  it('locates the last pass of a code, or nothing when it is outside the trace', () => {
    const r = result([step('1', 'done')], [
      { ...wip('a', '1', 'up', '2026-11-27T10:00:00Z'), code: 'R1' },
      { ...wip('b', '2', 'up', '2026-11-27T12:00:00Z'), code: 'R1' },
    ])
    expect(locateWip(r, 'R1')?.passId).toBe('b')
    expect(locateWip(r, 'X')).toBeNull()
  })
})
