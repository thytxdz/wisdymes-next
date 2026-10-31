import { describe, expect, it } from 'vitest'
import { resolveColumns, resolveDefaults, resolveFields, toSettings } from './resolve'
import type { ListColumn, SearchField } from './types'

const FIELDS: SearchField[] = [
  { key: 'keyword', label: 'k', type: 'text' },
  { key: 'type', label: 't', type: 'select' },
  { key: 'enabled', label: 'e', type: 'select', visible: false },
]
const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'c', width: 150 },
  { key: 'name', label: 'n' },
  { key: 'remark', label: 'r', visible: false },
]

describe('页面设置合并', () => {
  it('没有设置过时用页面代码里的默认', () => {
    expect(resolveFields(FIELDS, {}).map((f) => [f.key, f.visible])).toEqual([
      ['keyword', true],
      ['type', true],
      ['enabled', false],
    ])
    expect(resolveColumns(COLUMNS, {})[0]?.width).toBe(150)
  })

  it('按用户保存的顺序、显示和列宽；代码里新加的排在最后，已删掉的忽略', () => {
    const columns = resolveColumns(COLUMNS, {
      columns: [
        { key: 'name', visible: true, width: 300 },
        { key: 'deleted-column', visible: true },
        { key: 'code', visible: false },
      ],
    })
    expect(columns.map((c) => [c.key, c.visible, c.width])).toEqual([
      ['name', true, 300],
      ['code', false, 150],
      ['remark', false, undefined],
    ])
  })

  it('初始值只对显示中的条件生效', () => {
    const settings = {
      search: {
        fields: [
          { key: 'type', visible: true },
          { key: 'keyword', visible: false },
        ],
        defaults: { type: 'RAW', keyword: 'abc' },
      },
    }
    expect(resolveDefaults(resolveFields(FIELDS, settings), settings)).toEqual({ type: 'RAW' })
  })

  it('保存时去掉空的初始值', () => {
    const saved = toSettings(resolveFields(FIELDS, {}), { keyword: '', type: 'RAW', enabled: undefined }, [])
    expect(saved.search?.defaults).toEqual({ type: 'RAW' })
  })
})
