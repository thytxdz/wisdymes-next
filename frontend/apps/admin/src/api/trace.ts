// 产品全流程追溯（2026-11-29，验证版）：输入任意条码、卷号、浆料批次或原材料批次号，带出全部来源和去向。
// 身份线索 = 谱系边（条码变化时记），时间线索 = 上料时间窗（原材料不逐颗记投料）。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type Certainty = Schemas['TraceWip']['certainty']
export type TraceRoute = Nullable<Schemas['TraceRoute'], 'materialCode' | 'materialName'>
export type TraceStep = Schemas['TraceStep']
export type TraceWip = Nullable<
  Schemas['TraceWip'],
  'operationCode' | 'unitState' | 'result' | 'ngCode' | 'outQty' | 'uom' | 'equipmentCode' | 'outTime'
>
export type RecallSummary = Schemas['RecallSummary']
export type TraceLotUse = Nullable<
  Schemas['TraceLotUse'],
  'equipmentCodes' | 'materialCode' | 'materialName' | 'consumedQty' | 'unit' | 'unloadedAt'
>
export type TraceResult = Omit<
  Nullable<Schemas['TraceResult'], 'queryKind' | 'productCode' | 'productName' | 'recall'>,
  'routes' | 'wips' | 'lotUses'
> & { routes: TraceRoute[]; wips: TraceWip[]; lotUses: TraceLotUse[] }

export type TraceInput = Nullable<
  Schemas['TraceInput'],
  | 'lotId'
  | 'materialCode'
  | 'materialName'
  | 'relation'
  | 'qty'
  | 'uom'
  | 'sourceOperation'
  | 'pointCode'
  | 'from'
  | 'to'
>
export type TraceChar = Nullable<
  Schemas['TraceChar'],
  'unit' | 'value' | 'lower' | 'target' | 'upper' | 'judge' | 'collectMode'
>
export type TraceEnv = Nullable<
  Schemas['TraceEnv'],
  | 'temperatureMin'
  | 'temperatureMax'
  | 'humidityMin'
  | 'humidityMax'
  | 'dewPointMin'
  | 'dewPointMax'
  | 'particleMax'
>
export type TraceRecipe = Omit<
  Nullable<Schemas['TraceRecipe'], 'effectiveDate' | 'equipmentRecipeCode' | 'equipmentModelCode'>,
  'settings'
> & { settings: TraceChar[] }
export type TraceSnapshot = Omit<
  Nullable<
    Schemas['TraceSnapshot'],
    | 'workOrderCode'
    | 'routeRevision'
    | 'bomRevision'
    | 'standardRevision'
    | 'standardEffective'
    | 'specRevision'
    | 'specReason'
    | 'specBy'
    | 'specAt'
  >,
  'recipes'
> & { recipes: TraceRecipe[] }
export type TraceChild = Nullable<Schemas['TraceChild'], 'operationCode'>
export type TraceMark = Nullable<
  Schemas['TraceMark'],
  | 'operationCode'
  | 'equipmentCode'
  | 'positionM'
  | 'lengthMm'
  | 'removedAt'
  | 'removedOperationCode'
  | 'removedUnitCode'
  | 'wasteQty'
  | 'wasteUom'
>
export type PassDetail = Omit<
  Nullable<
    Schemas['PassDetail'],
    'workOrderCode' | 'batchCode' | 'shiftCode' | 'operatorName' | 'lineName'
  >,
  'wip' | 'inputs' | 'marks' | 'outputs' | 'productChars' | 'processChars' | 'sampled' | 'env' | 'snapshot'
> & {
  wip: TraceWip
  inputs: TraceInput[]
  marks: TraceMark[]
  outputs: TraceChild[]
  productChars: TraceChar[]
  processChars: TraceChar[]
  sampled: TraceChar[]
  env: TraceEnv | null
  snapshot: TraceSnapshot
}

// 原材料批次履历（生产管理的接口）：批次信息、IQC、出入库流水、投料记录
export type LotMovement = Nullable<
  Schemas['LotMovement'],
  'warehouseCode' | 'refDocType' | 'refDocCode' | 'reasonCode'
>
export type LotLoad = Nullable<
  Schemas['LotLoad'],
  'equipmentCodes' | 'consumedQty' | 'remainingQty' | 'batchCode' | 'unloadedBy' | 'unloadedAt'
>
export type LotHistory = Omit<
  Nullable<
    Schemas['LotHistory'],
    'materialCode' | 'materialName' | 'unit' | 'supplierLot' | 'mfgDate' | 'expiryDate'
  >,
  'movements' | 'loads'
> & { movements: LotMovement[]; loads: LotLoad[] }

export const traceApi = {
  trace: (code: string) => request<TraceResult>('GET', '/api/execution/trace', { query: { code } }),
  pass: (passId: string, inTime: string) =>
    request<PassDetail>('GET', `/api/execution/trace/passes/${passId}`, { query: { inTime } }),
  lotHistory: (lotId: string) => request<LotHistory>('GET', `/api/production/lot-history/${lotId}`),
}
