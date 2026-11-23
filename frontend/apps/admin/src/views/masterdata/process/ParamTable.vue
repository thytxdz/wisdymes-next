<script setup lang="ts">
// 一道工序的参数表（工艺标准、配方共用）。
// - 工艺标准：产品特性；数值参数填 下限 / 标准值 / 上限，是否、文本参数填期望值；
// - 配方：设备设定填 设定值 / 下限 / 上限 / 方式（下发、只校验）；过程特性填 下限 / 上限。
// 特殊特性（客户特殊特性清单里的 ☆）在名称后面标出来。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ProcessParam } from '@/api/process'
import { uomName } from '@/api/uom'
import {
  type PasteColumn,
  booleanColumn,
  numberColumn,
  onGridPaste,
  parseYesNo,
  skipColumn,
  textColumn,
} from '@/components/grid/pasteGrid'
import { type ParamRow, judgeMissing, rangeValid, rowFilled } from './processModel'

const props = defineProps<{
  kind: 'standard' | 'recipe'
  params: ProcessParam[]
  /** 和 params 一一对应（同样的顺序） */
  rows: ParamRow[]
  readonly: boolean
  /** 没有参数时的提示，不填用默认的 */
  emptyText?: string
  /** 配方里：特殊特性的参数（按产品当前使用的工艺标准） */
  specialIds?: string[]
}>()
const { t } = useI18n()

const lines = computed(() => props.params.map((p, i) => ({ p, r: props.rows[i]! })))
const byCode = computed(() => new Map(props.params.map((p) => [p.code, p])))
/** 这道工序填了标准时，参与判定的结果参数才要求有上下限（和后端规则一致） */
const anyFilled = computed(() => props.rows.some(rowFilled))

function settingLabel(p: ProcessParam) {
  const s = p.settingCode ? byCode.value.get(p.settingCode) : undefined
  return s ? `${uomName(s.names, s.code)}（${s.code}）` : p.settingCode
}

/** 配方里设备过程参数没有设定值；文本 / 是否参数没有上下限 */
const targetDisabled = (p: ProcessParam) => props.kind === 'recipe' && p.paramType === 'PROCESS'
const limitDisabled = (p: ProcessParam) => p.dataType !== 'NUMBER'

type Line = { p: ProcessParam; r: ParamRow }

/** 从 Excel 粘贴：列的顺序和下面表格显示的列一样；行是固定的（每个参数一行），不加行 */
const pasteColumns = computed<PasteColumn<Line>[]>(() => {
  const editable = () => !props.readonly
  const cols: PasteColumn<Line>[] = []
  if (props.kind === 'recipe') cols.push(skipColumn())
  cols.push(skipColumn(), skipColumn())
  // 标准值 / 设定值：数值填数字，是否填 是 / 否，文本照原样
  cols.push({
    key: 'target',
    set: (l, v) => {
      if (!editable() || targetDisabled(l.p)) return false
      if (l.p.dataType === 'NUMBER') return numberColumn<Line>('target', (x, n) => (x.r.target = n)).set!(l, v)
      if (l.p.dataType === 'BOOLEAN') {
        if (v === '') {
          l.r.targetText = null
          return true
        }
        const b = parseYesNo(v)
        if (b === null) return false
        l.r.targetText = String(b)
        return true
      }
      l.r.targetText = v || null
      return true
    },
  })
  const limit = (l: Line) => editable() && !limitDisabled(l.p)
  cols.push(
    numberColumn<Line>('lower', (l, n) => (l.r.lowerLimit = n), limit),
    numberColumn<Line>('upper', (l, n) => (l.r.upperLimit = n), limit),
  )
  if (props.kind === 'standard') cols.push(booleanColumn<Line>('special', (l, b) => (l.r.special = b), editable))
  cols.push(textColumn<Line>('remark', (l, v) => (l.r.remark = v), editable))
  return cols
})

function onPaste(event: ClipboardEvent) {
  if (!props.readonly) onGridPaste(event, lines.value, pasteColumns.value)
}
</script>

<template>
  <div v-if="!readonly && lines.length > 0" class="paste-hint">{{ t('paste.hint') }}</div>
  <el-table @paste="onPaste" :data="lines" row-key="p.id" border size="small" :empty-text="emptyText ?? t('process.param.empty')" data-test="param-table">
    <!-- 工艺标准里都是产品特性，不用显示类型 -->
    <el-table-column v-if="kind === 'recipe'" :label="t('process.param.type')" width="96">
      <template #default="{ row }">
        <el-tag size="small" effect="plain" :type="row.p.paramType === 'SETTING' ? 'info' : 'primary'">
          {{ t(`process.paramType.${row.p.paramType}`) }}
        </el-tag>
      </template>
    </el-table-column>
    <el-table-column :label="t('process.param.name')" min-width="160">
      <template #default="{ row }">
        <div>{{ uomName(row.p.names, row.p.code) }}</div>
        <div class="sub">
          {{ row.p.code }}
          <el-tag v-if="row.p.judge" size="small" type="warning" effect="plain">{{ t('process.param.judge') }}</el-tag>
          <el-tag v-if="kind === 'recipe' && specialIds?.includes(row.p.id)" size="small" type="danger" effect="plain" data-test="special">
            ☆ {{ t('process.param.special') }}
          </el-tag>
          <span v-if="row.p.collectMode === 'SAMPLED'">· {{ t(row.p.paramType === 'PRODUCT' ? 'process.param.sampled' : 'process.param.sampledProcess') }}</span>
        </div>
        <div v-if="kind === 'recipe' && row.p.settingCode" class="sub">{{ t('process.param.setting', { name: settingLabel(row.p) }) }}</div>
      </template>
    </el-table-column>
    <el-table-column :label="t('process.param.unit')" width="70">
      <template #default="{ row }">{{ row.p.unit ?? '' }}</template>
    </el-table-column>
    <el-table-column :label="kind === 'recipe' ? t('process.param.setValue') : t('process.param.target')" min-width="120">
      <template #default="{ row }">
        <template v-if="!targetDisabled(row.p)">
          <el-input-number
            v-if="row.p.dataType === 'NUMBER'"
            v-model="row.r.target"
            :value-on-clear="null"
            :controls="false"
            size="small"
            :disabled="readonly"
            class="cell"
            data-test="param-target"
          />
          <el-select
            v-else-if="row.p.dataType === 'BOOLEAN'"
            v-model="row.r.targetText"
            clearable
            :value-on-clear="null"
            size="small"
            :disabled="readonly"
            class="cell"
          >
            <el-option value="true" :label="t('common.yes')" />
            <el-option value="false" :label="t('common.no')" />
          </el-select>
          <el-input v-else v-model="row.r.targetText" maxlength="200" size="small" :disabled="readonly" class="cell" />
        </template>
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('process.param.lower')" min-width="100">
      <template #default="{ row }">
        <el-input-number v-if="!limitDisabled(row.p)" v-model="row.r.lowerLimit" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" data-test="param-lower" />
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('process.param.upper')" min-width="130">
      <template #default="{ row }">
        <el-input-number v-if="!limitDisabled(row.p)" v-model="row.r.upperLimit" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" data-test="param-upper" />
        <span v-else class="sub">—</span>
        <div v-if="!rangeValid(row.r)" class="error">{{ t('process.param.rangeInvalid') }}</div>
        <div v-else-if="kind === 'standard' && anyFilled && judgeMissing(row.p, row.r)" class="warn" data-test="judge-missing">{{ t('process.param.judgeMissing') }}</div>
      </template>
    </el-table-column>
    <el-table-column v-if="kind === 'standard'" :label="`☆ ${t('process.param.special')}`" width="90" align="center">
      <template #default="{ row }">
        <el-checkbox v-model="row.r.special" :disabled="readonly" data-test="param-special" />
      </template>
    </el-table-column>
    <el-table-column :label="t('process.field.remark')" min-width="120">
      <template #default="{ row }">
        <el-input v-model="row.r.remark" maxlength="500" size="small" :disabled="readonly" class="cell" />
      </template>
    </el-table-column>
  </el-table>
</template>

<style scoped>
.paste-hint {
  margin-block-end: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.cell {
  width: 100%;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.error {
  color: var(--el-color-danger);
  font-size: 12px;
}
.warn {
  color: var(--el-color-warning);
  font-size: 12px;
}
</style>
