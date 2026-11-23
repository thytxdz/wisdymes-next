import { describe, expect, it } from 'vitest'
import { booleanColumn, isGrid, numberColumn, optionColumn, parseClipboard, pasteInto, skipColumn, textColumn } from './pasteGrid'

interface Row {
  code: string
  name: string
  qty: number | null
  on: boolean
  kind: string | null
  locked?: boolean
}

const columns = [
  textColumn<Row>('code', (r, v) => (r.code = v), (r) => !r.locked),
  textColumn<Row>('name', (r, v) => (r.name = v)),
  numberColumn<Row>('qty', (r, v) => (r.qty = v)),
  booleanColumn<Row>('on', (r, v) => (r.on = v)),
  optionColumn<Row>('kind', () => [{ value: 'NUMBER', label: '数值' }], (r, v) => (r.kind = v)),
  skipColumn<Row>(),
]

const row = (): Row => ({ code: '', name: '', qty: null, on: false, kind: null })

describe('解析 Excel 复制的内容', () => {
  it('制表符分隔、去掉最后的空行', () => {
    expect(parseClipboard('A\tB\r\nC\tD\r\n')).toEqual([
      ['A', 'B'],
      ['C', 'D'],
    ])
  })

  it('带引号的单元格里可以有换行、制表符、引号', () => {
    expect(parseClipboard('"a\nb"\t"say ""hi"""\nx\t')).toEqual([
      ['a\nb', 'say "hi"'],
      ['x', ''],
    ])
  })

  it('单个值不算表格', () => {
    expect(isGrid(parseClipboard('abc\n'))).toBe(false)
    expect(isGrid(parseClipboard('a\tb'))).toBe(true)
    expect(isGrid(parseClipboard('a\nb'))).toBe(true)
  })
})

describe('按列填进表格', () => {
  it('从起始格往右往下填，行不够时加行', () => {
    const rows = [row()]
    const result = pasteInto(rows, 0, 0, [['P1', '厚度'], ['P2', '面密度'], ['P3', '外观']], columns, () => {
      const r = row()
      rows.push(r)
      return r
    })
    expect(rows.map((r) => [r.code, r.name])).toEqual([
      ['P1', '厚度'],
      ['P2', '面密度'],
      ['P3', '外观'],
    ])
    expect(result).toEqual({ applied: 6, skipped: 0, added: 2 })
  })

  it('没有加行函数时多出来的行丢掉；锁住的、格式不对的跳过', () => {
    const rows = [{ ...row(), locked: true }]
    const result = pasteInto(rows, 0, 0, [['X', 'n', 'abc', '是', '数值', 'z'], ['Y']], columns)
    expect(rows[0]).toMatchObject({ code: '', name: 'n', qty: null, on: true, kind: 'NUMBER' })
    expect(result).toEqual({ applied: 3, skipped: 3, added: 0 })
  })

  it('数字允许千分位，空值清空', () => {
    const rows = [{ ...row(), qty: 5 }, row()]
    pasteInto(rows, 0, 2, [['1,200.5'], ['']], columns)
    expect(rows[0]!.qty).toBe(1200.5)
    expect(rows[1]!.qty).toBeNull()
  })
})
