// 停机页面共用的小工具（2026-11-29）：状态和大类的颜色、时长文字、日期。
import type { DowntimeCategory, RunState } from '@/api/downtime'

type TagType = 'success' | 'warning' | 'info' | 'danger' | 'primary'

export const RUN_STATES: RunState[] = ['RUN', 'IDLE', 'DOWN', 'OFFLINE']

export const STATE_TAG: Record<RunState, TagType> = {
  RUN: 'success',
  IDLE: 'warning',
  DOWN: 'danger',
  OFFLINE: 'info',
}

/** 状态卡片和时间线的颜色（Element Plus 的语义色变量） */
export const STATE_COLOR: Record<RunState, string> = {
  RUN: 'var(--el-color-success)',
  IDLE: 'var(--el-color-warning)',
  DOWN: 'var(--el-color-danger)',
  OFFLINE: 'var(--el-color-info)',
}

export const CATEGORIES: DowntimeCategory[] = ['FAULT', 'CHANGEOVER', 'MATERIAL', 'PLANNED', 'MINOR_STOP', 'OTHER']

/** 计划停机和短停不算可用率损失 */
export function isAvailabilityLoss(c: DowntimeCategory | null): boolean {
  return c !== 'PLANNED' && c !== 'MINOR_STOP'
}

/** 秒数 → 时:分 或 分:秒，例如 3725 → "1:02:05"，125 → "2:05" */
export function formatSeconds(seconds: number): string {
  const s = Math.max(0, Math.floor(seconds))
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  const pad = (n: number) => String(n).padStart(2, '0')
  return h > 0 ? `${h}:${pad(m)}:${pad(sec)}` : `${m}:${pad(sec)}`
}

/** 本地日期 yyyy-MM-dd */
export function isoDate(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

export function secondsSince(iso: string, now = Date.now()): number {
  return (now - new Date(iso).getTime()) / 1000
}

/**
 * 时间线的一段在当天的位置（百分比）。段可能跨过零点，截到当天。
 */
export function segmentBox(start: string, end: string | null, dayStart: Date, now = Date.now()) {
  const from = dayStart.getTime()
  const to = from + 24 * 3600 * 1000
  const a = Math.max(from, new Date(start).getTime())
  const b = Math.min(to, end ? new Date(end).getTime() : now)
  return { left: ((a - from) / (to - from)) * 100, width: Math.max(0, ((b - a) / (to - from)) * 100) }
}
