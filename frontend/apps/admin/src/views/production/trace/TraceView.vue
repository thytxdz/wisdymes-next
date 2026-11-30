<script setup lang="ts">
// 产品全流程追溯（2026-11-29，验证版；页面参照旧系统"产品全流程追溯"）。
// 输入任意条码（电芯、卷芯、极卷、浆料……）或原材料批次号：上面是全部来源和去向排成的工艺流程，
// 点工序看这道工序的在制品，点在制品看明细（人、机、料、测）。每条关系带确定程度：确定 / 可能 / 过渡。
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { traceApi, type Certainty, type TraceResult, type TraceStep, type TraceWip } from '@/api/trace'
import { showError } from '@/utils/feedback'
import TracePassDetail from './TracePassDetail.vue'
import { ElMessage } from 'element-plus'
import { badge, certaintyTag, defaultStep, locateWip, qty, routeRows, wipsOfStep } from './traceModel'

const { t, d, locale } = useI18n()
const route = useRoute()
const router = useRouter()

const code = ref('')
const loading = ref(false)
const result = ref<TraceResult | null>(null)
const notFound = ref('')
const currentStep = ref<TraceStep | null>(null)
const currentWip = ref<TraceWip | null>(null)
const relationFilter = ref('')
const certaintyFilter = ref<Certainty | ''>('')
const wipTable = ref<{ setCurrentRow: (row: TraceWip | null) => void } | null>(null)

const rows = computed(() => routeRows(result.value))
const stepWips = computed(() =>
  wipsOfStep(result.value, currentStep.value?.stepId ?? null, {
    relation: relationFilter.value || undefined,
    certainty: certaintyFilter.value || undefined,
  }),
)
const CERTAINTIES: Certainty[] = ['CONFIRMED', 'POSSIBLE', 'TRANSITION']

function opName(s: { operationCode: string; operationNames: Record<string, string> }) {
  return s.operationNames[locale.value] ?? s.operationNames['zh-CN'] ?? s.operationCode
}

async function search(value?: string) {
  const c = (value ?? code.value).trim()
  if (!c) return
  code.value = c
  loading.value = true
  notFound.value = ''
  currentStep.value = null
  currentWip.value = null
  relationFilter.value = ''
  certaintyFilter.value = ''
  try {
    const r = await traceApi.trace(c)
    result.value = r.found ? r : null
    if (!r.found) notFound.value = t('trace.notFound', { code: c })
    if (route.query.code !== c) router.replace({ query: { code: c } })
    const s = defaultStep(result.value)
    if (s) selectStep(s)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function reset() {
  code.value = ''
  result.value = null
  notFound.value = ''
  currentStep.value = null
  currentWip.value = null
  router.replace({ query: {} })
}

function selectStep(s: TraceStep) {
  currentStep.value = s
  const list = wipsOfStep(result.value, s.stepId)
  currentWip.value = list[0] ?? null
}

/** 投料信息里点前工序的在制品：在当前流程图上定位（选中它的工序和这条过站记录），不重新查询 */
function locate(code: string) {
  const w = locateWip(result.value, code)
  if (!w) {
    ElMessage.info(t('trace.locate.notInScope', { code }))
    return
  }
  const s = result.value?.steps.find((x) => x.stepId === w.stepId)
  if (!s) return
  currentStep.value = s
  relationFilter.value = ''
  certaintyFilter.value = ''
  currentWip.value = w
  wipTable.value?.setCurrentRow(w)
  document.querySelector(`[data-test="node-${s.operationCode}"]`)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
}

function fmt(v: string | null | undefined) {
  return v ? d(new Date(v), 'long') : '-'
}

onMounted(() => {
  const q = route.query.code
  if (typeof q === 'string' && q) search(q)
})
</script>

<template>
  <div class="trace">
    <el-card class="block">
      <div class="search">
        <el-input
          v-model="code"
          clearable
          :placeholder="t('trace.placeholder')"
          data-test="code"
          @keyup.enter="search()"
        />
        <el-button type="primary" :loading="loading" data-test="search" @click="search()">{{ t('trace.search') }}</el-button>
        <el-button @click="reset">{{ t('trace.reset') }}</el-button>
      </div>
      <div v-if="result" class="summary" data-test="summary">
        <span>{{ t('trace.summary.query') }} <b>{{ result.queryCode }}</b></span>
        <el-tag size="small" :type="result.queryKind === 'LOT' ? 'warning' : 'info'">
          {{ result.queryKind === 'LOT' ? t('trace.summary.kindLot') : t('trace.summary.kindUnit') }}
        </el-tag>
        <span v-if="result.productCode">{{ t('trace.summary.product') }}：{{ result.productName }}（{{ result.productCode }}）</span>
        <span>{{ t('trace.summary.units', { n: result.unitCount }) }}</span>
        <span>{{ t('trace.summary.upDown', { up: result.upCount, down: result.downCount }) }}</span>
        <span v-if="result.truncated" class="warn">{{ t('trace.summary.truncated') }}</span>
      </div>
      <div class="legend">
        <span v-for="c in CERTAINTIES" :key="c">
          <el-tag size="small" :type="certaintyTag(c)">{{ t(`trace.certainty.${c}`) }}</el-tag>
          {{ t(`trace.certaintyHint.${c}`) }}
        </span>
      </div>
    </el-card>

    <el-empty v-if="!result" :description="notFound || t('trace.empty')" />

    <template v-else>
      <!-- 原材料批次：上料记录 -->
      <el-card v-if="result.lotUses.length" class="block">
        <template #header>{{ t('trace.lotUses.title') }}</template>
        <el-table :data="result.lotUses" border size="small">
          <el-table-column :label="t('trace.lotUses.point')" prop="pointCode" min-width="130" />
          <el-table-column :label="t('trace.lotUses.equipment')" prop="equipmentCodes" min-width="120" />
          <el-table-column :label="t('trace.lotUses.material')" min-width="180">
            <template #default="{ row }">{{ row.materialCode }} {{ row.materialName }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lotUses.loaded')" width="110" align="right">
            <template #default="{ row }">{{ qty(row.loadedQty) }} {{ row.unit }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lotUses.consumed')" width="110" align="right">
            <template #default="{ row }">{{ qty(row.consumedQty) }} {{ row.unit }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lotUses.loadedAt')" width="170">
            <template #default="{ row }">{{ fmt(row.loadedAt) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lotUses.unloadedAt')" width="170">
            <template #default="{ row }">{{ fmt(row.unloadedAt) }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <!-- 下游影响范围（召回） -->
      <el-card v-if="result.recall" class="block" data-test="recall">
        <template #header>
          {{ t('trace.recall.title') }}
          <span class="sub">{{ t('trace.recall.hint') }}</span>
        </template>
        <div class="tiles">
          <div v-for="c in CERTAINTIES" :key="c" class="tile">
            <el-tag size="small" :type="certaintyTag(c)">{{ t(`trace.certainty.${c}`) }}</el-tag>
            <div class="num">{{ result.recall[c === 'CONFIRMED' ? 'confirmed' : c === 'POSSIBLE' ? 'possible' : 'transition'] }}</div>
          </div>
          <div class="tile">
            <span class="sub">{{ t('trace.recall.inProcess') }}</span>
            <div class="num">{{ result.recall.inProcess }}</div>
          </div>
          <div class="tile">
            <span class="sub">{{ t('trace.recall.finished') }}</span>
            <div class="num">{{ result.recall.finished }}</div>
          </div>
          <div class="tile">
            <span class="sub">{{ t('trace.recall.scrapped') }}</span>
            <div class="num">{{ result.recall.scrapped }}</div>
          </div>
        </div>
        <div class="byop">
          <span class="sub">{{ t('trace.recall.byOperation') }}：</span>
          <el-tag v-for="(n, op) in result.recall.byOperation" :key="op" size="small" effect="plain" class="tag">{{ op }} × {{ n }}</el-tag>
        </div>
      </el-card>

      <!-- 生产工艺流程 -->
      <el-card class="block">
        <template #header>
          {{ t('trace.flow.title') }}
          <span class="sub">{{ t('trace.flow.hint') }}</span>
          <span class="flow-legend">
            <span><i class="dot query" />{{ t('trace.flow.query') }}</span>
            <span><i class="dot done" />{{ t('trace.flow.done') }}</span>
            <span><i class="dot pending" />{{ t('trace.flow.pending') }}</span>
            <span><i class="dot marking" />{{ t('trace.flow.marking') }}</span>
          </span>
        </template>
        <div v-for="(r, ri) in rows" :key="r.workOrderId" class="route">
          <div class="route-name">
            <span class="idx">{{ ri + 1 }}</span>{{ r.workOrderCode }}
            <span class="sub">{{ r.materialName }} {{ r.materialCode }}</span>
          </div>
          <div class="nodes">
            <template v-for="(s, i) in r.steps" :key="s.stepId">
              <el-popover placement="top" trigger="hover" :width="260" :show-after="250">
                <template #reference>
                  <div
                    class="node"
                    :class="[s.status, { marking: s.marking, active: currentStep?.stepId === s.stepId }]"
                    :data-test="`node-${s.operationCode}`"
                    @click="selectStep(s)"
                  >
                    <span class="badge" :class="{ zero: !s.wipCount }">{{ badge(s) }}</span>
                    <div class="node-name">{{ opName(s) }}</div>
                    <div class="node-code">{{ s.operationCode }}</div>
                  </div>
                </template>
                <div class="tip">
                  <div class="tip-name">{{ opName(s) }} <span class="sub">{{ s.operationCode }}</span></div>
                  <div>{{ t('trace.flow.wipCount') }}：{{ s.wipCount }}</div>
                  <div>{{ t('trace.flow.ok') }}：{{ s.okCount }} · {{ t('trace.flow.ng') }}：<b :class="{ red: s.ngCount }">{{ s.ngCount }}</b></div>
                  <div>{{ t('trace.flow.lines') }}：{{ s.lineNames.join('、') || '-' }}</div>
                </div>
              </el-popover>
              <span v-if="i < r.steps.length - 1" class="arrow">→</span>
            </template>
          </div>
          <div v-if="ri < rows.length - 1" class="next">↓ {{ t('trace.flow.nextSegment') }}</div>
        </div>
      </el-card>

      <!-- 在制品列表 + 明细 -->
      <div class="bottom">
        <el-card class="left">
          <template #header>
            {{ t('trace.wips.title') }}（{{ stepWips.length }}）
            <span v-if="currentStep" class="sub">{{ opName(currentStep) }}</span>
          </template>
          <div class="filters">
            <el-select v-model="relationFilter" size="small" :placeholder="t('trace.info.relation')" clearable>
              <el-option v-for="r in ['self', 'up', 'down']" :key="r" :value="r" :label="t(`trace.relation.${r}`)" />
            </el-select>
            <el-select v-model="certaintyFilter" size="small" :placeholder="t('trace.info.certainty')" clearable>
              <el-option v-for="c in CERTAINTIES" :key="c" :value="c" :label="t(`trace.certainty.${c}`)" />
            </el-select>
          </div>
          <el-table
            ref="wipTable"
            :data="stepWips"
            size="small"
            height="520"
            highlight-current-row
            row-key="passId"
            :empty-text="t('trace.wips.empty')"
            data-test="wips"
            @current-change="(w: TraceWip | null) => w && (currentWip = w)"
          >
            <el-table-column :label="t('trace.wips.code')" min-width="150">
              <template #default="{ row }">
                <span :class="{ self: row.relation === 'self' }">{{ row.code }}</span>
                <span v-if="row.marking" class="mk">M</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('trace.info.certainty')" width="70">
              <template #default="{ row }">
                <el-tag size="small" :type="certaintyTag(row.certainty)">{{ t(`trace.certainty.${row.certainty}`) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('trace.wips.result')" width="56">
              <template #default="{ row }">
                <span :class="row.result === 'NG' ? 'red' : ''">{{ row.result ?? '-' }}</span>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
        <el-card class="right">
          <TracePassDetail :wip="currentWip" @locate="locate" />
        </el-card>
      </div>
    </template>
  </div>
</template>

<style scoped>
.block {
  margin-bottom: 12px;
}
.search {
  display: flex;
  gap: 8px;
}
.summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
  margin-top: 10px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.summary b {
  color: var(--el-text-color-primary);
}
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.warn,
.red {
  color: var(--el-color-danger);
}
.sub {
  margin-left: 8px;
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
.tiles {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
}
.tile {
  background: var(--el-fill-color-light);
  border-radius: 8px;
  padding: 8px 12px;
}
.tile .sub {
  margin-left: 0;
}
.num {
  font-size: 22px;
  font-weight: 500;
  margin-top: 4px;
}
.byop {
  margin-top: 10px;
}
.tag {
  margin: 0 6px 4px 0;
}
.flow-legend {
  float: right;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.flow-legend > span {
  margin-left: 12px;
}
.dot {
  display: inline-block;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  margin-right: 4px;
}
.dot.query {
  background: var(--el-color-warning);
}
.dot.done {
  background: var(--el-color-primary);
}
.dot.pending {
  background: var(--el-text-color-placeholder);
}
.dot.marking {
  border: 2px solid var(--el-color-danger);
  width: 6px;
  height: 6px;
}
.route {
  margin-bottom: 8px;
}
.route-name {
  font-weight: 500;
  margin-bottom: 8px;
}
.idx {
  display: inline-block;
  width: 18px;
  height: 18px;
  line-height: 18px;
  border-radius: 50%;
  background: var(--el-color-primary);
  color: #fff;
  text-align: center;
  font-size: 11px;
  margin-right: 6px;
}
.nodes {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  row-gap: 18px;
  padding: 14px 12px 6px;
  border: 1px dashed var(--el-border-color);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.node {
  position: relative;
  width: 108px;
  height: 48px;
  box-sizing: border-box;
  padding: 6px 4px 0;
  border: 1px solid var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  border-radius: 6px;
  text-align: center;
  cursor: pointer;
}
.node.query {
  border-color: var(--el-color-warning-light-3);
  background: var(--el-color-warning-light-9);
}
.node.pending {
  border-color: var(--el-border-color);
  background: var(--el-fill-color);
}
.node.marking {
  box-shadow: 0 0 0 2px #fff, 0 0 0 3.5px var(--el-color-danger);
}
.node.active {
  border-width: 2px;
  border-color: var(--el-color-primary);
}
.node-name {
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.node.query .node-name {
  color: var(--el-color-warning-dark-2);
}
.node-code {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.badge {
  position: absolute;
  top: -10px;
  right: -8px;
  max-width: 90px;
  padding: 0 6px;
  border-radius: 9px;
  background: var(--el-color-primary);
  color: #fff;
  font-size: 11px;
  line-height: 17px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.node.query .badge {
  background: var(--el-color-warning);
}
.badge.zero {
  background: var(--el-text-color-placeholder);
}
.arrow {
  width: 22px;
  text-align: center;
  color: var(--el-text-color-placeholder);
}
.next {
  padding: 6px 0 0 24px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tip-name {
  font-weight: 500;
  margin-bottom: 6px;
}
.bottom {
  display: flex;
  gap: 12px;
  align-items: stretch;
}
.left {
  width: 380px;
  flex: none;
}
.right {
  flex: 1;
  min-width: 0;
}
.filters {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
}
.self {
  color: var(--el-color-warning-dark-2);
  font-weight: 500;
}
.mk {
  margin-left: 4px;
  padding: 0 3px;
  border-radius: 3px;
  background: var(--el-color-danger);
  color: #fff;
  font-size: 10px;
}
</style>
