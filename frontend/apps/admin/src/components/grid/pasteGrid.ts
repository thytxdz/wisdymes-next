// 表格里从 Excel 粘贴多个单元格（2026-11-21）：在页面上点一下起始格，Ctrl+V / ⌘V，
// 复制来的内容从这个格子开始往右、往下填；行不够时（如果表格允许）自动加行。
// 只粘贴一个值时不拦截，还是普通的粘贴。
import { ElMessage } from 'element-plus'
import { i18n } from '@/locales'

/**
 * 一列怎么接收粘贴的文字。
 * set 返回 false 表示这格填不进去（锁住了、格式不对），跳过并计数。
 * key 为空表示这一列不能粘贴（例如操作列），但仍然占一个位置，保证和 Excel 的列对齐。
 */
export interface PasteColumn<R> {
  key: string | null
  set?: (row: R, value: string) => boolean
}

export interface PasteResult {
  applied: number
  skipped: number
  added: number
}

/**
 * 解析剪贴板里的表格文字（Excel、WPS 复制出来的是制表符分隔，
 * 单元格里有换行、制表符或引号时整格加引号，引号写成两个）。最后一个换行后面的空行去掉。
 */
export function parseClipboard(text: string): string[][] {
  const rows: string[][] = []
  let row: string[] = []
  let cell = ''
  let quoted = false
  let i = 0
  const s = text.replace(/\r\n?/g, '\n')
  while (i < s.length) {
    const c = s[i]!
    if (quoted) {
      if (c === '"' && s[i + 1] === '"') {
        cell += '"'
        i += 2
        continue
      }
      if (c === '"') {
        quoted = false
        i++
        continue
      }
      cell += c
      i++
      continue
    }
    if (c === '"' && cell === '') {
      quoted = true
    } else if (c === '\t') {
      row.push(cell)
      cell = ''
    } else if (c === '\n') {
      row.push(cell)
      rows.push(row)
      row = []
      cell = ''
    } else {
      cell += c
    }
    i++
  }
  if (cell !== '' || row.length > 0) {
    row.push(cell)
    rows.push(row)
  }
  return rows
}

/** 是不是多个单元格（单个值时不拦截粘贴） */
export function isGrid(data: string[][]): boolean {
  return data.length > 1 || (data[0]?.length ?? 0) > 1
}

/** 从 (startRow, startCol) 开始填；行不够时用 addRow 加行（没有 addRow 就丢掉多出来的行） */
export function pasteInto<R>(
  rows: R[],
  startRow: number,
  startCol: number,
  data: string[][],
  columns: PasteColumn<R>[],
  addRow?: () => R,
): PasteResult {
  const result: PasteResult = { applied: 0, skipped: 0, added: 0 }
  data.forEach((values, r) => {
    let row = rows[startRow + r]
    if (!row) {
      if (!addRow || values.every((v) => v.trim() === '')) return
      row = addRow()
      result.added++
    }
    values.forEach((raw, c) => {
      const col = columns[startCol + c]
      const value = raw.trim()
      if (!col) return
      if (!col.key || !col.set) {
        if (value !== '') result.skipped++
        return
      }
      if (col.set(row!, value)) result.applied++
      else if (value !== '') result.skipped++
    })
  })
  return result
}

// ---------- 常用的列 ----------

/** 文字：空也算填进去（清空） */
export function textColumn<R>(key: string, set: (row: R, v: string) => void, editable?: (row: R) => boolean): PasteColumn<R> {
  return {
    key,
    set: (row, v) => {
      if (editable && !editable(row)) return false
      set(row, v)
      return true
    },
  }
}

/** 数字：空 = 清空；不是数字就跳过（允许千分位逗号） */
export function numberColumn<R>(
  key: string,
  set: (row: R, v: number | null) => void,
  editable?: (row: R) => boolean,
): PasteColumn<R> {
  return {
    key,
    set: (row, v) => {
      if (editable && !editable(row)) return false
      if (v === '') {
        set(row, null)
        return true
      }
      const n = Number(v.replace(/,/g, ''))
      if (!Number.isFinite(n)) return false
      set(row, n)
      return true
    },
  }
}

const YES = ['是', 'y', 'yes', 'true', '1', '√', '✓', '✔', 'x', 'checked', 'on']
const NO = ['否', 'n', 'no', 'false', '0', '', 'off']

/** 是 / 否：是、Y、TRUE、1、√ 算是；否、N、FALSE、0、空算否 */
export function parseYesNo(v: string): boolean | null {
  const s = v.trim().toLowerCase()
  if (YES.includes(s)) return true
  if (NO.includes(s)) return false
  return null
}

export function booleanColumn<R>(key: string, set: (row: R, v: boolean) => void, editable?: (row: R) => boolean): PasteColumn<R> {
  return {
    key,
    set: (row, v) => {
      if (editable && !editable(row)) return false
      const b = parseYesNo(v)
      if (b === null) return false
      set(row, b)
      return true
    },
  }
}

/** 下拉：按显示名称或编码匹配（不分大小写）；空 = 清空（allowEmpty 时） */
export function optionColumn<R>(
  key: string,
  options: () => { value: string; label: string }[],
  set: (row: R, v: string | null) => void,
  editable?: (row: R) => boolean,
  allowEmpty = true,
): PasteColumn<R> {
  return {
    key,
    set: (row, v) => {
      if (editable && !editable(row)) return false
      if (v === '') {
        if (!allowEmpty) return false
        set(row, null)
        return true
      }
      const s = v.toLowerCase()
      const hit = options().find((o) => o.value.toLowerCase() === s || o.label.toLowerCase() === s)
      if (!hit) return false
      set(row, hit.value)
      return true
    },
  }
}

/** 不能粘贴的列（占位，保持和 Excel 的列对齐） */
export function skipColumn<R>(): PasteColumn<R> {
  return { key: null }
}

/**
 * 表格的粘贴事件：找到起始格（单元格在表格里的行号、列号），解析剪贴板，按列填进去，再提示结果。
 * 表格外层元素上写 @paste="(e) => onGridPaste(e, ...)"。
 */
export function onGridPaste<R>(
  event: ClipboardEvent,
  rows: R[],
  columns: PasteColumn<R>[],
  addRow?: () => R,
): void {
  const text = event.clipboardData?.getData('text/plain') ?? ''
  const data = parseClipboard(text)
  if (!isGrid(data)) return
  const td = (event.target as HTMLElement | null)?.closest('td')
  const tr = td?.closest('tr')
  if (!td || !tr) return
  event.preventDefault()
  const rowIndex = Array.from(tr.parentElement?.children ?? []).indexOf(tr)
  const result = pasteInto(rows, rowIndex, td.cellIndex, data, columns, addRow)
  const t = i18n.global.t
  const message =
    result.added > 0
      ? t('paste.doneAdded', { applied: result.applied, added: result.added })
      : t('paste.done', { applied: result.applied })
  if (result.skipped > 0) ElMessage.warning(`${message}${t('paste.skipped', { n: result.skipped })}`)
  else ElMessage.success(message)
}
