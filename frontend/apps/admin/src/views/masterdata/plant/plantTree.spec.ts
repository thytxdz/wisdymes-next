import { describe, expect, it } from 'vitest'
import type { PlantKind, PlantUnitView } from '@/api/plant'
import { buildPlantTree, derivedRelations, siteOf } from './plantTree'

let nextId = 1
function unit(kind: PlantKind, name: string, parentId: string | null, workshopId: string | null = null): PlantUnitView {
  return {
    id: String(nextId++),
    kind,
    code: name.toUpperCase(),
    name,
    parentId,
    workshopId,
    operationId: null,
    sortOrder: 0,
    lineType: kind === 'LINE' ? 'PRODUCTION' : null,
    address: null,
    status: 'ACTIVE',
    missing: [],
    remark: '',
    ext: {},
    version: 0,
    updatedBy: 'u',
    updatedAt: '2026-11-17T00:00:00Z',
  }
}

// 正极线跨匀浆、涂布两个车间；装配车间里有两条装配线
const site = unit('SITE', 'site', null)
const cathode = unit('AREA', 'cathode', site.id)
const assembly = unit('AREA', 'assembly', site.id)
const mixingShop = unit('WORKSHOP', 'mixingShop', site.id)
const coatingShop = unit('WORKSHOP', 'coatingShop', site.id)
const assemblyShop = unit('WORKSHOP', 'assemblyShop', site.id)
const lineA = unit('LINE', 'lineA', cathode.id)
const line1 = unit('LINE', 'line1', assembly.id)
const line2 = unit('LINE', 'line2', assembly.id)
const mixing = unit('STATION', 'mixing', lineA.id, mixingShop.id)
const coating = unit('STATION', 'coating', lineA.id, coatingShop.id)
const winding1 = unit('STATION', 'winding1', line1.id, assemblyShop.id)
const winding2 = unit('STATION', 'winding2', line2.id, assemblyShop.id)
const ALL = [site, cathode, assembly, mixingShop, coatingShop, assemblyShop, lineA, line1, line2, mixing, coating, winding1, winding2]

const names = (nodes: { name: string | null; children?: unknown[] }[]): unknown =>
  nodes.map((n) => (n.children ? { [n.name ?? '']: names(n.children as never) } : n.name))

describe('plantTree', () => {
  it('按产线看：厂区 → 工段 → 产线 → 工位，不显示车间', () => {
    expect(names(buildPlantTree(ALL, 'line'))).toEqual([
      { site: [{ cathode: [{ lineA: ['mixing', 'coating'] }] }, { assembly: [{ line1: ['winding1'] }, { line2: ['winding2'] }] }] },
    ])
  })

  it('按车间看：厂区 → 车间 → 工位，不显示工段和产线；同一个工位只维护一份', () => {
    expect(names(buildPlantTree(ALL, 'workshop'))).toEqual([
      { site: [{ mixingShop: ['mixing'] }, { coatingShop: ['coating'] }, { assemblyShop: ['winding1', 'winding2'] }] },
    ])
  })

  it('查询时保留上级，看得出在哪个分支下面', () => {
    expect(names(buildPlantTree(ALL, 'line', { keyword: 'COATING' }))).toEqual([
      { site: [{ cathode: [{ lineA: ['coating'] }] }] },
    ])
  })

  it('产线经过哪些车间、车间里有哪些产线，由工位推出来', () => {
    const relations = derivedRelations(ALL)
    expect(relations.get(lineA.id)).toEqual(['mixingShop', 'coatingShop'])
    expect(relations.get(assemblyShop.id)).toEqual(['line1', 'line2'])
  })

  it('找所属厂区', () => {
    expect(siteOf(ALL, winding1.id)).toBe(site.id)
    expect(siteOf(ALL, site.id)).toBe(site.id)
  })
})
