// 设备运维页面共用的小工具（2026-11-26）：状态颜色、数值项判定、范围文字。
import type {
  CareTaskLine,
  Judgement,
  RepairStatus,
  TaskStatus,
  ToolingState,
} from '@/api/equipmentOps'

type TagType = 'success' | 'warning' | 'info' | 'danger' | 'primary'

export const TOOLING_STATE_TAG: Record<ToolingState, TagType> = {
  IDLE: 'info',
  IN_USE: 'success',
  REPAIR: 'warning',
  SCRAPPED: 'danger',
}

export const TASK_STATUS_TAG: Record<TaskStatus, TagType> = {
  OPEN: 'primary',
  PENDING_CONFIRM: 'warning',
  DONE: 'success',
  CANCELLED: 'info',
}

export const REPAIR_STATUS_TAG: Record<RepairStatus, TagType> = {
  REPORTED: 'danger',
  IN_REPAIR: 'warning',
  OUTSOURCED: 'warning',
  PENDING_CONFIRM: 'primary',
  CLOSED: 'success',
  CANCELLED: 'info',
}

/** 页面上填的结果（还没提交时用来预先显示判定） */
export interface LineInput {
  valueNumber?: number | null
  valueCheck?: boolean | null
}

/** 和后端一样的判定：合格判断项看是否合格；数值项在上下限之内（含）为合格；没填返回 null */
export function judge(line: Pick<CareTaskLine, 'valueType' | 'lowerLimit' | 'upperLimit'>, input: LineInput): Judgement | null {
  if (line.valueType === 'CHECK') {
    if (input.valueCheck === null || input.valueCheck === undefined) return null
    return input.valueCheck ? 'PASS' : 'FAIL'
  }
  const v = input.valueNumber
  if (v === null || v === undefined || Number.isNaN(v)) return null
  const low = line.lowerLimit
  const up = line.upperLimit
  const ok = (low === null || v >= low) && (up === null || v <= up)
  return ok ? 'PASS' : 'FAIL'
}

/** 范围文字：10 ~ 12 N、≥ 10、≤ 12；没有上下限为空 */
export function limitText(line: Pick<CareTaskLine, 'lowerLimit' | 'upperLimit' | 'unit'>): string {
  const unit = line.unit ? ` ${line.unit}` : ''
  if (line.lowerLimit !== null && line.upperLimit !== null) return `${line.lowerLimit} ~ ${line.upperLimit}${unit}`
  if (line.lowerLimit !== null) return `≥ ${line.lowerLimit}${unit}`
  if (line.upperLimit !== null) return `≤ ${line.upperLimit}${unit}`
  return ''
}

/** 今天（浏览器本地日期，yyyy-MM-dd） */
export function todayText(): string {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}
