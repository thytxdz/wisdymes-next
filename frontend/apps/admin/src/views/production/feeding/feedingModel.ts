// 上料页面的纯逻辑（2026-11-26）：消耗怎么算、调整差额、允许的物料怎么显示、日期范围换成查询参数。
import type { FeedingAllowed, FeedingLoad } from '@/api/feeding'

/** 数字保留 6 位小数，避免 0.1 + 0.2 这类误差 */
function round(n: number): number {
  return Number(n.toFixed(6))
}

/** 下料时的消耗 = 现在数量 − 剩余量（剩余量为空时 = 现在数量，消耗 0） */
export function consumption(current: number, remaining: number | null | undefined): number {
  if (remaining === null || remaining === undefined) return 0
  return round(current - remaining)
}

/** 剩余量是否合法：不能小于 0，不能超过现在数量 */
export function validRemaining(current: number, remaining: number | null | undefined): boolean {
  if (remaining === null || remaining === undefined) return true
  return remaining >= 0 && remaining <= current
}

/** 调整差额：调整后 − 现在（正数 = 上料点加料） */
export function adjustDelta(load: Pick<FeedingLoad, 'currentQty'>, target: number | null | undefined): number {
  if (target === null || target === undefined) return 0
  return round(target - load.currentQty)
}

/** 允许的物料显示成一串：物料编码，物料组显示成"组 编码" */
export function allowedText(allowed: FeedingAllowed[], groupWord: string, anyWord: string): string {
  if (allowed.length === 0) return anyWord
  return allowed
    .map((a) => (a.materialId ? `${a.materialCode ?? ''} ${a.materialName ?? ''}`.trim() : `${groupWord} ${a.groupCode ?? ''}`))
    .join('、')
}

/** 日期范围（YYYY-MM-DD，本地时间）换成接口要的时间：开始当天 0 点、结束第二天 0 点（不含） */
export function dayRange(range: [string, string] | null | undefined): { from?: string; to?: string } {
  if (!range) return {}
  const from = new Date(`${range[0]}T00:00:00`)
  const to = new Date(`${range[1]}T00:00:00`)
  to.setDate(to.getDate() + 1)
  return { from: from.toISOString(), to: to.toISOString() }
}
