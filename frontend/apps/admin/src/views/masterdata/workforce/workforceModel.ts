// 人员与班组页面共用的计算（和后端规则一致），单独放在这里方便测试：
// - 班次在 24 小时时间轴上的位置（跨零点的拆成两段）；
// - 休息时段的文字写法（"12:00-12:30, 00:00-00:30"）和解析；
// - 轮换规则的预览（某天在循环的第几步，和后端 WorkforceRefs.Rules 一样算）；
// - 从 Excel 粘贴的人员、排班（支持"工号 / 日期 / 班组"三列，也支持"工号 + 每天一列"的排班表）。
import { parseClipboard } from '@/components/grid/pasteGrid'
import type { BreakSpan, CycleUnit, ImportEmployeeRow } from '@/api/workforce'

export const minuteOf = (time: string) => {
  const [h, m] = time.split(':')
  return Number(h) * 60 + Number(m)
}

/** 时长（分钟），结束不晚于开始表示跨零点 */
export function spanMinutes(start: string, end: string): number {
  const s = minuteOf(start)
  const e = minuteOf(end)
  return e > s ? e - s : e + 1440 - s
}

/** 时间轴上的一段，left / width 是 0～100 的百分比 */
export interface Segment {
  left: number
  width: number
}

/** 一段时间放到 0～24 点的时间轴上：跨零点时拆成两段 */
export function segments(start: string, end: string): Segment[] {
  const s = minuteOf(start)
  const len = spanMinutes(start, end)
  const pct = (m: number) => (m / 1440) * 100
  if (s + len <= 1440) return [{ left: pct(s), width: pct(len) }]
  return [
    { left: pct(s), width: pct(1440 - s) },
    { left: 0, width: pct(s + len - 1440) },
  ]
}

const TIME = /^([01]?\d|2[0-3])[:：]([0-5]\d)$/

/** "8:00" → "08:00"；格式不对返回 null */
export function normalizeTime(text: string): string | null {
  const m = TIME.exec(text.trim())
  return m ? `${m[1]!.padStart(2, '0')}:${m[2]}` : null
}

export const formatBreaks = (breaks: BreakSpan[]) =>
  breaks.map((b) => `${b.startTime.slice(0, 5)}-${b.endTime.slice(0, 5)}`).join(', ')

/** 解析休息时段："12:00-12:30, 00:00-00:30"（中英文逗号、分号、空格分隔，横线可以写成 ~ 或 至）；有一段格式不对就返回 null */
export function parseBreaks(text: string): BreakSpan[] | null {
  const parts = text
    .split(/[,，;；\s]+/)
    .map((p) => p.trim())
    .filter(Boolean)
  const result: BreakSpan[] = []
  for (const part of parts) {
    const [a, b, ...rest] = part.split(/[-~～至]/)
    const start = a === undefined ? null : normalizeTime(a)
    const end = b === undefined ? null : normalizeTime(b)
    if (!start || !end || rest.length > 0 || start === end) return null
    result.push({ startTime: start, endTime: end })
  }
  return result
}

/** 两个日期（YYYY-MM-DD）相差的天数 */
export function daysBetween(from: string, to: string): number {
  const a = Date.UTC(+from.slice(0, 4), +from.slice(5, 7) - 1, +from.slice(8, 10))
  const b = Date.UTC(+to.slice(0, 4), +to.slice(5, 7) - 1, +to.slice(8, 10))
  return Math.round((b - a) / 86400000)
}

/** 某天在轮换循环的第几步（从 0 开始）；开始日期以前返回 null */
export function stepIndex(startDate: string, unit: CycleUnit, stepCount: number, day: string): number | null {
  const days = daysBetween(startDate, day)
  if (days < 0 || stepCount === 0) return null
  const block = Math.floor(days / (unit === 'WEEK' ? 7 : 1))
  return ((block % stepCount) + stepCount) % stepCount
}

/** YYYY-MM-DD 往后 n 天 */
export function addDays(day: string, n: number): string {
  const d = new Date(Date.UTC(+day.slice(0, 4), +day.slice(5, 7) - 1, +day.slice(8, 10) + n))
  return d.toISOString().slice(0, 10)
}

/** 本地时间的今天 YYYY-MM-DD */
export function todayString(now = new Date()): string {
  const y = now.getFullYear()
  const m = String(now.getMonth() + 1).padStart(2, '0')
  const d = String(now.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

/** 这一天所在周的周一 */
export function mondayOf(day: string): string {
  const weekday = new Date(`${day}T00:00:00Z`).getUTCDay()
  return addDays(day, -((weekday + 6) % 7))
}

const HEADER_WORDS = ['工号', 'employee', 'no', '编号']
const looksLikeHeader = (cell: string | undefined) =>
  !!cell && HEADER_WORDS.some((w) => cell.trim().toLowerCase().startsWith(w))

/** 粘贴的人员：列顺序 工号、姓名、工牌卡号、部门编码、岗位、电话、入职日期、班组编码、账号、备注；第一行是表头时跳过 */
export function parsePastedEmployees(text: string): ImportEmployeeRow[] {
  const rows = parseClipboard(text).filter((r) => r.some((c) => c.trim()))
  const body = looksLikeHeader(rows[0]?.[0]) ? rows.slice(1) : rows
  return body.map((r) => {
    const c = (i: number) => (r[i] ?? '').trim()
    return {
      employeeNo: c(0),
      name: c(1),
      badgeNo: c(2),
      department: c(3),
      jobTitle: c(4),
      phone: c(5),
      hireDate: c(6),
      team: c(7),
      username: c(8),
      remark: c(9),
    }
  })
}

const DATE_CELL = /^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})$/

/** 2026/1/5 → 2026-01-05；不是日期返回 null */
export function normalizeDate(text: string): string | null {
  const m = DATE_CELL.exec(text.trim())
  return m ? `${m[1]}-${m[2]!.padStart(2, '0')}-${m[3]!.padStart(2, '0')}` : null
}

export interface PastedAdjust {
  employeeNo: string
  date: string
  team: string
}

/**
 * 粘贴的排班，两种格式都认：
 * - 三列：工号、日期、班组（编码或名称，"休息"或留空 = 休息）；
 * - 排班表：第一行是表头，从某一列开始每列是一个日期，下面每行第一列是工号（中间可以有姓名列），格子里写班组或"休息"。
 * 排班表里空着的格子不导入（保持原样）。
 */
export function parsePastedRoster(text: string): PastedAdjust[] {
  const rows = parseClipboard(text).filter((r) => r.some((c) => c.trim()))
  if (rows.length === 0) return []
  const header = rows[0]!
  const body = looksLikeHeader(header[0]) ? rows.slice(1) : rows
  // 三列格式：每行第二列都是日期，最多三列
  const threeColumns = body.length > 0 && body.every((r) => r.length <= 3 && normalizeDate(r[1] ?? '') !== null)
  const dateColumns = header.map((c, i) => [i, normalizeDate(c)] as const).filter(([, d]) => d !== null)
  if (!threeColumns && dateColumns.length > 0) {
    const result: PastedAdjust[] = []
    for (const r of rows.slice(1)) {
      const employeeNo = (r[0] ?? '').trim()
      if (!employeeNo) continue
      for (const [i, date] of dateColumns) {
        const team = (r[i] ?? '').trim()
        if (team) result.push({ employeeNo, date: date!, team })
      }
    }
    return result
  }
  return body.map((r) => ({
    employeeNo: (r[0] ?? '').trim(),
    date: normalizeDate(r[1] ?? '') ?? (r[1] ?? '').trim(),
    team: (r[2] ?? '').trim(),
  }))
}
