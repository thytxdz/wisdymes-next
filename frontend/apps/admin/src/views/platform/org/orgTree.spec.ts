import { describe, expect, it } from 'vitest'
import type { OrgUnitView } from '@/api/orgUnit'
import type { DataStatus } from '@/components/status/dataStatus'
import { buildOrgTree, subtreeIds } from './orgTree'

function org(id: string, code: string, name: string, parentId: string | null, status: DataStatus = 'ACTIVE'): OrgUnitView {
  return { id, code, name, parentId, sortOrder: 0, status, missing: [], remark: '', ext: {}, version: 0, updatedBy: 'admin', updatedAt: '' }
}

const LIST = [
  org('1', 'F1', '一号工厂', null),
  org('2', 'MFG', '制造部', '1'),
  org('3', 'ASM', '装配组', '2', 'INACTIVE'),
  org('4', 'QA', '质量部', '1'),
  org('5', 'HR', '人事部', null),
]

describe('buildOrgTree', () => {
  it('按上级拼成树', () => {
    const tree = buildOrgTree(LIST)
    expect(tree.map((n) => n.code)).toEqual(['F1', 'HR'])
    expect(tree[0]?.children?.map((n) => n.code)).toEqual(['MFG', 'QA'])
    expect(tree[0]?.children?.[0]?.children?.[0]?.code).toBe('ASM')
  })

  it('按关键字查询时保留上级，看得出在哪个分支下', () => {
    const tree = buildOrgTree(LIST, { keyword: '装配' })
    expect(tree.map((n) => n.code)).toEqual(['F1'])
    expect(tree[0]?.children?.map((n) => n.code)).toEqual(['MFG'])
    expect(tree[0]?.children?.[0]?.children?.map((n) => n.code)).toEqual(['ASM'])
  })

  it('按状态过滤', () => {
    const tree = buildOrgTree(LIST, { status: 'INACTIVE' })
    expect(tree[0]?.children?.[0]?.children?.[0]?.code).toBe('ASM')
    expect(tree[0]?.children?.map((n) => n.code)).toEqual(['MFG'])
  })
})

describe('subtreeIds', () => {
  it('包含自己和全部下级', () => {
    expect([...subtreeIds(LIST, '1')].sort()).toEqual(['1', '2', '3', '4'])
    expect([...subtreeIds(LIST, '3')]).toEqual(['3'])
  })
})
