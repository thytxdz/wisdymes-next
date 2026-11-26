// 生产日历接口（2026-11-24 决策）：周模板（只记不生产的格子）+ 全厂例外 + 产线例外 + 停线时段。
// 某天某班次开不开：产线例外 > 全厂例外 > 周模板；计划生产时间 = 班次 − 休息 − 停线时段。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type CalendarShift = Schemas['CalendarShift']
export type CalendarView = Omit<Schemas['CalendarView'], 'lineId'> & { lineId: string | null }
export type CalendarDay = Schemas['CalendarDay']
export type DayShift = Omit<Schemas['DayShift'], 'remark'> & { remark: string | null }
export type WeekTemplate = Schemas['WeekTemplate']
export type WeekOff = Schemas['WeekOff']
export type DowntimeView = Omit<Schemas['DowntimeView'], 'remark'> & { remark: string | null }
export type DowntimeInput = Schemas['DowntimeInput']
export type LineOption = Schemas['LineOption']
/** working 为 null 表示恢复默认（删掉这一层的例外） */
export interface DayShiftInput {
  shiftId: string
  working: boolean | null
}

const BASE = '/api/masterdata/calendar'

export const calendarApi = {
  view: (from: string, to: string, lineId?: string | null) =>
    request<CalendarView>('GET', BASE, { query: { from, to, lineId: lineId ?? undefined } }),
  lines: () => request<LineOption[]>('GET', `${BASE}/lines`),
  weekTemplate: () => request<WeekTemplate>('GET', `${BASE}/week-template`),
  saveWeekTemplate: (offs: WeekOff[]) => request<WeekTemplate>('PUT', `${BASE}/week-template`, { body: { offs } }),
  saveDays: (body: { lineId: string | null; dates: string[]; shifts: DayShiftInput[]; remark?: string | null }) =>
    request<CalendarView>('PUT', `${BASE}/days`, { body }),
  downtimes: (from: string, to: string) => request<DowntimeView[]>('GET', `${BASE}/downtimes`, { query: { from, to } }),
  createDowntime: (body: DowntimeInput) => request<DowntimeView>('POST', `${BASE}/downtimes`, { body }),
  updateDowntime: (id: string, body: DowntimeInput) => request<DowntimeView>('PUT', `${BASE}/downtimes/${id}`, { body }),
  removeDowntime: (id: string) => request<void>('DELETE', `${BASE}/downtimes/${id}`),
}
