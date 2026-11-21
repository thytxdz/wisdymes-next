<script setup lang="ts">
// 表格视图：每段（或 NG 分支）一张卡片（属性 + 步骤表）。工序多的时候录入更快。和流程图视图改的是同一份数据。
// 添加步骤的下拉框和流程图的工序面板一样，只列这一段的产线（多条时取交集）上都有工位的工序。
// 步骤表只放常用字段，其他字段（加工时长、节拍、单位折算、备注）点行首的箭头展开填。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { FormOptions } from '@/api/route'
import BranchFields from './BranchFields.vue'
import TimeLimitTable from './TimeLimitTable.vue'
import type { RouteEditor } from './routeEditor'
import { uomLabel, uomName } from '@/api/uom'
import {
  type EditBranch,
  type EditLimit,
  canAddNg,
  coversLines,
  linesOf,
  noCommonOperations,
  segmentNo,
  stepError,
  usedOperations,
} from './routeModel'
import StepFields from './StepFields.vue'

const props = defineProps<{
  branches: EditBranch[]
  options: FormOptions
  editor: RouteEditor
  readonly: boolean
  gaps: Set<string>
}>()
const limits = defineModel<EditLimit[]>('limits', { required: true })
const { t } = useI18n()

const sorted = computed(() => [
  ...props.branches.filter((b) => b.kind === 'SEGMENT'),
  ...props.branches.filter((b) => b.kind === 'NG'),
])
const used = computed(() => usedOperations(props.branches))
/** 能加到这一段的工序：没停用、还没用过、这一段的每条产线上都有工位（还没选产线时不筛） */
function choicesFor(b: EditBranch) {
  const lines = linesOf(props.branches, b)
  return props.options.operations.filter(
    (o) => o.status !== 'INACTIVE' && !used.value.has(o.id) && coversLines(o, lines),
  )
}
const noCommon = (b: EditBranch) => noCommonOperations(props.options.operations, linesOf(props.branches, b))
/** 启用的单位，加上已经选了、但现在不是启用状态的 */
const unitChoices = (current: string | null) =>
  props.options.units.filter((u) => u.status === 'ACTIVE' || u.code === current)
const opOf = (id: string) => props.editor.operations.value.get(id)
const opLabel = (id: string | null) => {
  const op = id ? opOf(id) : undefined
  return op ? `${uomName(op.names, op.code)}（${op.code}）` : (id ?? '')
}

function title(b: EditBranch): string {
  if (b.kind === 'NG') return `${t('route.kind.NG')} · ${opLabel(b.targetOperationId)}`
  const next = b.nextKey ? ` → ${t('route.segmentNo', { n: segmentNo(props.branches, b.nextKey) })}` : ` · ${t('route.lane.final')}`
  return `${t('route.segmentNo', { n: segmentNo(props.branches, b.key) })}${next}`
}

function add(branch: EditBranch, operationId: string | null) {
  const op = operationId ? opOf(operationId) : undefined
  if (op) props.editor.insert(branch.key, branch.steps.length, op)
}
</script>

<template>
  <div class="table-view">
    <el-button v-if="!readonly" size="small" type="primary" plain class="add-segment" @click="editor.addSegment()">
      {{ t('route.addSegment') }}
    </el-button>
    <el-card v-for="b in sorted" :key="b.key" shadow="never" class="branch" :data-test="`branch-${b.kind}`">
      <template #header>
        <div class="branch-header">
          <span class="branch-title" :class="`kind-${b.kind}`">{{ title(b) }}</span>
        </div>
      </template>
      <div class="branch-body">
        <div class="branch-fields">
          <BranchFields :branch="b" :branches="branches" :options="options" :editor="editor" :readonly="readonly" />
        </div>
        <div class="steps">
          <el-table :data="b.steps" row-key="operationId" border size="small">
            <el-table-column type="expand" width="36">
              <template #default="{ row }">
                <div class="step-more"><StepFields :step="row" :units="options.units" :readonly="readonly" /></div>
              </template>
            </el-table-column>
            <el-table-column type="index" :label="t('route.field.seq')" width="50" />
            <el-table-column :label="t('route.field.operation')" min-width="200">
              <template #default="{ row }">
                {{ opLabel(row.operationId) }}
                <el-tag v-if="gaps.has(row.operationId)" size="small" type="danger">{{ t('route.node.gap') }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="`${t('route.field.safeTransfer')} (h)`" min-width="140">
              <template #default="{ row }">
                <el-input-number
                  v-model="row.safeTransferHours"
                  class="cell-input"
                  :min="0"
                  :precision="2"
                  :value-on-clear="null"
                  :disabled="readonly"
                  size="small"
                  controls-position="right"
                />
              </template>
            </el-table-column>
            <el-table-column min-width="150">
              <template #header><span class="required-mark">*</span>{{ t('route.field.wipUnit') }}</template>
              <template #default="{ row }">
                <el-select
                  v-model="row.wipUnit"
                  class="cell-input"
                  filterable
                  clearable
                  :value-on-clear="null"
                  :disabled="readonly"
                  size="small"
                  data-test="row-wip-unit"
                >
                  <el-option v-for="u in unitChoices(row.wipUnit)" :key="u.code" :value="u.code" :label="uomLabel(u)" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column :label="`${t('route.field.yield')} (%)`" min-width="130">
              <template #default="{ row }">
                <el-input-number
                  v-model="row.yieldPercent"
                  class="cell-input"
                  :min="0"
                  :max="100"
                  :precision="2"
                  :value-on-clear="null"
                  :disabled="readonly"
                  size="small"
                  controls-position="right"
                />
              </template>
            </el-table-column>
            <el-table-column :label="t('route.field.refeeds')" min-width="130">
              <template #default="{ row }">
                <el-input-number
                  v-model="row.maxRefeeds"
                  class="cell-input"
                  :min="0"
                  :max="99"
                  :precision="0"
                  :value-on-clear="null"
                  :disabled="readonly"
                  size="small"
                  controls-position="right"
                />
                <div v-if="stepError(row)" class="row-error">{{ t(stepError(row)!) }}</div>
              </template>
            </el-table-column>
            <el-table-column v-if="!readonly" :label="t('common.actions')" width="170">
              <template #default="{ row, $index }">
                <el-button link :disabled="$index === 0" @click="editor.move(row.operationId, -1)">↑</el-button>
                <el-button link :disabled="$index === b.steps.length - 1" @click="editor.move(row.operationId, 1)">↓</el-button>
                <el-button
                  v-if="canAddNg(branches, row.operationId, opOf(row.operationId))"
                  link
                  type="warning"
                  @click="editor.addNg(row.operationId)"
                >
                  {{ t('route.addNgShort') }}
                </el-button>
                <el-button link type="danger" @click="editor.remove(row.operationId)">{{ t('common.delete') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-select
            v-if="!readonly"
            :model-value="null"
            filterable
            size="small"
            class="add-step"
            :placeholder="t('route.addStep')"
            :no-data-text="t('route.palette.empty')"
            :data-test="`add-step-${b.kind}`"
            @change="(id: string | null) => add(b, id)"
          >
            <el-option
              v-for="op in choicesFor(b)"
              :key="op.id"
              :value="op.id"
              :label="`${uomName(op.names, op.code)}（${op.code}）`"
            />
          </el-select>
          <div v-if="!readonly && noCommon(b)" class="row-error no-common" data-test="table-no-common">
            {{ t('route.palette.noCommon') }}
          </div>
        </div>
      </div>
    </el-card>
    <el-card shadow="never" class="branch" data-test="limit-card">
      <template #header>
        <span class="branch-title">{{ t('route.limit.title') }}</span>
      </template>
      <TimeLimitTable v-model:limits="limits" :branches="branches" :editor="editor" :readonly="readonly" />
    </el-card>
  </div>
</template>

<style scoped>
.table-view {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.add-segment {
  align-self: flex-start;
}
.branch-header {
  display: flex;
  justify-content: space-between;
}
.branch-title {
  font-weight: 600;
}
.kind-NG {
  color: var(--el-color-warning-dark-2);
}
.branch-body {
  display: grid;
  grid-template-columns: 340px 1fr;
  gap: 16px;
}
.steps {
  min-width: 0;
}
@media (max-width: 1280px) {
  .branch-body {
    grid-template-columns: 1fr;
  }
}
.add-step {
  width: 280px;
  margin-block-start: 8px;
}
.no-common {
  max-width: 640px;
  margin-block-start: 4px;
}
.required-mark {
  margin-inline-end: 4px;
  color: var(--el-color-danger);
}
.step-more {
  max-width: 560px;
  padding: 8px 16px;
}
.row-error {
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 1.4;
}
/* 步骤表里的输入框占满单元格：列宽随表格伸缩，数字框的上下按钮不会被挡住 */
.cell-input {
  width: 100%;
}
</style>
