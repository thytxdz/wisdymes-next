<script setup lang="ts">
// 流程图视图（2026-11-20 决策：受约束的流程图，同日改为"分段正向搭建"）。左边工序面板，中间画布，右边属性。
// 搭建顺序：新建一段 → 在泳道头上选产线 → 点左边的工序加到这一段末尾 → "下一段"接新段或合并到别的段。
// - 工序面板按当前段的产线筛选（只列这些产线上有工位的工序），可以切换成显示全部；
// - 拖工序到某个步骤上 = 插在它后面；拖到泳道或虚线框 = 加到那一段末尾；
// - 节点位置由结构自动排版（routeLayout），不能手动拖位置、不能随手连线，所以画不出不合法的结构；
// - 有判定参数的步骤（例如 OCV）在右边可以"加 NG 分支"；
// - 右边属性：选中步骤只显示步骤的属性，点泳道（段）才显示段的属性；
// - 跨工序时间限制在工具栏的"时间限制"弹窗里维护。
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import '@vue-flow/controls/dist/style.css'
import { Background } from '@vue-flow/background'
import { Controls } from '@vue-flow/controls'
import { VueFlow, useVueFlow, type NodeMouseEvent } from '@vue-flow/core'
import { ElMessage } from 'element-plus'
import { computed, nextTick, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { FormOptions, OperationChoice } from '@/api/route'
import { uomName } from '@/api/uom'
import { dictKey } from '@/stores/dict'
import BranchFields from './BranchFields.vue'
import LaneNode from './LaneNode.vue'
import PlaceholderNode from './PlaceholderNode.vue'
import { ROUTE_CONTEXT } from './routeContext'
import { layout } from './routeLayout'
import type { RouteEditor } from './routeEditor'
import {
  type EditBranch,
  type EditLimit,
  canAddNg,
  coversLines,
  noCommonOperations,
  linesOf,
  locate,
  segmentNo,
  usedOperations,
} from './routeModel'
import StepFields from './StepFields.vue'
import StepNode from './StepNode.vue'
import TerminalNode from './TerminalNode.vue'
import TimeLimitTable from './TimeLimitTable.vue'

const props = defineProps<{
  branches: EditBranch[]
  options: FormOptions
  editor: RouteEditor
  readonly: boolean
  /** 在所属段的产线上没有工位的工序 */
  gaps: Set<string>
  productName: string
}>()
const limits = defineModel<EditLimit[]>('limits', { required: true })
const limitsVisible = ref(false)
const { t } = useI18n()
const flowId = `route-${Math.random().toString(36).slice(2)}`
const { fitView } = useVueFlow(flowId)

provide(ROUTE_CONTEXT, {
  branches: computed(() => props.branches),
  options: computed(() => props.options),
  editor: props.editor,
  readonly: computed(() => props.readonly),
})

// ---------- 工序面板：按当前段的产线筛选，点一下加到当前段 ----------

const keyword = ref('')
const onlyLines = ref(true)
const used = computed(() => usedOperations(props.branches))
const active = computed(() => props.editor.active.value)
const activeLines = computed(() => (active.value ? linesOf(props.branches, active.value) : []))
const activeTitle = computed(() => {
  const b = active.value
  if (!b) return ''
  if (b.kind === 'NG') return `${t('route.kind.NG')} · ${opName(props.editor.operations.value.get(b.targetOperationId ?? ''))}`
  const lines = b.lineIds
    .map((id) => props.options.lines.find((l) => String(l.id) === id))
    .map((l) => l?.name ?? l?.code)
    .filter(Boolean)
  return `${t('route.segmentNo', { n: segmentNo(props.branches, b.key) })}${lines.length ? `（${lines.join('、')}）` : ''}`
})
const palette = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  const filterLines = onlyLines.value && activeLines.value.length > 0
  return props.options.operations.filter(
    (o) =>
      o.status !== 'INACTIVE' &&
      (!filterLines || coversLines(o, activeLines.value)) &&
      (!k || o.code.toLowerCase().includes(k) || Object.values(o.names).some((n) => n.toLowerCase().includes(k))),
  )
})
/** 当前段的几条产线没有共同的工序（按交集筛选后一定是空的） */
const noCommon = computed(() => onlyLines.value && noCommonOperations(props.options.operations, activeLines.value))
const opName = (o: OperationChoice | undefined) => (o ? uomName(o.names, o.code) : '')

function pick(op: OperationChoice) {
  if (props.readonly || used.value.has(op.id)) return
  props.editor.append(op)
}

// ---------- 画布 ----------

const productName = (id: string | null) => {
  const p = id ? props.options.products.find((x) => x.id === id) : undefined
  return p ? (p.name ?? p.code) : ''
}
const graph = computed(() =>
  layout(props.branches, props.editor.operations.value, props.gaps, productName, {
    ok: 'OK',
    ng: 'NG',
    loops: (n) => t('route.edge.loops', { n }),
    transfer: (h) => `≤${h}h`,
    product: props.productName || t('route.node.output'),
    hold: t('route.node.hold'),
  }),
)
// 选中的步骤高亮（泳道的高亮在 LaneNode 里按当前段算）
const nodes = computed(() =>
  graph.value.nodes.map((n) => ({
    ...n,
    selected: props.editor.selection.value?.type === 'step' && props.editor.selection.value.operationId === n.id,
  })),
)

// 节点数变了（加了、删了步骤或段）就重新适应画布
watch(
  () => graph.value.nodes.length,
  async () => {
    await nextTick()
    fitView({ padding: 0.15, maxZoom: 1 })
  },
)

const branchKeyOf = (node: { data?: unknown }) => (node.data as { branchKey: string }).branchKey

function onNodeClick({ node }: NodeMouseEvent) {
  if (node.type === 'step') props.editor.selection.value = { type: 'step', operationId: node.id }
  else if (node.type === 'placeholder' || node.type === 'lane') {
    props.editor.selection.value = { type: 'branch', key: branchKeyOf(node) }
  }
}

function onDragStart(event: DragEvent, op: OperationChoice) {
  event.dataTransfer?.setData('text/x-operation', op.id)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'copy'
}

function onDrop(event: DragEvent) {
  const id = event.dataTransfer?.getData('text/x-operation')
  const op = id ? props.editor.operations.value.get(id) : undefined
  if (!op || props.readonly) return
  const target = (event.target as HTMLElement | null)?.closest<HTMLElement>('.vue-flow__node')
  const nodeId = target?.dataset.id
  const node = nodeId ? graph.value.nodes.find((n) => n.id === nodeId) : undefined
  if (node?.type === 'step') props.editor.insertAfter(node.id, op)
  else if (node?.type === 'placeholder' || node?.type === 'lane') {
    const branch = props.editor.branchOf(branchKeyOf(node))
    if (branch) props.editor.insert(branch.key, branch.steps.length, op)
  } else ElMessage.info(t('route.dropHint'))
}

// ---------- 右边属性 ----------

const selectedStep = computed(() => {
  const s = props.editor.selection.value
  if (s?.type !== 'step') return null
  const at = locate(props.branches, s.operationId)
  return at ? { ...at, step: at.branch.steps[at.index]!, op: props.editor.operations.value.get(s.operationId) } : null
})
/** 只有点了泳道（段或 NG 分支）才显示段的属性；选中步骤时不显示 */
const selectedBranch = computed(() => {
  const s = props.editor.selection.value
  return s?.type === 'branch' ? (props.editor.branchOf(s.key) ?? null) : null
})
/** 和选中步骤有关的时间限制（它是起始或结束工序） */
const stepLimits = computed(() => {
  const id = selectedStep.value?.step.operationId
  return id ? limits.value.filter((l) => l.fromOperationId === id || l.toOperationId === id) : []
})
const opShort = (id: string | null) => {
  const op = id ? props.editor.operations.value.get(id) : undefined
  return op ? uomName(op.names, op.code) : (id ?? '')
}
const limitText = (l: EditLimit) =>
  [l.minHours !== null ? `${t('route.limit.min')} ${l.minHours}h` : '', l.maxHours !== null ? `${t('route.limit.max')} ${l.maxHours}h` : '']
    .filter(Boolean)
    .join(' / ')
const branchTitle = (b: EditBranch) =>
  b.kind === 'SEGMENT' ? t('route.segmentNo', { n: segmentNo(props.branches, b.key) }) : t('route.kind.NG')
const ngOf = (operationId: string) =>
  props.branches.find((b) => b.kind === 'NG' && b.targetOperationId === operationId)
</script>

<template>
  <div class="graph">
    <aside v-if="!readonly" class="palette">
      <div class="palette-target">
        <span class="muted small">{{ t('route.palette.addTo') }}</span>
        <span class="palette-target-name" data-test="palette-target">{{ activeTitle }}</span>
      </div>
      <el-input v-model="keyword" size="small" clearable :placeholder="t('route.paletteSearch')" />
      <el-checkbox v-model="onlyLines" size="small" :disabled="activeLines.length === 0" data-test="only-lines">
        {{ t('route.palette.onlyLines') }}
      </el-checkbox>
      <div v-if="activeLines.length === 0" class="palette-warn">{{ t('route.palette.noLines') }}</div>
      <div class="palette-hint">{{ t('route.paletteHint') }}</div>
      <div class="palette-list">
        <div
          v-for="o in palette"
          :key="o.id"
          class="palette-item"
          :class="[`pol-${o.polarity}`, { used: used.has(o.id) }]"
          :draggable="!used.has(o.id)"
          :data-test="`palette-${o.code}`"
          @click="pick(o)"
          @dragstart="onDragStart($event, o)"
        >
          <span class="palette-name">{{ opName(o) }}</span>
          <span class="palette-code">{{ o.code }}</span>
        </div>
        <div v-if="noCommon" class="palette-warn" data-test="no-common">{{ t('route.palette.noCommon') }}</div>
        <div v-else-if="palette.length === 0" class="muted small">{{ t('route.palette.empty') }}</div>
      </div>
    </aside>

    <div class="canvas" @dragover.prevent @drop.prevent="onDrop">
      <div class="canvas-toolbar">
        <el-button v-if="!readonly" size="small" type="primary" plain data-test="add-segment" @click="editor.addSegment()">
          {{ t('route.addSegment') }}
        </el-button>
        <el-button size="small" data-test="open-limits" @click="limitsVisible = true">
          {{ t('route.limit.button', { n: limits.length }) }}
        </el-button>
        <span class="legend">
          <i class="dot pol-CATHODE" />{{ t(dictKey('masterdata.polarity', 'CATHODE')) }}
          <i class="dot pol-ANODE" />{{ t(dictKey('masterdata.polarity', 'ANODE')) }}
          <i class="dot pol-NONE" />{{ t(dictKey('masterdata.polarity', 'NONE')) }}
          <i class="line ok" />OK <i class="line ng" />NG <i class="line back" />{{ t('route.legendBack') }}
        </span>
      </div>
      <VueFlow
        :id="flowId"
        :nodes="nodes"
        :edges="graph.edges"
        :nodes-draggable="false"
        :nodes-connectable="false"
        :edges-updatable="false"
        :min-zoom="0.2"
        :max-zoom="2"
        class="flow"
        @nodes-initialized="fitView({ padding: 0.15, maxZoom: 1 })"
        @node-click="onNodeClick"
        @pane-click="editor.selection.value = null"
      >
        <template #node-lane="p"><LaneNode :data="p.data" /></template>
        <template #node-step="p"><StepNode :data="p.data" :selected="p.selected" /></template>
        <template #node-placeholder="p"><PlaceholderNode :data="p.data" /></template>
        <template #node-terminal="p"><TerminalNode :data="p.data" /></template>
        <Background :gap="20" />
        <Controls :show-interactive="false" />
      </VueFlow>
    </div>

    <aside class="inspector">
      <template v-if="selectedStep">
        <div class="inspector-title">
          {{ opName(selectedStep.op) }} <span class="muted">{{ selectedStep.op?.code }}</span>
        </div>
        <div class="muted small">{{ branchTitle(selectedStep.branch) }} · {{ t('route.seq', { n: selectedStep.index + 1 }) }}</div>
        <div v-if="!readonly" class="actions">
          <el-button size="small" :disabled="selectedStep.index === 0" @click="editor.move(selectedStep.step.operationId, -1)">
            {{ t('route.moveLeft') }}
          </el-button>
          <el-button
            size="small"
            :disabled="selectedStep.index === selectedStep.branch.steps.length - 1"
            @click="editor.move(selectedStep.step.operationId, 1)"
          >
            {{ t('route.moveRight') }}
          </el-button>
          <el-button
            v-if="canAddNg(branches, selectedStep.step.operationId, selectedStep.op)"
            size="small"
            type="warning"
            plain
            data-test="add-ng"
            @click="editor.addNg(selectedStep.step.operationId)"
          >
            {{ t('route.addNg') }}
          </el-button>
          <el-button
            v-if="ngOf(selectedStep.step.operationId)"
            size="small"
            @click="editor.selection.value = { type: 'branch', key: ngOf(selectedStep.step.operationId)!.key }"
          >
            {{ t('route.openNg') }}
          </el-button>
          <el-button size="small" type="danger" plain data-test="remove-step" @click="editor.remove(selectedStep.step.operationId)">
            {{ t('route.removeStep') }}
          </el-button>
        </div>
        <div v-if="!readonly" class="muted small">{{ t('route.insertAfterHint') }}</div>
        <StepFields
          :step="selectedStep.step"
          :units="options.units"
          :readonly="readonly"
        />
        <div v-if="stepLimits.length > 0" class="step-limits" data-test="step-limits">
          <div class="muted small">{{ t('route.limit.stepTitle') }}</div>
          <el-link v-for="l in stepLimits" :key="l.key" type="primary" :underline="false" @click="limitsVisible = true">
            {{ opShort(l.fromOperationId) }} → {{ opShort(l.toOperationId) }}：{{ limitText(l) }}
          </el-link>
        </div>
      </template>
      <template v-if="selectedBranch">
        <div class="inspector-title">{{ branchTitle(selectedBranch) }}</div>
        <BranchFields
          :branch="selectedBranch"
          :branches="branches"
          :options="options"
          :editor="editor"
          :readonly="readonly"
        />
      </template>
      <div v-if="!selectedStep && !selectedBranch" class="muted small empty-hint">{{ t('route.inspectorHint') }}</div>
    </aside>
    <el-dialog v-model="limitsVisible" :title="t('route.limit.title')" width="960px" append-to-body>
      <TimeLimitTable v-model:limits="limits" :branches="branches" :editor="editor" :readonly="readonly" />
    </el-dialog>
  </div>
</template>

<style scoped>
.step-limits {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  margin-block-start: 4px;
}
.graph {
  display: grid;
  grid-template-columns: 220px 1fr 300px;
  gap: 12px;
  height: calc(100vh - 250px);
  min-height: 560px;
}
.graph:has(> .canvas:first-child) {
  grid-template-columns: 1fr 300px;
}
/* 窄屏：属性面板放到画布下面 */
@media (max-width: 1280px) {
  .graph {
    grid-template-columns: 190px 1fr;
    grid-template-rows: minmax(520px, 1fr) auto;
    height: auto;
  }
  .graph:has(> .canvas:first-child) {
    grid-template-columns: 1fr;
  }
  .inspector {
    grid-column: 1 / -1;
  }
}
.palette,
.inspector {
  display: flex;
  flex-direction: column;
  gap: 6px;
  overflow: auto;
  padding: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.palette-target {
  display: flex;
  flex-direction: column;
  padding: 6px 8px;
  border-radius: 4px;
  background: var(--el-color-primary-light-9);
}
.palette-target-name {
  color: var(--el-color-primary);
  font-weight: 600;
}
.palette-warn {
  color: var(--el-color-danger);
  font-size: 12px;
}
.palette-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.palette-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  overflow: auto;
}
.palette-item {
  display: flex;
  flex-direction: column;
  padding: 4px 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-inline-start: 3px solid var(--pol);
  border-radius: 4px;
  cursor: pointer;
  font-size: 12px;
}
.palette-item:hover:not(.used) {
  border-color: var(--el-color-primary-light-5);
  border-inline-start-color: var(--pol);
  background: var(--el-fill-color-light);
}
.palette-item.used {
  opacity: 0.45;
  cursor: not-allowed;
}
.palette-code {
  color: var(--el-text-color-secondary);
}
.pol-CATHODE {
  --pol: #d9534f;
}
.pol-ANODE {
  --pol: #3a7bd5;
}
.pol-NONE {
  --pol: #6b7d8f;
}
.canvas {
  display: flex;
  flex-direction: column;
  min-width: 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.canvas-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding: 6px 10px;
  border-block-end: 1px solid var(--el-border-color-lighter);
}
.legend {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-inline-start: 8px;
  border-radius: 2px;
  background: var(--pol);
}
.line {
  display: inline-block;
  width: 18px;
  margin-inline-start: 8px;
  border-block-start: 2px solid #8a96a3;
}
.line.ok {
  border-color: var(--el-color-success);
}
.line.ng {
  border-color: var(--el-color-danger);
}
.line.back {
  border-block-start-style: dashed;
  border-color: var(--el-color-danger);
}
.flow {
  flex: 1;
}
.inspector-title {
  font-weight: 600;
}
.muted {
  color: var(--el-text-color-secondary);
  font-weight: normal;
}
.small {
  font-size: 12px;
}
.actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 4px 0;
}
.actions :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.empty-hint {
  line-height: 1.8;
  white-space: pre-line;
}
</style>

<style>
/* 连接点只用来挂连线，不让用户手动连线，所以不显示 */
.flow .vue-flow__handle {
  opacity: 0;
  pointer-events: none;
}
/* 泳道在步骤下面，不显示 Vue Flow 默认的节点边框 */
.flow .vue-flow__node-lane {
  padding: 0;
  border: none;
  background: transparent;
}
/* 连线颜色：OK 绿、NG 红、回流红色虚线、合并蓝色 */
.route-edge-ok .vue-flow__edge-path {
  stroke: var(--el-color-success);
}
.route-edge-feed .vue-flow__edge-path {
  stroke: var(--el-color-primary);
}
.route-edge-ng .vue-flow__edge-path,
.route-edge-back .vue-flow__edge-path {
  stroke: var(--el-color-danger);
}
.route-edge-back .vue-flow__edge-path {
  stroke-dasharray: 6 4;
}
</style>
