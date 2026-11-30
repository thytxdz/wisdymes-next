<script setup lang="ts">
// 一条过站记录的明细（2026-11-29）：人机料法环测都齐——
// 生产信息（人、机）、投料信息（料）、产品特性和过程特性（测、机，按工序参数的定义分类）、环境数据（环）、
// 过程检验、缺陷标记、Marking 记录（质量冻结单）、工艺快照（法）。
// 投料信息里：前工序的在制品、半成品不再下探，只在当前流程图上定位；原材料打开批次履历弹窗。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { holdApi, type Hold } from '@/api/quality'
import { traceApi, type PassDetail, type TraceChar, type TraceInput, type TraceWip } from '@/api/trace'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import MaterialLotDialog from './MaterialLotDialog.vue'
import { certaintyTag, qty } from './traceModel'

const props = defineProps<{ wip: TraceWip | null }>()
const emit = defineEmits<{ locate: [code: string] }>()
const { t, d, locale } = useI18n()
const session = useSessionStore()
const canHold = session.can('quality.hold.read')

const active = ref('info')
const loading = ref(false)
const detail = ref<PassDetail | null>(null)
const holds = ref<Hold[]>([])
const onlyNg = ref(false)
const lotDialog = ref(false)
const lotId = ref<string | null>(null)

watch(
  () => props.wip?.passId,
  async () => {
    detail.value = null
    holds.value = []
    const w = props.wip
    if (!w) return
    loading.value = true
    try {
      const r = await traceApi.pass(w.passId, w.inTime)
      if (props.wip?.passId !== w.passId) return
      detail.value = r
      if (canHold) holds.value = await loadHolds(w.code, r.batchCode)
    } catch (error) {
      showError(error)
    } finally {
      loading.value = false
    }
  },
  { immediate: true },
)

/** 圈定了这个在制品或它所在批次的冻结单（按条码、批次号各查一次，去重） */
async function loadHolds(code: string, batchCode: string | null): Promise<Hold[]> {
  const keys = [code, ...(batchCode ? [batchCode] : [])]
  const pages = await Promise.all(keys.map((k) => holdApi.search({ keyword: k, page: 1, size: 50 })))
  const map = new Map<string, Hold>()
  pages.forEach((p) => p.items.forEach((h) => map.set(h.id, h)))
  return [...map.values()]
}

const productChars = computed(() =>
  (detail.value?.productChars ?? []).filter((c) => !onlyNg.value || c.judge === 'NG'),
)
const ngCount = computed(() => (detail.value?.productChars ?? []).filter((c) => c.judge === 'NG').length)

function openInput(row: TraceInput) {
  if (row.kind === 'MATERIAL') {
    lotId.value = row.lotId
    lotDialog.value = true
  } else {
    emit('locate', row.code)
  }
}

function charName(c: TraceChar) {
  return c.names[locale.value] ?? c.names['zh-CN'] ?? c.code
}

function fmt(v: string | null | undefined) {
  return v ? d(new Date(v), 'long') : '-'
}

function range(lo: number | null | undefined, hi: number | null | undefined) {
  if (lo == null && hi == null) return '-'
  return `${lo == null ? '' : qty(lo)} ~ ${hi == null ? '' : qty(hi)}`
}
</script>

<template>
  <div v-loading="loading" class="detail">
    <el-empty v-if="!wip" :description="t('trace.info.pick')" />
    <el-tabs v-else v-model="active">
      <!-- 生产信息（人、机） -->
      <el-tab-pane :label="t('trace.tabs.info')" name="info">
        <el-descriptions :column="2" border size="small" label-width="110">
          <el-descriptions-item :label="t('trace.info.code')">
            <b>{{ wip.code }}</b>
          </el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.relation')">
            {{ t(`trace.relation.${wip.relation}`) }}
            <el-tag size="small" :type="certaintyTag(wip.certainty)" class="ml">{{ t(`trace.certainty.${wip.certainty}`) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.operation')">{{ wip.operationCode }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.equipment')">{{ wip.equipmentCode ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.inTime')">{{ fmt(wip.inTime) }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.outTime')">{{ fmt(wip.outTime) }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.result')">
            <span :class="{ red: wip.result === 'NG' }">{{ wip.result ?? '-' }}</span>
            <span v-if="wip.ngCode" class="ml">{{ t('trace.info.ngCode') }} {{ wip.ngCode }}</span>
          </el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.outQty')">{{ qty(wip.outQty) }} {{ wip.uom ?? '' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.wips.state')">
            {{ wip.unitState ? t(`trace.state.${wip.unitState}`) : '-' }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.line')">{{ detail?.lineName ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.workOrder')">{{ detail?.workOrderCode ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.batch')">{{ detail?.batchCode ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.productionDay')">{{ detail?.productionDay ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.shift')">{{ detail?.shiftCode ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.info.operator')">{{ detail?.operatorName ?? '-' }}</el-descriptions-item>
        </el-descriptions>
      </el-tab-pane>

      <!-- 投料信息（料）：投入 + 产出去向 -->
      <el-tab-pane :label="t('trace.tabs.inputs') + (detail ? ` (${detail.inputs.length})` : '')" name="inputs">
        <el-table :data="detail?.inputs ?? []" border size="small" :empty-text="t('trace.inputs.empty')" data-test="inputs">
          <el-table-column :label="t('trace.inputs.kind')" width="80">
            <template #default="{ row }">{{ t(`trace.inputs.${row.kind}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.inputs.code')" min-width="150">
            <template #default="{ row }">
              <el-link
                type="primary"
                underline="never"
                :title="row.kind === 'MATERIAL' ? t('trace.locate.lotHint') : t('trace.locate.hint')"
                :data-test="`input-${row.code}`"
                @click="openInput(row)"
              >{{ row.code }}</el-link>
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.inputs.material')" min-width="170">
            <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.inputs.relation')" width="70">
            <template #default="{ row }">{{ row.relation ? t(`trace.inputs.relations.${row.relation}`) : '-' }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.info.certainty')" width="76">
            <template #default="{ row }">
              <el-tag size="small" :type="certaintyTag(row.certainty)">{{ t(`trace.certainty.${row.certainty}`) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.inputs.qty')" width="90" align="right">
            <template #default="{ row }">{{ row.qty === null ? '-' : `${qty(row.qty)} ${row.uom ?? ''}` }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.inputs.source')" width="90" prop="sourceOperation" />
          <el-table-column :label="t('trace.inputs.point')" width="120" prop="pointCode" />
          <el-table-column :label="t('trace.inputs.window')" min-width="230">
            <template #default="{ row }">
              <template v-if="row.kind === 'MATERIAL'">{{ fmt(row.from) }} ~ {{ fmt(row.to) }}</template>
            </template>
          </el-table-column>
        </el-table>
        <h4>{{ t('trace.outputs.title') }}</h4>
        <el-table :data="detail?.outputs ?? []" border size="small" :empty-text="t('trace.outputs.empty')">
          <el-table-column :label="t('trace.outputs.code')" min-width="160">
            <template #default="{ row }">
              <el-link type="primary" underline="never" :title="t('trace.locate.hint')" @click="emit('locate', row.code)">{{ row.code }}</el-link>
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.inputs.relation')" width="90">
            <template #default="{ row }">{{ t(`trace.inputs.relations.${row.relation}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.info.certainty')" width="80">
            <template #default="{ row }">
              <el-tag size="small" :type="certaintyTag(row.certainty)">{{ t(`trace.certainty.${row.certainty}`) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.outputs.operation')" width="110" prop="operationCode" />
          <el-table-column :label="t('trace.outputs.at')" width="170">
            <template #default="{ row }">{{ fmt(row.at) }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 产品特性（测） -->
      <el-tab-pane name="product">
        <template #label>
          {{ t('trace.tabs.product') }}<span v-if="ngCount" class="badge-ng">{{ ngCount }}</span>
        </template>
        <div class="bar">
          <span class="sub">{{ t('trace.chars.productHint') }}</span>
          <el-checkbox v-model="onlyNg">{{ t('trace.chars.onlyNg') }}</el-checkbox>
        </div>
        <el-table
          :data="productChars"
          border
          size="small"
          max-height="480"
          :empty-text="t('trace.chars.empty')"
          :row-class-name="({ row }: { row: TraceChar }) => (row.judge === 'NG' ? 'row-ng' : '')"
          data-test="product-chars"
        >
          <el-table-column :label="t('trace.chars.code')" prop="code" width="80" />
          <el-table-column :label="t('trace.chars.name')" min-width="200">
            <template #default="{ row }">
              {{ charName(row) }}
              <el-tag v-if="row.special" size="small" type="danger" effect="plain" class="ml">☆</el-tag>
              <span v-if="!row.defined" class="sub">{{ t('trace.chars.undefined') }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.chars.value')" width="110" align="right">
            <template #default="{ row }"><b :class="{ red: row.judge === 'NG' }">{{ row.value ?? '-' }}</b></template>
          </el-table-column>
          <el-table-column :label="t('trace.chars.unit')" prop="unit" width="70" />
          <el-table-column :label="t('trace.chars.lower')" width="90" align="right">
            <template #default="{ row }">{{ row.lower == null ? '' : qty(row.lower) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.chars.upper')" width="90" align="right">
            <template #default="{ row }">{{ row.upper == null ? '' : qty(row.upper) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.chars.judge')" width="70" align="center">
            <template #default="{ row }">
              <span v-if="row.judge" :class="row.judge === 'NG' ? 'red' : 'green'">{{ row.judge }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 过程特性（机） -->
      <el-tab-pane :label="t('trace.tabs.process')" name="process">
        <p class="sub">{{ t('trace.chars.processHint') }}</p>
        <el-table :data="detail?.processChars ?? []" border size="small" :empty-text="t('trace.chars.empty')">
          <el-table-column :label="t('trace.chars.code')" prop="code" width="80" />
          <el-table-column :label="t('trace.chars.name')" min-width="200">
            <template #default="{ row }">{{ charName(row) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.chars.value')" width="120" align="right">
            <template #default="{ row }"><b>{{ row.value ?? '-' }}</b></template>
          </el-table-column>
          <el-table-column :label="t('trace.chars.unit')" prop="unit" width="80" />
        </el-table>
        <el-alert
          v-if="detail?.sampled.length"
          type="info"
          :closable="false"
          :title="t('trace.chars.sampled', { n: detail.sampled.length })"
          class="gap"
        />
        <el-collapse v-if="detail?.sampled.length">
          <el-collapse-item :title="t('trace.chars.sampledList')">
            <el-tag v-for="c in detail.sampled" :key="c.code" size="small" effect="plain" class="tag">
              {{ c.code }} {{ charName(c) }}<template v-if="c.unit"> ({{ c.unit }})</template>
            </el-tag>
          </el-collapse-item>
        </el-collapse>
      </el-tab-pane>

      <!-- 环境数据（环） -->
      <el-tab-pane :label="t('trace.tabs.env')" name="env">
        <el-alert type="info" :closable="false" :title="t('trace.env.hint')" class="gap-b" />
        <el-empty v-if="!detail?.env" :description="t('trace.env.none')" />
        <template v-else>
          <p>{{ t('trace.env.zone') }}：<b>{{ detail.env.zoneName }}</b> <span class="sub">{{ detail.env.zoneCode }}</span></p>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item :label="t('trace.env.temperature')">{{ range(detail.env.temperatureMin, detail.env.temperatureMax) }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.env.humidity')">{{ range(detail.env.humidityMin, detail.env.humidityMax) }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.env.dewPoint')">{{ range(detail.env.dewPointMin, detail.env.dewPointMax) }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.env.particle')">{{ range(null, detail.env.particleMax) }}</el-descriptions-item>
          </el-descriptions>
        </template>
      </el-tab-pane>

      <!-- 过程检验（测） -->
      <el-tab-pane :label="t('trace.tabs.inspection')" name="inspection">
        <el-alert type="info" :closable="false" :title="t('trace.inspection.hint')" />
      </el-tab-pane>

      <!-- 缺陷标记（贴标） -->
      <el-tab-pane :label="t('trace.tabs.marks') + (detail?.marks.length ? ` (${detail.marks.length})` : '')" name="marks">
        <el-alert type="info" :closable="false" :title="t('trace.marks.hint')" class="gap-b" />
        <el-table :data="detail?.marks ?? []" border size="small" :empty-text="t('trace.marks.empty')">
          <el-table-column :label="t('trace.marks.defect')" prop="defectCode" width="90" />
          <el-table-column :label="t('trace.marks.operation')" prop="operationCode" width="100" />
          <el-table-column :label="t('trace.marks.equipment')" prop="equipmentCode" width="90" />
          <el-table-column :label="t('trace.marks.position')" width="100" align="right">
            <template #default="{ row }">{{ qty(row.positionM) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.marks.length')" width="130" align="right">
            <template #default="{ row }">{{ qty(row.lengthMm) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.marks.markedAt')" width="170">
            <template #default="{ row }">{{ fmt(row.markedAt) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.marks.removed')" min-width="260">
            <template #default="{ row }">
              <span v-if="row.removedAt">
                {{ t('trace.marks.removedAt', { op: row.removedOperationCode ?? '', unit: row.removedUnitCode ?? '', qty: qty(row.wasteQty), uom: row.wasteUom ?? '' }) }}
                · {{ fmt(row.removedAt) }}
              </span>
              <span v-else class="red">{{ t('trace.marks.notRemoved') }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- Marking 记录（质量冻结单） -->
      <el-tab-pane :label="t('trace.tabs.marking') + (holds.length ? ` (${holds.length})` : '')" name="marking">
        <el-alert type="info" :closable="false" :title="t('trace.marking.hint')" class="gap-b" />
        <el-empty v-if="!canHold" :description="t('trace.marking.noPermission')" />
        <el-table v-else :data="holds" border size="small" :empty-text="t('trace.marking.empty')" data-test="holds">
          <el-table-column :label="t('trace.marking.code')" prop="code" width="130" />
          <el-table-column :label="t('trace.marking.status')" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'OPEN' ? 'danger' : 'info'">{{ t(`trace.marking.statusName.${row.status}`) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.marking.reason')" prop="reasonLabel" width="120" />
          <el-table-column :label="t('trace.marking.description')" prop="description" min-width="220" />
          <el-table-column :label="t('trace.marking.createdBy')" prop="createdBy" width="100" />
          <el-table-column :label="t('trace.marking.createdAt')" width="170">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 工艺快照（法） -->
      <el-tab-pane :label="t('trace.tabs.snapshot')" name="snapshot">
        <template v-if="detail">
          <el-alert
            v-if="detail.snapshot.versionAtPass"
            type="success"
            :closable="false"
            :title="t('trace.snapshot.atPass', { rev: detail.snapshot.specRevision, state: detail.snapshot.specActive ? t('trace.snapshot.active') : t('trace.snapshot.superseded') })"
            :description="detail.snapshot.specReason
              ? t('trace.snapshot.specReason', { reason: detail.snapshot.specReason, by: detail.snapshot.specBy ?? '', at: fmt(detail.snapshot.specAt) })
              : t('trace.snapshot.initial')"
            class="gap-b"
            data-test="spec-at-pass"
          />
          <el-alert v-else type="warning" :closable="false" :title="t('trace.snapshot.hint')" class="gap-b" />
          <el-descriptions :column="3" border size="small">
            <el-descriptions-item :label="t('trace.snapshot.workOrder')">{{ detail.snapshot.workOrderCode ?? '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.snapshot.route')">{{ detail.snapshot.routeRevision ?? '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.snapshot.bom')">{{ detail.snapshot.bomRevision ?? '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.snapshot.standard')">{{ detail.snapshot.standardRevision ?? '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('trace.snapshot.effective')">{{ detail.snapshot.standardEffective ?? '-' }}</el-descriptions-item>
          </el-descriptions>
          <h4>{{ t('trace.snapshot.recipes') }}</h4>
          <el-empty v-if="!detail.snapshot.recipes.length" :description="t('trace.snapshot.noRecipe')" :image-size="60" />
          <div v-for="r in detail.snapshot.recipes" :key="r.recipeType + r.revision + (r.equipmentModelCode ?? '')" class="recipe">
            <div class="recipe-head">
              {{ t(`trace.snapshot.recipeTypes.${r.recipeType}`) }} · {{ t('trace.snapshot.revision') }} {{ r.revision }}
              <span class="sub">{{ t('trace.snapshot.effective') }} {{ r.effectiveDate ?? '-' }}</span>
              <span v-if="r.equipmentModelCode" class="sub">{{ t('trace.snapshot.model') }} {{ r.equipmentModelCode }}</span>
              <span v-if="r.equipmentRecipeCode" class="sub">{{ t('trace.snapshot.equipmentRecipe') }} {{ r.equipmentRecipeCode }}</span>
            </div>
            <el-table :data="r.settings" border size="small" max-height="300">
              <el-table-column :label="t('trace.chars.code')" prop="code" width="80" />
              <el-table-column :label="t('trace.chars.name')" min-width="200">
                <template #default="{ row }">{{ charName(row) }}</template>
              </el-table-column>
              <el-table-column :label="t('trace.chars.target')" width="110" align="right">
                <template #default="{ row }">{{ row.target == null ? (row.value ?? '') : qty(row.target) }}</template>
              </el-table-column>
              <el-table-column :label="t('trace.chars.lower')" width="90" align="right">
                <template #default="{ row }">{{ row.lower == null ? '' : qty(row.lower) }}</template>
              </el-table-column>
              <el-table-column :label="t('trace.chars.upper')" width="90" align="right">
                <template #default="{ row }">{{ row.upper == null ? '' : qty(row.upper) }}</template>
              </el-table-column>
              <el-table-column :label="t('trace.chars.unit')" prop="unit" width="70" />
            </el-table>
          </div>
        </template>
      </el-tab-pane>
    </el-tabs>
    <MaterialLotDialog v-model="lotDialog" :lot-id="lotId" />
  </div>
</template>

<style scoped>
.detail {
  min-height: 560px;
}
.ml {
  margin-left: 8px;
}
.red {
  color: var(--el-color-danger);
}
.green {
  color: var(--el-color-success);
}
.sub {
  margin-left: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
p.sub {
  margin: 0 0 8px;
}
.bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.bar .sub {
  margin-left: 0;
}
h4 {
  margin: 16px 0 8px;
  font-weight: 500;
}
.gap {
  margin-top: 12px;
}
.gap-b {
  margin-bottom: 10px;
}
.tag {
  margin: 0 6px 6px 0;
}
.badge-ng {
  margin-left: 4px;
  padding: 0 5px;
  border-radius: 8px;
  background: var(--el-color-danger);
  color: #fff;
  font-size: 11px;
}
.recipe {
  margin-bottom: 12px;
}
.recipe-head {
  margin-bottom: 6px;
  font-weight: 500;
}
:deep(.row-ng td) {
  background: var(--el-color-danger-light-9) !important;
}
</style>
