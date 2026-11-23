<script setup lang="ts">
// 匀浆制胶配方：上面是物料配比，下面是搅拌工步。
// - 配比按干料 %（非溶剂物料合计 100）；溶剂不填配比，加入量按目标固含量算：
//   物料加入量 = 干料配比 × 目标固含量 ÷ 物料固含量（胶液这类带溶剂的物料填固含量，不填按 100），溶剂 = 100 − 其他物料；
// - 工步：投料、投料并搅拌要选物料（配比里的）和这一步投入该物料总量的 %（同一物料各步合计 100）。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  MATERIAL_KINDS,
  MIXING_ACTIONS,
  type MixingStep,
  type ProcessMaterial,
  type RecipeMaterial,
} from '@/api/process'
import { dryTotal, feedTotals, feeds, mixingComplete, newMixingStep, solventRatio, wetRatio } from './processModel'

const props = defineProps<{
  materials: ProcessMaterial[]
  /** 配方所属的产品，配比里不能选它 */
  productId: string | null
  targetSolid: number | null
  readonly: boolean
}>()
const rows = defineModel<RecipeMaterial[]>('rows', { required: true })
const steps = defineModel<MixingStep[]>('steps', { required: true })
const { t } = useI18n()

const byId = computed(() => new Map(props.materials.map((m) => [m.id, m])))
const choices = computed(() => props.materials.filter((m) => m.id !== props.productId))
const total = computed(() => dryTotal(rows.value))
const solvent = computed(() => solventRatio(rows.value, props.targetSolid))
const totals = computed(() => feedTotals(steps.value))
const hasFeeds = computed(() => steps.value.some((s) => feeds(s.action)))
/** 有投料工步时，各物料投料比例合计不是 100 的 */
const feedProblems = computed(() =>
  hasFeeds.value
    ? rows.value.filter((r) => Math.abs((totals.value.get(r.materialId) ?? 0) - 100) > 0.01).map((r) => label(r.materialId))
    : [],
)

function label(id: string | null) {
  const m = id ? byId.value.get(id) : undefined
  return m ? `${m.name ?? m.code}（${m.code}）` : (id ?? '')
}

function materialLabel(m: ProcessMaterial) {
  return `${m.name ?? m.code}（${m.code}）${m.status === 'ACTIVE' ? '' : `（${t(`status.${m.status}`)}）`}`
}

function addRow() {
  rows.value = [...rows.value, { materialId: '', kind: 'ACTIVE', dryRatio: null, solidContent: null, remark: null }]
}

function kindChanged(r: RecipeMaterial) {
  if (r.kind === 'SOLVENT') {
    r.dryRatio = null
    r.solidContent = null
  }
}

function actionChanged(s: MixingStep) {
  if (!feeds(s.action)) {
    s.materialId = null
    s.feedPercent = null
    s.feedTolerance = null
  } else if (s.feedPercent === null) {
    s.feedPercent = 100
  }
}

function move<T>(list: T[], index: number, delta: number): T[] {
  const to = index + delta
  if (to < 0 || to >= list.length) return list
  const copy = [...list]
  const [x] = copy.splice(index, 1)
  copy.splice(to, 0, x!)
  return copy
}

/**
 * 工步的规格：值 ± 公差（真空度是表压，可以是负数）。
 * 列宽是用户在页面上拖出来觉得合适的比例（2026-11-22），表格更宽时按比例放大。
 */
const SPEC_FIELDS = [
  { key: 'duration', value: 'durationMin', tol: 'durationTol', min: 0, width: 150 },
  { key: 'revolution', value: 'revolutionRpm', tol: 'revolutionTol', min: 0, width: 146 },
  { key: 'dispersion', value: 'dispersionRpm', tol: 'dispersionTol', min: 0, width: 136 },
  { key: 'temperature', value: 'temperatureC', tol: 'temperatureTol', min: -Infinity, width: 104 },
  { key: 'vacuum', value: 'vacuumKpa', tol: 'vacuumTol', min: -Infinity, width: 104 },
] as const

const fmt = (n: number | null) => (n === null ? '' : String(n))
</script>

<template>
  <div class="section-head">
    <span class="section-title">{{ t('recipe.mixing.materials') }}</span>
    <span class="hint">{{ t('recipe.mixing.materialsHint') }}</span>
  </div>
  <el-table :data="rows" border size="small" :empty-text="t('recipe.mixing.noMaterials')" data-test="mixing-materials">
    <el-table-column :label="t('process.field.lineNo')" width="52" align="center">
      <template #default="{ $index }">{{ ($index + 1) * 10 }}</template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.material')" min-width="220">
      <template #default="{ row }">
        <el-select v-model="row.materialId" filterable size="small" :disabled="readonly" class="cell" data-test="mixing-material">
          <el-option v-for="m in choices" :key="m.id" :value="m.id" :label="materialLabel(m)" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.kind')" width="130">
      <template #default="{ row }">
        <el-select v-model="row.kind" size="small" :disabled="readonly" class="cell" @change="kindChanged(row)">
          <el-option v-for="k in MATERIAL_KINDS" :key="k" :value="k" :label="t(`recipe.kind.${k}`)" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.dryRatio')" width="120">
      <template #default="{ row }">
        <el-input-number v-if="row.kind !== 'SOLVENT'" v-model="row.dryRatio" :min="0" :max="100" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" data-test="dry-ratio" />
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.solidContent')" width="120">
      <template #default="{ row }">
        <el-input-number v-if="row.kind !== 'SOLVENT'" v-model="row.solidContent" :min="0" :max="100" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" :placeholder="'100'" />
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.wetRatio')" width="110" align="right">
      <template #default="{ row }">
        <span data-test="wet-ratio">{{ fmt(row.kind === 'SOLVENT' ? solvent : wetRatio(row, targetSolid)) }}</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('process.field.remark')" min-width="140">
      <template #default="{ row }">
        <el-input v-model="row.remark" maxlength="500" size="small" :disabled="readonly" class="cell" />
      </template>
    </el-table-column>
    <el-table-column v-if="!readonly" :label="t('common.actions')" width="110">
      <template #default="{ $index }">
        <el-button link size="small" @click="rows = move(rows, $index, -1)">↑</el-button>
        <el-button link size="small" @click="rows = move(rows, $index, 1)">↓</el-button>
        <el-button link type="danger" size="small" @click="rows = rows.filter((_, i) => i !== $index)">{{ t('common.delete') }}</el-button>
      </template>
    </el-table-column>
  </el-table>
  <div class="footer">
    <el-button v-if="!readonly" size="small" data-test="add-material" @click="addRow">{{ t('recipe.mixing.addMaterial') }}</el-button>
    <span :class="['sum', { bad: rows.length > 0 && Math.abs(total - 100) > 0.01 }]" data-test="dry-total">
      {{ t('recipe.mixing.dryTotal', { n: total }) }}
    </span>
    <span v-if="solvent !== null" :class="['sum', { bad: solvent < 0 }]">{{ t('recipe.mixing.solvent', { n: solvent }) }}</span>
  </div>

  <div class="section-head">
    <span class="section-title">{{ t('recipe.mixing.steps') }}</span>
    <span class="hint">{{ t('recipe.mixing.stepsHint') }}</span>
  </div>
  <el-table :data="steps" border size="small" class="steps-table" :empty-text="t('recipe.noSteps')" data-test="mixing-steps">
    <el-table-column :label="t('recipe.stepNo')" width="52" align="center">
      <template #default="{ $index }">{{ $index + 1 }}</template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.action')" min-width="130">
      <template #default="{ row }">
        <el-select v-model="row.action" size="small" :disabled="readonly" class="cell" @change="actionChanged(row)">
          <el-option v-for="a in MIXING_ACTIONS" :key="a" :value="a" :label="t(`recipe.action.${a}`)" />
        </el-select>
        <div v-if="!mixingComplete(row)" class="warn">{{ t('recipe.incompleteStep') }}</div>
      </template>
    </el-table-column>
    <!-- 投料：物料一列、数量一列；规格都是一行"值 ± 公差"，单位在表头 -->
    <el-table-column :label="t('recipe.mixing.material')" min-width="220">
      <template #default="{ row }">
        <el-select v-if="feeds(row.action)" v-model="row.materialId" size="small" :disabled="readonly" class="cell" :placeholder="t('recipe.mixing.material')">
          <el-option v-for="r in rows.filter((x) => x.materialId)" :key="r.materialId" :value="r.materialId" :label="label(r.materialId)" />
        </el-select>
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('recipe.mixing.feedQty')" min-width="128">
      <template #default="{ row }">
        <div v-if="feeds(row.action)" class="spec">
          <el-input-number v-model="row.feedPercent" :min="0" :max="100" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="num" />
          <span class="pm">±</span>
          <el-input-number v-model="row.feedTolerance" :min="0" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="num" />
        </div>
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column v-for="f in SPEC_FIELDS" :key="f.key" :label="t(`recipe.mixing.${f.key}`)" :min-width="f.width">
      <template #default="{ row }">
        <div class="spec">
          <el-input-number v-model="row[f.value]" :min="f.min" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="num" />
          <span class="pm">±</span>
          <el-input-number v-model="row[f.tol]" :min="0" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="num" />
        </div>
      </template>
    </el-table-column>
    <el-table-column v-if="!readonly" :label="t('common.actions')" width="96" fixed="right">
      <template #default="{ $index }">
        <el-button link size="small" @click="steps = move(steps, $index, -1)">↑</el-button>
        <el-button link size="small" @click="steps = move(steps, $index, 1)">↓</el-button>
        <el-button link type="danger" size="small" @click="steps = steps.filter((_, i) => i !== $index)">{{ t('common.delete') }}</el-button>
      </template>
    </el-table-column>
  </el-table>
  <div class="footer">
    <el-button v-if="!readonly" size="small" data-test="add-mixing-step" @click="steps = [...steps, newMixingStep()]">{{ t('recipe.addStep') }}</el-button>
    <span v-if="feedProblems.length > 0" class="sum bad">{{ t('recipe.mixing.feedProblem', { names: feedProblems.join('、') }) }}</span>
  </div>
</template>

<style scoped>
.section-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-block: 6px;
}
.section-title {
  font-weight: 600;
}
.hint,
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.cell {
  width: 100%;
}
/* 工步表：一行"值 ± 公差"，两个输入框一样宽 */
.steps-table :deep(.el-table__cell) {
  padding-block: 8px;
}
.spec {
  display: flex;
  align-items: center;
  gap: 4px;
}
.pm {
  color: var(--el-text-color-secondary);
}
.num {
  flex: 1;
  width: 100%;
  min-width: 0;
}
/* 输入框窄，内边距缩小，4～5 位数字也能显示全 */
.num :deep(.el-input__wrapper) {
  padding-inline: 4px;
}
.footer {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-block: 8px 16px;
}
.sum {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.sum.bad,
.warn {
  color: var(--el-color-warning);
  font-size: 12px;
}
</style>
