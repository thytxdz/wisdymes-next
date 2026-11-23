<script setup lang="ts">
// 工序新建/编辑弹窗（2026-11-19 决策）。页签：基本信息、4 类参数、做这道工序的工位（只读）。
// - 参数随工序一起保存；同一类参数按表格里的先后排序。
// - 启用过的工序，已有参数的编码、数据类型不能改（生产数据已经按它记录），要改就新增一个参数（后端也会检查）。
// - 判定、SPC、数据来源只有产品结果参数有；采集方式、对应设定参数只有设备过程参数有；单位、小数位只有数值有。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import {
  COLLECT_MODES,
  DATA_TYPES,
  PARAM_TYPES,
  PARAM_UNIT_DICT,
  POLARITIES,
  SOURCES,
  operationApi,
  type AreaOption,
  type CollectMode,
  type OperationView,
  type ParamDataType,
  type ParamInput,
  type ParamSource,
  type ParamType,
  type Polarity,
  type StationRef,
} from '@/api/operation'
import {
  type PasteColumn,
  booleanColumn,
  numberColumn,
  onGridPaste,
  optionColumn,
  skipColumn,
  textColumn,
} from '@/components/grid/pasteGrid'
import { useDialogFullscreen } from '@/components/dialog/useDialogFullscreen'
import { codeEditable } from '@/components/status/dataStatus'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import { LOCALES } from '@/locales'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ operation: OperationView | null; readonly?: boolean }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

interface ParamRow {
  key: number
  id?: string
  paramType: ParamType
  code: string
  names: Record<string, string>
  dataType: ParamDataType
  unit: string | null
  decimals: number | null
  required: boolean
  judge: boolean
  spc: boolean
  source: ParamSource
  collectMode: CollectMode | null
  settingCode: string | null
  special: boolean
  remark: string
}

const { t } = useI18n()
const isEdit = computed(() => props.operation !== null)
const isDraft = computed(() => codeEditable(current.value?.status))
const saving = ref(false)
const loading = ref(false)
const errors = ref<Record<string, string>>({})
const tab = ref<string>('basic')
const current = ref<OperationView | null>(null)
const areas = ref<AreaOption[]>([])
const units = ref<{ value: string; label: string }[]>([])
const stations = ref<StationRef[]>([])
let nextKey = 1

const form = reactive({
  code: '',
  names: {} as Record<string, string>,
  areaId: null as string | null,
  polarity: 'NONE' as Polarity,
  reportPoint: false,
  codingPoint: false,
  sortOrder: 0,
  remark: '',
})
const params = ref<ParamRow[]>([])

/** NG 代码（标准不良代码，各设备型号共用） */
interface NgRow {
  key: number
  id?: string
  code: string
  names: Record<string, string>
  definition: string
  handling: string
  guideDocument: string
  remark: string
}
const ngs = ref<NgRow[]>([])

const rowsOf = (type: ParamType) => params.value.filter((p) => p.paramType === type)
const settingCodes = computed(() => rowsOf('SETTING').map((p) => p.code).filter((c) => c))
/** 已有参数在启用过的工序里，编码和数据类型锁定 */
const locked = (row: ParamRow) => !!row.id && !isDraft.value

/** 选项里没有的单位（后来被停用了）也要能显示 */
const unitOptions = computed(() => {
  const known = new Set(units.value.map((u) => u.value))
  const extra = params.value
    .map((p) => p.unit)
    .filter((u): u is string => !!u && !known.has(u))
    .map((u) => ({ value: u, label: t(dictKey(PARAM_UNIT_DICT, u)) }))
  return [...units.value, ...extra]
})

// 全屏：参数多时点一下铺满窗口（和旧系统一样），记住上次的选择
const { fullscreen, toggle: toggleFullscreen } = useDialogFullscreen('operation')

watch(visible, async (open) => {
  if (!open) return
  errors.value = {}
  tab.value = 'basic'
  current.value = props.operation
  fill(props.operation)
  loading.value = true
  try {
    const [detail, unitList, areaList] = await Promise.all([
      props.operation ? operationApi.get(props.operation.id) : Promise.resolve(null),
      dictApi.options(PARAM_UNIT_DICT).catch(() => []),
      props.readonly ? Promise.resolve([]) : operationApi.areaOptions().catch(() => []),
    ])
    units.value = unitList
    areas.value = areaList
    if (detail) {
      current.value = detail
      fill(detail)
    }
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
})

function fill(o: OperationView | null) {
  Object.assign(form, {
    code: o?.code ?? '',
    names: Object.fromEntries(LOCALES.map((l) => [l.value, o?.names[l.value] ?? ''])),
    areaId: o?.areaId ?? null,
    polarity: o?.polarity ?? 'NONE',
    reportPoint: o?.reportPoint ?? false,
    codingPoint: o?.codingPoint ?? false,
    sortOrder: o?.sortOrder ?? 0,
    remark: o?.remark ?? '',
  })
  stations.value = o?.stations ?? []
  ngs.value = (o?.ngCodes ?? []).map((n) => ({
    key: nextKey++,
    id: n.id,
    code: n.code,
    names: Object.fromEntries(LOCALES.map((l) => [l.value, n.names[l.value] ?? ''])),
    definition: n.definition ?? '',
    handling: n.handling ?? '',
    guideDocument: n.guideDocument ?? '',
    remark: n.remark ?? '',
  }))
  params.value = (o?.params ?? []).map((p) => ({
    key: nextKey++,
    id: p.id,
    paramType: p.paramType,
    code: p.code,
    names: Object.fromEntries(LOCALES.map((l) => [l.value, p.names[l.value] ?? ''])),
    dataType: p.dataType,
    unit: p.unit,
    decimals: p.decimals,
    required: p.required,
    judge: p.judge,
    spc: p.spc,
    source: p.source ?? 'EQUIPMENT',
    collectMode: p.collectMode,
    settingCode: p.settingCode,
    special: p.special,
    remark: p.remark ?? '',
  }))
}

/** 当前区域显示的工段（没有加载到选项时，至少显示已选的那个） */
const areaChoices = computed(() => {
  const list = areas.value.map((a) => ({ value: a.id, label: `${a.name ?? a.code}（${a.code}）`, status: a.status }))
  const o = current.value
  if (o?.areaId && !list.some((a) => a.value === o.areaId)) {
    list.push({ value: o.areaId, label: `${o.areaName ?? o.areaCode}（${o.areaCode}）`, status: 'ACTIVE' })
  }
  return list
})

function addParam(type: ParamType) {
  params.value.push({
    key: nextKey++,
    paramType: type,
    code: '',
    names: Object.fromEntries(LOCALES.map((l) => [l.value, ''])),
    dataType: 'NUMBER',
    unit: null,
    decimals: null,
    required: false,
    judge: type === 'PRODUCT',
    spc: false,
    source: 'EQUIPMENT',
    // 产品特性默认按产品采集，过程特性默认按时间采样；设备设定没有采集方式
    collectMode: type === 'PRODUCT' ? 'PER_UNIT' : type === 'PROCESS' ? 'SAMPLED' : null,
    settingCode: null,
    special: false,
    remark: '',
  })
}

/** 连续测 / 按时间采样的产品特性不能判定、不做 SPC */
function collectModeChanged(row: ParamRow) {
  if (row.collectMode !== 'PER_UNIT') {
    row.judge = false
    row.spc = false
  }
}

/**
 * 从 Excel 粘贴：列的顺序必须和下面表格里显示的列一样（每类参数显示的列不同）。
 * 已启用工序的已有参数，编码和数据类型锁住，粘贴时跳过。
 */
function pasteColumns(type: ParamType): PasteColumn<ParamRow>[] {
  const editable = () => !props.readonly
  const unlocked = (r: ParamRow) => !props.readonly && !locked(r)
  const dict = (name: string, values: readonly string[]) => () =>
    values.map((v) => ({ value: v, label: t(dictKey(name, v)) }))
  const cols: PasteColumn<ParamRow>[] = [
    textColumn('code', (r, v) => (r.code = v), unlocked),
    ...LOCALES.map((l) => textColumn<ParamRow>(`name.${l.value}`, (r, v) => (r.names[l.value] = v), editable)),
    optionColumn('dataType', dict('masterdata.paramDataType', DATA_TYPES), (r, v) => (r.dataType = v as ParamDataType), unlocked, false),
    optionColumn('unit', () => unitOptions.value, (r, v) => (r.unit = v), (r) => editable() && r.dataType === 'NUMBER'),
    numberColumn('decimals', (r, v) => (r.decimals = v), (r) => editable() && r.dataType === 'NUMBER'),
  ]
  if (type !== 'SETTING') {
    cols.push(
      booleanColumn('required', (r, v) => (r.required = v), editable),
      optionColumn(
        'collectMode',
        dict('masterdata.paramCollectMode', COLLECT_MODES),
        (r, v) => {
          r.collectMode = v as CollectMode
          collectModeChanged(r)
        },
        editable,
        false,
      ),
    )
  }
  if (type === 'PRODUCT') {
    const judgeable = (r: ParamRow) => editable() && r.collectMode === 'PER_UNIT'
    cols.push(booleanColumn('judge', (r, v) => (r.judge = v), judgeable), booleanColumn('spc', (r, v) => (r.spc = v), judgeable))
  }
  if (type !== 'SETTING') {
    cols.push(
      optionColumn('source', dict('masterdata.paramSource', SOURCES), (r, v) => (r.source = v as ParamSource), editable, false),
      booleanColumn('special', (r, v) => (r.special = v), editable),
    )
  }
  if (type === 'PROCESS') {
    cols.push(
      optionColumn('settingCode', () => settingCodes.value.map((c) => ({ value: c, label: c })), (r, v) => (r.settingCode = v), editable),
    )
  }
  cols.push(textColumn('remark', (r, v) => (r.remark = v), editable), skipColumn())
  return cols
}

function pasteParams(event: ClipboardEvent, type: ParamType) {
  if (props.readonly) return
  onGridPaste(event, rowsOf(type), pasteColumns(type), () => {
    addParam(type)
    return params.value[params.value.length - 1]!
  })
}

function addNg(): NgRow {
  const row: NgRow = {
    key: nextKey++,
    code: '',
    names: Object.fromEntries(LOCALES.map((l) => [l.value, ''])),
    definition: '',
    handling: '',
    guideDocument: '',
    remark: '',
  }
  ngs.value.push(row)
  return ngs.value[ngs.value.length - 1]!
}

/** 工序启用过：已有 NG 代码的编码不能改（设备和生产记录按编码上报） */
const ngLocked = (row: NgRow) => !!row.id && !isDraft.value

function moveNg(index: number, delta: number) {
  const to = index + delta
  if (to < 0 || to >= ngs.value.length) return
  const list = [...ngs.value]
  const [x] = list.splice(index, 1)
  list.splice(to, 0, x!)
  ngs.value = list
}

/** 从 Excel 粘贴 NG 代码：列的顺序和表格一样 */
function pasteNgs(event: ClipboardEvent) {
  if (props.readonly) return
  const editable = () => !props.readonly
  const columns: PasteColumn<NgRow>[] = [
    textColumn('code', (r, v) => (r.code = v), (r) => editable() && !ngLocked(r)),
    ...LOCALES.map((l) => textColumn<NgRow>(`name.${l.value}`, (r, v) => (r.names[l.value] = v), editable)),
    textColumn('definition', (r, v) => (r.definition = v), editable),
    textColumn('handling', (r, v) => (r.handling = v), editable),
    textColumn('guideDocument', (r, v) => (r.guideDocument = v), editable),
    textColumn('remark', (r, v) => (r.remark = v), editable),
    skipColumn(),
  ]
  onGridPaste(event, ngs.value, columns, addNg)
}

function removeParam(row: ParamRow) {
  params.value = params.value.filter((p) => p.key !== row.key)
}

/** 同一类参数里上移一位 */
function moveUp(row: ParamRow) {
  const same = rowsOf(row.paramType)
  const i = same.indexOf(row)
  if (i <= 0) return
  const list = [...params.value]
  const a = list.indexOf(same[i - 1]!)
  const b = list.indexOf(row)
  ;[list[a], list[b]] = [list[b]!, list[a]!]
  params.value = list
}

function toInput(p: ParamRow): ParamInput {
  const number = p.dataType === 'NUMBER'
  return {
    id: p.id,
    paramType: p.paramType,
    code: p.code.trim(),
    names: p.names,
    dataType: p.dataType,
    unit: number ? (p.unit ?? undefined) : undefined,
    decimals: number ? (p.decimals ?? undefined) : undefined,
    required: p.required,
    judge: p.judge,
    spc: p.spc,
    source: p.source,
    collectMode: p.collectMode ?? undefined,
    settingCode: p.settingCode ?? undefined,
    special: p.special,
    remark: p.remark,
  }
}

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  // 按页签顺序提交，同一类参数保持表格里的先后
  const list = PARAM_TYPES.flatMap((type) => rowsOf(type).map(toInput))
  const body = {
    code: form.code,
    names: form.names,
    areaId: form.areaId ?? undefined,
    polarity: form.polarity,
    reportPoint: form.reportPoint,
    codingPoint: form.codingPoint,
    sortOrder: form.sortOrder,
    params: list,
    ngCodes: ngs.value.map((n) => ({
      id: n.id,
      code: n.code.trim(),
      names: n.names,
      definition: n.definition.trim() || undefined,
      handling: n.handling.trim() || undefined,
      guideDocument: n.guideDocument.trim() || undefined,
      remark: n.remark.trim() || undefined,
    })),
    remark: form.remark,
  }
  try {
    const o = current.value
    if (o) await operationApi.update(o.id, { ...body, ext: o.ext, version: o.version })
    else await operationApi.create({ ...body, ext: {}, activate })
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" width="1180px" top="5vh" :fullscreen="fullscreen" :class="{ 'is-fullscreen': fullscreen }">
    <template #header>
      <div class="dialog-head">
        <span class="dialog-title">
          {{ readonly ? t('operation.viewTitle') : isEdit ? t('operation.editTitle') : t('operation.createTitle') }}
        </span>
        <el-button link :title="t(fullscreen ? 'common.exitFullscreen' : 'common.fullscreen')" data-test="fullscreen" @click="toggleFullscreen">
          {{ t(fullscreen ? 'common.exitFullscreen' : 'common.fullscreen') }}
        </el-button>
      </div>
    </template>
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-tabs v-model="tab" v-loading="loading">
      <el-tab-pane :label="t('operation.tab.basic')" name="basic">
        <el-form label-width="130px" :disabled="readonly" class="basic" @submit.prevent="save()">
          <el-form-item :label="t('operation.field.code')" required :error="errors.code">
            <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" style="width: 260px" data-test="code" />
            <div class="hint">{{ isDraft ? t('operation.codeHint') : t('common.codeLockedHint') }}</div>
          </el-form-item>
          <el-form-item
            v-for="(l, i) in LOCALES"
            :key="l.value"
            :label="t('operation.field.nameIn', { lang: l.label })"
            :required="i === 0"
            :error="i === 0 ? errors.names : undefined"
          >
            <el-input v-model="form.names[l.value]" maxlength="100" />
          </el-form-item>
          <el-form-item :label="t('operation.field.area')" :error="errors.areaId">
            <el-select v-model="form.areaId" clearable filterable style="width: 260px" data-test="area">
              <el-option v-for="a in areaChoices" :key="a.value" :value="a.value" :label="a.label">
                <span>{{ a.label }}</span>
                <span v-if="a.status !== 'ACTIVE'" class="muted">（{{ t(`status.${a.status}`) }}）</span>
              </el-option>
            </el-select>
            <div class="hint">{{ t('operation.areaHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('operation.field.polarity')">
            <el-radio-group v-model="form.polarity">
              <el-radio v-for="p in POLARITIES" :key="p" :value="p">{{ t(dictKey('masterdata.polarity', p)) }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="t('operation.field.flags')">
            <el-checkbox v-model="form.reportPoint">{{ t('operation.field.reportPoint') }}</el-checkbox>
            <el-checkbox v-model="form.codingPoint">{{ t('operation.field.codingPoint') }}</el-checkbox>
            <div class="hint">{{ t('operation.flagsHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('operation.field.sortOrder')" :error="errors.sortOrder">
            <el-input-number v-model="form.sortOrder" :min="0" :max="99999" />
            <div class="hint">{{ t('operation.sortOrderHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('operation.field.remark')" :error="errors.remark">
            <el-input v-model="form.remark" type="textarea" maxlength="500" />
          </el-form-item>
        </el-form>
      </el-tab-pane>

      <el-tab-pane v-for="type in PARAM_TYPES" :key="type" :name="type">
        <template #label>
          {{ t(dictKey('masterdata.paramType', type)) }}
          <span class="count">{{ rowsOf(type).length }}</span>
        </template>
        <div class="param-hint">{{ t(`operation.paramHint.${type}`) }}</div>
        <div class="paste-hint">{{ t('paste.hint') }}</div>
        <el-table :data="rowsOf(type)" row-key="key" border size="small" :data-test="`params-${type}`" @paste="pasteParams($event, type)">
          <el-table-column :label="t('operation.param.code')" width="140">
            <template #default="{ row }">
              <el-input v-model="row.code" :disabled="readonly || locked(row)" maxlength="64" size="small" />
            </template>
          </el-table-column>
          <el-table-column v-for="l in LOCALES" :key="l.value" :label="t('operation.param.nameIn', { lang: l.label })" min-width="130">
            <template #default="{ row }">
              <el-input v-model="row.names[l.value]" :disabled="readonly" maxlength="100" size="small" />
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.param.dataType')" width="100">
            <template #default="{ row }">
              <el-select v-model="row.dataType" :disabled="readonly || locked(row)" size="small">
                <el-option v-for="v in DATA_TYPES" :key="v" :value="v" :label="t(dictKey('masterdata.paramDataType', v))" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.param.unit')" width="110">
            <template #default="{ row }">
              <el-select
                v-if="row.dataType === 'NUMBER'"
                v-model="row.unit"
                :disabled="readonly"
                clearable
                filterable
                size="small"
              >
                <el-option v-for="u in unitOptions" :key="u.value" :value="u.value" :label="u.label" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.param.decimals')" width="90">
            <template #default="{ row }">
              <el-input-number
                v-if="row.dataType === 'NUMBER'"
                v-model="row.decimals"
                :disabled="readonly"
                :min="0"
                :max="6"
                :controls="false"
                :value-on-clear="null"
                size="small"
                style="width: 100%"
              />
            </template>
          </el-table-column>
          <el-table-column v-if="type !== 'SETTING'" :label="t('operation.param.required')" width="60" align="center">
            <template #default="{ row }"><el-checkbox v-model="row.required" :disabled="readonly" /></template>
          </el-table-column>
          <template v-if="type !== 'SETTING'">
            <el-table-column :label="t('operation.param.collectMode')" width="140">
              <template #default="{ row }">
                <el-select v-model="row.collectMode" :disabled="readonly" size="small" data-test="param-collect-mode" @change="collectModeChanged(row)">
                  <el-option
                    v-for="v in COLLECT_MODES"
                    :key="v"
                    :value="v"
                    :label="t(dictKey('masterdata.paramCollectMode', v))"
                  />
                </el-select>
              </template>
            </el-table-column>
          </template>
          <template v-if="type === 'PRODUCT'">
            <el-table-column :label="t('operation.param.judge')" width="76" align="center">
              <template #default="{ row }"><el-checkbox v-model="row.judge" :disabled="readonly || row.collectMode !== 'PER_UNIT'" /></template>
            </el-table-column>
            <el-table-column :label="t('operation.param.spc')" width="56" align="center">
              <template #default="{ row }"><el-checkbox v-model="row.spc" :disabled="readonly || row.collectMode !== 'PER_UNIT'" /></template>
            </el-table-column>
          </template>
          <template v-if="type !== 'SETTING'">
            <el-table-column :label="t('operation.param.source')" width="110">
              <template #default="{ row }">
                <el-select v-model="row.source" :disabled="readonly" size="small">
                  <el-option v-for="v in SOURCES" :key="v" :value="v" :label="t(dictKey('masterdata.paramSource', v))" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column :label="t('operation.param.special')" width="76" align="center">
              <template #default="{ row }"><el-checkbox v-model="row.special" :disabled="readonly" data-test="param-special" /></template>
            </el-table-column>
          </template>
          <template v-if="type === 'PROCESS'">
            <el-table-column :label="t('operation.param.settingCode')" width="140">
              <template #default="{ row }">
                <el-select v-model="row.settingCode" :disabled="readonly" clearable filterable size="small">
                  <el-option v-for="c in settingCodes" :key="c" :value="c" :label="c" />
                </el-select>
              </template>
            </el-table-column>
          </template>
          <el-table-column :label="t('operation.param.remark')" min-width="120">
            <template #default="{ row }">
              <el-input v-model="row.remark" :disabled="readonly" maxlength="500" size="small" />
            </template>
          </el-table-column>
          <el-table-column v-if="!readonly" :label="t('common.actions')" width="110" fixed="right">
            <template #default="{ row, $index }">
              <el-button link type="primary" :disabled="$index === 0" @click="moveUp(row)">{{ t('operation.moveUp') }}</el-button>
              <el-button link type="danger" @click="removeParam(row)">{{ t('common.delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button v-if="!readonly" class="add" size="small" :data-test="`add-${type}`" @click="addParam(type)">
          {{ t('operation.addParam') }}
        </el-button>
        <div v-if="!isDraft && !readonly" class="hint">{{ t('operation.paramLockedHint') }}</div>
      </el-tab-pane>

      <el-tab-pane name="ng">
        <template #label>
          {{ t('operation.tab.ng') }}
          <span class="count">{{ ngs.length }}</span>
        </template>
        <div class="param-hint">{{ t('operation.ngHint') }}</div>
        <div v-if="!readonly" class="paste-hint">{{ t('paste.hint') }}</div>
        <el-table :data="ngs" row-key="key" border size="small" data-test="ng-codes" @paste="pasteNgs">
          <el-table-column :label="t('operation.ng.code')" width="130">
            <template #default="{ row }">
              <el-input v-model="row.code" :disabled="readonly || ngLocked(row)" maxlength="64" size="small" />
            </template>
          </el-table-column>
          <el-table-column v-for="l in LOCALES" :key="l.value" :label="t('operation.param.nameIn', { lang: l.label })" min-width="130">
            <template #default="{ row }">
              <el-input v-model="row.names[l.value]" :disabled="readonly" maxlength="100" size="small" />
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.ng.definition')" min-width="180">
            <template #default="{ row }">
              <el-input v-model="row.definition" :disabled="readonly" maxlength="500" size="small" />
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.ng.handling')" min-width="180">
            <template #default="{ row }">
              <el-input v-model="row.handling" :disabled="readonly" maxlength="500" size="small" />
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.ng.guideDocument')" min-width="140">
            <template #default="{ row }">
              <el-input v-model="row.guideDocument" :disabled="readonly" maxlength="200" size="small" :placeholder="t('operation.ng.guidePlaceholder')" />
            </template>
          </el-table-column>
          <el-table-column :label="t('operation.param.remark')" min-width="120">
            <template #default="{ row }">
              <el-input v-model="row.remark" :disabled="readonly" maxlength="500" size="small" />
            </template>
          </el-table-column>
          <el-table-column v-if="!readonly" :label="t('common.actions')" width="110" fixed="right">
            <template #default="{ $index }">
              <el-button link type="primary" :disabled="$index === 0" @click="moveNg($index, -1)">{{ t('operation.moveUp') }}</el-button>
              <el-button link type="danger" @click="ngs.splice($index, 1)">{{ t('common.delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button v-if="!readonly" class="add" size="small" data-test="add-ng" @click="addNg">{{ t('operation.addNg') }}</el-button>
        <div v-if="!isDraft && !readonly" class="hint">{{ t('operation.ngLockedHint') }}</div>
      </el-tab-pane>

      <el-tab-pane v-if="isEdit" name="stations">
        <template #label>
          {{ t('operation.tab.stations') }}
          <span class="count">{{ stations.length }}</span>
        </template>
        <div class="param-hint">{{ t('operation.stationsHint') }}</div>
        <el-table :data="stations" border size="small">
          <el-table-column :label="t('operation.station.line')" min-width="160">
            <template #default="{ row }">{{ row.lineName ?? row.lineCode }}（{{ row.lineCode }}）</template>
          </el-table-column>
          <el-table-column :label="t('operation.station.code')" prop="code" width="160" />
          <el-table-column :label="t('operation.station.name')" prop="name" min-width="160" />
          <el-table-column :label="t('common.status')" width="120">
            <template #default="{ row }"><DataStatusTag :status="row.status" :missing="[]" /></template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
    <template #footer>
      <el-button @click="visible = false">{{ t(readonly ? 'common.close' : 'common.cancel') }}</el-button>
      <template v-if="!readonly">
        <el-button v-if="isEdit" type="primary" :loading="saving" data-test="save" @click="save()">{{ t('common.save') }}</el-button>
        <template v-else>
          <el-button :loading="saving" data-test="save-draft" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
          <el-button type="primary" :loading="saving" @click="save(true)">{{ t('common.saveAndActivate') }}</el-button>
        </template>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.paste-hint {
  margin-block-end: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.dialog-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-inline-end: 24px;
}
.dialog-title {
  flex: 1;
  font-size: 18px;
  line-height: 24px;
}
.draft-hint {
  margin-block-end: 12px;
}
.basic {
  max-inline-size: 720px;
}
.hint,
.param-hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.param-hint {
  margin-block-end: 8px;
}
.count {
  margin-inline-start: 4px;
  color: var(--el-text-color-secondary);
}
.muted {
  color: var(--el-text-color-secondary);
}
.add {
  margin-block: 8px 4px;
}
</style>
