// 质量页面的小工具（2026-11-26）：解析粘贴的条码、几个对象共同能用的处置方式、状态颜色。
import type { DispositionAction, DispositionUnit, HoldItemStatus, HoldStatus } from '@/api/quality'

type TagType = 'success' | 'warning' | 'danger' | 'info' | 'primary'

/** 扫码或从 Excel 粘贴的条码：按换行、逗号、空格、制表符分开，去掉空的和重复的，保持顺序 */
export function parseCodes(text: string): string[] {
  const seen = new Set<string>()
  const codes: string[] = []
  for (const part of text.split(/[\s,，;；]+/)) {
    const code = part.trim()
    if (code && !seen.has(code)) {
      seen.add(code)
      codes.push(code)
    }
  }
  return codes
}

/** 选中的在制品都能用的处置方式（取交集，按固定顺序） */
export function commonActions(units: Pick<DispositionUnit, 'actions'>[]): DispositionAction[] {
  const order: DispositionAction[] = ['REWORK', 'RETEST', 'CONCESSION', 'SCRAP']
  if (units.length === 0) return []
  return order.filter((a) => units.every((u) => u.actions.includes(a)))
}

/** 让步和报废必须选原因 */
export function needsReason(action: DispositionAction | null | undefined): boolean {
  return action === 'CONCESSION' || action === 'SCRAP'
}

export const HOLD_STATUS_TAG: Record<HoldStatus, TagType> = { OPEN: 'danger', CLOSED: 'info' }

export const ITEM_STATUS_TAG: Record<HoldItemStatus, TagType> = { HELD: 'danger', RELEASED: 'success', DISPOSED: 'info' }

const UNIT_STATE_TAG: Record<string, TagType> = {
  WAITING: 'primary',
  IN_PROCESS: 'warning',
  HOLD_NG: 'danger',
  DONE: 'success',
  SCRAPPED: 'info',
  RELEASED: 'success',
  QUARANTINE: 'warning',
  BLOCKED: 'danger',
}

export function stateTag(state: string | null | undefined): TagType {
  return (state && UNIT_STATE_TAG[state]) || 'info'
}
