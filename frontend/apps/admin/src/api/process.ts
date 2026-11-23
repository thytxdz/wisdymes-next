// 工艺标准和配方接口（2026-11-21 决策）。
// - 工艺标准：产品要达到什么。一个产品 + 版本，定义各工序产品过程参数、产品结果参数的标准，各产线通用。
// - 配方：设备怎么做。产品 + 工序 + 设备型号（不选 = 这道工序的所有型号通用）+ 版本；三种类型：
//   参数配方（设定值 + 允许范围 + 下发 / 只校验）、匀浆制胶配方（干料配比、目标固含量、搅拌工步）、
//   化成分容工步配方（充放电工步，或者只记设备上的配方号）。
// - 两边都是：启用后不能改，要改就"复制为新版本"；只有草稿能删除；可以复制给别的产品。
import { request } from './http'
import type { DataStatus } from '@/components/status/dataStatus'

export interface ProcessMaterial {
  id: string
  code: string
  name: string | null
  spec: string | null
  /** PRODUCT 产品、PURCHASED 物料 */
  type: string
  status: DataStatus
}

export interface ProcessOperation {
  id: string
  code: string
  names: Record<string, string>
  status: DataStatus
}

/** 产品特性（放工艺标准）、过程特性和设备设定（放配方） */
export type ParamType = 'PRODUCT' | 'PROCESS' | 'SETTING'
export type ParamDataType = 'NUMBER' | 'TEXT' | 'BOOLEAN'

export interface ProcessParam {
  id: string
  operationId: string
  paramType: ParamType
  code: string
  names: Record<string, string>
  dataType: ParamDataType
  unit: string | null
  decimals: number | null
  /** 参与 OK/NG 判定（只有按产品采集的产品特性） */
  judge: boolean
  /** PER_UNIT 按产品、SAMPLED 连续测 / 按时间采样（设备设定没有） */
  collectMode: 'PER_UNIT' | 'SAMPLED' | null
  /** 过程特性对应的设定参数编码 */
  settingCode: string | null
  /** 工序上的默认特殊特性（新建工艺标准时带出来，工艺标准里按产品改） */
  special: boolean
}

export interface ProcessModel {
  id: string
  code: string
  name: string | null
  /** 设备厂家 */
  supplierName: string | null
  /** 型号能做的工序 */
  operationIds: string[]
  status: DataStatus
}

export interface ProcessFormOptions {
  materials: ProcessMaterial[]
  operations: ProcessOperation[]
  params: ProcessParam[]
  models: ProcessModel[]
}

/** 产出这个产品的工艺流程段里的工序，按流程分组 */
export interface OperationGroup {
  routeId: string
  routeLabel: string
  routeStatus: DataStatus
  operationIds: string[]
}

// ---------- 工艺标准 ----------

export interface StandardItem {
  paramId: string
  lowerLimit: number | null
  target: number | null
  upperLimit: number | null
  /** 是否、文本参数的期望值（是否参数用 true / false） */
  targetText: string | null
  remark: string | null
}

export interface StandardView {
  id: string
  materialId: string
  materialCode: string | null
  materialName: string | null
  materialSpec: string | null
  revision: string
  effectiveDate: string | null
  status: DataStatus
  /** 生产时用的版本 */
  current: boolean
  missing: string[]
  itemCount: number
  operationCount: number
  items: (StandardItem & { operationId: string })[]
  /** 这个产品标为特殊特性的参数（产品特性、过程特性） */
  specials: string[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

interface StandardBody {
  revision: string
  effectiveDate: string | null
  items: StandardItem[]
  specials: string[]
  remark: string | null
  ext: Record<string, unknown>
}

// ---------- 配方 ----------

export type RecipeType = 'PARAMETER' | 'MIXING' | 'FORMATION'
export const RECIPE_TYPES: RecipeType[] = ['PARAMETER', 'MIXING', 'FORMATION']
export type MaterialKind = 'ACTIVE' | 'CONDUCTIVE' | 'BINDER' | 'ADDITIVE' | 'GLUE' | 'SOLVENT'
export const MATERIAL_KINDS: MaterialKind[] = ['ACTIVE', 'CONDUCTIVE', 'BINDER', 'ADDITIVE', 'GLUE', 'SOLVENT']
export type MixingAction = 'FEED' | 'MIX' | 'FEED_MIX' | 'VACUUM' | 'REST'
export const MIXING_ACTIONS: MixingAction[] = ['FEED', 'FEED_MIX', 'MIX', 'VACUUM', 'REST']
export type FormationStepType = 'REST' | 'CC_CHARGE' | 'CV_CHARGE' | 'CCCV_CHARGE' | 'CC_DISCHARGE'
export const FORMATION_STEP_TYPES: FormationStepType[] = ['REST', 'CC_CHARGE', 'CCCV_CHARGE', 'CV_CHARGE', 'CC_DISCHARGE']

export interface RecipeParam {
  paramId: string
  target: number | null
  lowerLimit: number | null
  upperLimit: number | null
  targetText: string | null
  remark: string | null
}

export interface RecipeMaterial {
  materialId: string
  kind: MaterialKind
  /** 干料配比 %（溶剂不填） */
  dryRatio: number | null
  /** 物料自己的固含量 %（胶液这类带溶剂的物料填，不填按 100） */
  solidContent: number | null
  remark: string | null
}

export interface RecipeMaterialView extends RecipeMaterial {
  lineNo: number
  materialCode: string | null
  materialName: string | null
  materialStatus: DataStatus | null
  /** 加入量 %（湿基），按目标固含量算 */
  wetRatio: number | null
}

export interface MixingStep {
  action: MixingAction
  materialId: string | null
  feedPercent: number | null
  feedTolerance: number | null
  durationMin: number | null
  durationTol: number | null
  revolutionRpm: number | null
  revolutionTol: number | null
  dispersionRpm: number | null
  dispersionTol: number | null
  temperatureC: number | null
  temperatureTol: number | null
  vacuumKpa: number | null
  vacuumTol: number | null
  remark: string | null
}

export interface FormationStep {
  stepType: FormationStepType
  currentA: number | null
  voltageV: number | null
  durationMin: number | null
  cutoffVoltageV: number | null
  cutoffCurrentA: number | null
  cutoffCapacityAh: number | null
  temperatureC: number | null
  capacityStep: boolean
  remark: string | null
}

export interface RecipeView {
  id: string
  recipeType: RecipeType
  materialId: string
  materialCode: string | null
  materialName: string | null
  operationId: string
  operationCode: string | null
  operationNames: Record<string, string>
  equipmentModelId: string | null
  equipmentModelCode: string | null
  equipmentModelName: string | null
  revision: string
  effectiveDate: string | null
  equipmentRecipeCode: string | null
  targetSolidContent: number | null
  status: DataStatus
  current: boolean
  missing: string[]
  contentCount: number
  params: RecipeParam[]
  materials: RecipeMaterialView[]
  mixingSteps: (MixingStep & { stepNo: number; materialCode: string | null })[]
  formationSteps: (FormationStep & { stepNo: number })[]
  /** 按目标固含量算出来的溶剂加入量 % */
  solventRatio: number | null
  /** 特殊特性：按产品当前使用的工艺标准；产品还没有时用工序的默认特殊特性 */
  specialParamIds: string[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

export interface RecipeBody {
  equipmentModelId: string | null
  revision: string
  effectiveDate: string | null
  equipmentRecipeCode: string | null
  targetSolidContent: number | null
  params: RecipeParam[]
  materials: RecipeMaterial[]
  mixingSteps: MixingStep[]
  formationSteps: FormationStep[]
  remark: string | null
  ext: Record<string, unknown>
}

function versionedApi<V, B>(base: string) {
  return {
    list: () => request<V[]>('GET', base),
    formOptions: () => request<ProcessFormOptions>('GET', `${base}/form-options`),
    operationGroups: (materialId: string) =>
      request<OperationGroup[]>('GET', `${base}/operation-groups?materialId=${encodeURIComponent(materialId)}`),
    get: (id: string) => request<V>('GET', `${base}/${id}`),
    update: (id: string, body: B & { version: number }) => request<V>('PUT', `${base}/${id}`, { body }),
    /** 复制为新版本；materialId 不填 = 同一个产品 */
    copy: (id: string, revision: string, materialId?: string) =>
      request<V>('POST', `${base}/${id}/copy`, { body: { revision, materialId } }),
    remove: (id: string) => request<void>('DELETE', `${base}/${id}`),
    activate: (ids: string[]) => request<void>('POST', `${base}/activate`, { body: { ids } }),
    deactivate: (ids: string[]) => request<void>('POST', `${base}/deactivate`, { body: { ids } }),
  }
}

export const standardApi = {
  ...versionedApi<StandardView, StandardBody>('/api/masterdata/process-standards'),
  create: (body: StandardBody & { materialId: string; activate: boolean }) =>
    request<StandardView>('POST', '/api/masterdata/process-standards', { body }),
}

export const recipeApi = {
  ...versionedApi<RecipeView, RecipeBody>('/api/masterdata/recipes'),
  create: (body: RecipeBody & { recipeType: RecipeType; materialId: string; operationId: string; activate: boolean }) =>
    request<RecipeView>('POST', '/api/masterdata/recipes', { body }),
}
