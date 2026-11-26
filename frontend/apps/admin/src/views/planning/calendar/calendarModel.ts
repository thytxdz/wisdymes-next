// 生产日历页面的计算：月历格子（周一开头，前后补齐整周）、日期加减。日期一律用 YYYY-MM-DD 字符串，按 UTC 算，避免时区偏移。

export function addDays(date: string, days: number): string {
  const d = new Date(`${date}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + days)
  return d.toISOString().slice(0, 10)
}

/** 1 = 周一 … 7 = 周日 */
export function weekday(date: string): number {
  const day = new Date(`${date}T00:00:00Z`).getUTCDay()
  return day === 0 ? 7 : day
}

/** 某月的月历：从这个月 1 号所在周的周一，到最后一天所在周的周日 */
export function monthGrid(month: string): { from: string; to: string; days: string[] } {
  const first = `${month}-01`
  const d = new Date(`${first}T00:00:00Z`)
  const last = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 0)).toISOString().slice(0, 10)
  const from = addDays(first, 1 - weekday(first))
  const to = addDays(last, 7 - weekday(last))
  const days: string[] = []
  for (let day = from; day <= to; day = addDays(day, 1)) days.push(day)
  return { from, to, days }
}

export function shiftMonth(month: string, delta: number): string {
  const d = new Date(`${month}-01T00:00:00Z`)
  return new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + delta, 1)).toISOString().slice(0, 7)
}

/** 分钟显示成小时，保留一位小数 */
export function hours(minutes: number): string {
  return (Math.round((minutes / 60) * 10) / 10).toString()
}
