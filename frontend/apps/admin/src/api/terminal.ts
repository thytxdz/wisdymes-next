// 工位终端接口（2026-11-25；2026-11-26 搬到 mes-server）：路径 /api/execution/terminal，和其他管理端接口一样。
// 工位终端是手动的生产执行，不依赖设备集成平台 eip。
// 类型全部来自后端生成的 schema.d.ts；可能为空的字段这里改正。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type TerminalStationOption = Nullable<Schemas['TerminalStationOption'], 'lineName' | 'operationCode'>
export type TerminalParam = Nullable<Schemas['TerminalParam'], 'unit' | 'decimals'>
export type TerminalNgCode = Schemas['TerminalNgCode']
export type TerminalOperation = Omit<Schemas['TerminalOperation'], 'resultParams'> & { resultParams: TerminalParam[] }
export type TerminalBatch = Nullable<
  Schemas['TerminalBatch'],
  'status' | 'orderCode' | 'productCode' | 'productName' | 'activatedBy'
>
export type TerminalEquipment = Omit<Nullable<Schemas['TerminalEquipment'], 'name'>, 'batch'> & {
  batch: TerminalBatch | null
}
export type TerminalOperator = Nullable<Schemas['TerminalOperator'], 'employeeNo' | 'name' | 'teamCode' | 'teamName'>
export type TerminalContext = Omit<
  Nullable<Schemas['TerminalContext'], 'lineName' | 'shiftCode'>,
  'operator' | 'equipment' | 'operation'
> & { operator: TerminalOperator | null; equipment: TerminalEquipment[]; operation: TerminalOperation }

export type TerminalEventType = Schemas['TerminalEventRequest']['type']
export type TerminalUnit = Schemas['TerminalUnit']
export type TerminalEventRequest = Schemas['TerminalEventRequest']
export type TerminalUnitResult = Nullable<Schemas['TerminalUnitResult'], 'state' | 'operation' | 'errorCode' | 'message'>
export type TerminalEventResult = Omit<Nullable<Schemas['TerminalEventResult'], 'errorCode' | 'message'>, 'results'> & {
  results: TerminalUnitResult[]
}
export type TerminalWip = Nullable<
  Schemas['TerminalWip'],
  'batchCode' | 'productCode' | 'productName' | 'equipmentCode' | 'operatorName' | 'inTime'
>
export type TerminalPass = Nullable<
  Schemas['TerminalPass'],
  'batchCode' | 'equipmentCode' | 'outTime' | 'result' | 'ngCode' | 'operatorName'
>

const STATIONS = '/api/execution/terminal/stations'
const station = (code: string) => `${STATIONS}/${encodeURIComponent(code)}`

export const terminalApi = {
  stations: (keyword?: string) => request<TerminalStationOption[]>('GET', STATIONS, { query: { keyword } }),
  context: (code: string) => request<TerminalContext>('GET', station(code)),
  signOn: (code: string, badge: string) =>
    request<TerminalContext>('POST', `${station(code)}/sign-on`, { body: { badge } }),
  signOff: (code: string) => request<TerminalContext>('POST', `${station(code)}/sign-off`),
  event: (code: string, body: TerminalEventRequest) =>
    request<TerminalEventResult>('POST', `${station(code)}/events`, { body }),
  wip: (code: string) => request<TerminalWip[]>('GET', `${station(code)}/wip`),
  passes: (code: string, limit = 50) =>
    request<TerminalPass[]>('GET', `${station(code)}/passes`, { query: { limit } }),
}
