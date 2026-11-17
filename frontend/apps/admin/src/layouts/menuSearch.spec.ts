import { describe, expect, it } from 'vitest'
import { ancestorKeys, flattenPages, searchPages } from './menuSearch'
import type { ResolvedGroup } from './resolveMenu'

const menu: ResolvedGroup[] = [
  {
    kind: 'group',
    key: 'masterdata',
    title: '基础数据',
    children: [
      {
        kind: 'group',
        key: 'factory',
        title: '工厂模型',
        children: [
          { kind: 'item', key: 'plant', title: '工厂结构', path: '/masterdata/plant' },
          { kind: 'item', key: 'zone', title: '区域', path: '/masterdata/zone' },
        ],
      },
      { kind: 'item', key: 'material', title: 'Material', path: '/masterdata/material' },
    ],
  },
  {
    kind: 'group',
    key: 'system',
    title: '系统管理',
    children: [{ kind: 'item', key: 'site', title: '工厂信息', path: '/platform/site' }],
  },
]

describe('menuSearch', () => {
  it('摊平成页面列表，带上所属模块', () => {
    expect(flattenPages(menu)).toEqual([
      { title: '工厂结构', trail: '基础数据 / 工厂模型', path: '/masterdata/plant' },
      { title: '区域', trail: '基础数据 / 工厂模型', path: '/masterdata/zone' },
      { title: 'Material', trail: '基础数据', path: '/masterdata/material' },
      { title: '工厂信息', trail: '系统管理', path: '/platform/site' },
    ])
  })

  it('按名称查找，不区分大小写；空查询不返回结果', () => {
    const pages = flattenPages(menu)
    expect(searchPages(pages, 'mater').map((p) => p.path)).toEqual(['/masterdata/material'])
    expect(searchPages(pages, '  ')).toEqual([])
  })

  it('也能按模块查找，名称里匹配的排在前面', () => {
    const pages = flattenPages(menu)
    expect(searchPages(pages, '工厂').map((p) => p.title)).toEqual(['工厂结构', '工厂信息', '区域'])
  })

  it('多个词都要匹配', () => {
    expect(searchPages(flattenPages(menu), '工厂模型 区域').map((p) => p.title)).toEqual(['区域'])
  })

  it('找出页面所在的各级模块，用来只展开这些模块', () => {
    expect(ancestorKeys(menu, '/masterdata/zone')).toEqual(['masterdata', 'factory'])
    expect(ancestorKeys(menu, '/platform/site')).toEqual(['system'])
    expect(ancestorKeys(menu, '/change-password')).toEqual([])
  })
})
