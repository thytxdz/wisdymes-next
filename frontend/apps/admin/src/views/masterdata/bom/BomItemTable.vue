<script setup lang="ts">
// BOM 的物料清单（主料）。左边按工序筛选，右边是行：一级列是工序、物料、用量、单位、损耗、标准用量；
// 展开行里是替代料（顺序就是优先级）、是否允许混用、备注。
// 工序下拉按"产出这个产品的工艺流程"分组，可以切换成全部工序。
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { FormOptions, MaterialOption, OperationGroup } from '@/api/bom'
import { uomLabel, uomName } from '@/api/uom'
import {
  type EditItem,
  convertibleUnits,
  defaultUnit,
  itemErrors,
  newAlternate,
  newItem,
  operationChoiceGroups,
  standardQuantity,
} from './bomModel'

const props = defineProps<{
  options: FormOptions
  groups: OperationGroup[]
  readonly: boolean
  /** 父项产品；标准 BOM 里不能选它自己 */
  parentId: string | null
  rework: boolean
}>()
const items = defineModel<EditItem[]>('items', { required: true })
const { t } = useI18n()

/** 左边筛选的工序：null = 全部，'' = 还没选工序的行 */
const filter = ref<string | null>(null)
const showAll = ref(false)

const materials = computed(() => new Map(props.options.materials.map((m) => [m.id, m])))
const operations = computed(() => new Map(props.options.operations.map((o) => [o.id, o])))
const choices = computed(() =>
  props.options.materials.filter((m) => props.rework || m.id !== props.parentId),
)
const operationGroups = computed(() =>
  operationChoiceGroups(
    props.groups,
    props.options.operations,
    showAll.value,
    items.value.map((i) => i.operationId),
    { all: t('bom.operation.all'), other: t('bom.operation.other') },
  ),
)
/** 左边的工序列表：出现在行里的工序，按第一次出现的顺序，带行数 */
const usedOperations = computed(() => {
  const counts = new Map<string, number>()
  for (const i of items.value) counts.set(i.operationId ?? '', (counts.get(i.operationId ?? '') ?? 0) + 1)
  return [...counts].map(([id, count]) => ({ id, count, label: id ? operationLabel(id) : t('bom.operation.none') }))
})
const rows = computed(() =>
  filter.value === null ? items.value : items.value.filter((i) => (i.operationId ?? '') === filter.value),
)
const errors = computed(() => itemErrors(items.value))

function operationLabel(id: string) {
  const op = operations.value.get(id)
  return op ? `${uomName(op.names, op.code)}（${op.code}）` : id
}

function materialLabel(m: MaterialOption) {
  const status = m.status === 'ACTIVE' ? '' : `（${t(`status.${m.status}`)}）`
  return `${m.name ?? m.code}（${m.code}）${status}`
}

function unitChoices(materialId: string | null) {
  const allowed = convertibleUnits(materialId ? materials.value.get(materialId) : undefined, props.options.units)
  return allowed.map((code) => props.options.units.find((u) => u.code === code) ?? { code, names: {} })
}

/** 换了物料：单位换算不了就换成新物料的默认单位 */
function materialChanged(row: { materialId: string | null; unit: string | null }) {
  const m = row.materialId ? materials.value.get(row.materialId) : undefined
  const allowed = convertibleUnits(m, props.options.units)
  if (!row.unit || !allowed.includes(row.unit)) row.unit = defaultUnit(m)
}

const lineNo = (row: EditItem) => (items.value.indexOf(row) + 1) * 10

function add() {
  const operation = filter.value === null || filter.value === '' ? null : filter.value
  items.value = [...items.value, newItem(operation)]
}

function remove(row: EditItem) {
  items.value = items.value.filter((i) => i !== row)
  if (filter.value !== null && !usedOperations.value.some((o) => o.id === filter.value)) filter.value = null
}

function move(row: EditItem, delta: number) {
  const list = [...items.value]
  const from = list.indexOf(row)
  const to = from + delta
  if (to < 0 || to >= list.length) return
  list.splice(from, 1)
  list.splice(to, 0, row)
  items.value = list
}

function moveAlternate(row: EditItem, index: number, delta: number) {
  const to = index + delta
  if (to < 0 || to >= row.alternates.length) return
  const [a] = row.alternates.splice(index, 1)
  row.alternates.splice(to, 0, a!)
}

const fmt = (n: number | null) => (n === null ? '' : String(n))
</script>

<template>
  <div class="items">
    <div class="filter" data-test="operation-filter">
      <div class="filter-title">{{ t('bom.operation.filter') }}</div>
      <button type="button" :class="['filter-item', { active: filter === null }]" @click="filter = null">
        <span>{{ t('common.all') }}</span><span class="count">{{ items.length }}</span>
      </button>
      <button
        v-for="o in usedOperations"
        :key="o.id"
        type="button"
        :class="['filter-item', { active: filter === o.id, missing: !o.id }]"
        @click="filter = o.id"
      >
        <span class="filter-label">{{ o.label }}</span><span class="count">{{ o.count }}</span>
      </button>
    </div>

    <div class="main">
      <div class="toolbar">
        <span class="hint">{{ t('bom.itemsHint') }}</span>
        <span class="spacer" />
        <el-checkbox v-model="showAll" size="small">{{ t('bom.operation.showAll') }}</el-checkbox>
      </div>
      <el-table :data="rows" row-key="key" border size="small" :empty-text="t('bom.empty')" data-test="item-table">
        <el-table-column type="expand" width="36">
          <template #default="{ row }">
            <div class="expand">
              <div class="expand-head">
                <span class="group">{{ t('bom.alternate.title') }}</span>
                <span class="hint">{{ t('bom.alternate.hint') }}</span>
                <span class="spacer" />
                <el-checkbox v-model="row.allowMix" :disabled="readonly" data-test="allow-mix">
                  {{ t('bom.field.allowMix') }}
                </el-checkbox>
              </div>
              <el-table :data="row.alternates" row-key="key" border size="small" :empty-text="t('bom.alternate.empty')">
                <el-table-column :label="t('bom.field.priority')" width="70" align="center">
                  <template #default="{ $index }">{{ $index + 1 }}</template>
                </el-table-column>
                <el-table-column :label="t('bom.field.material')" min-width="220">
                  <template #default="{ row: alt }">
                    <el-select v-model="alt.materialId" filterable size="small" :disabled="readonly" class="cell" @change="materialChanged(alt)">
                      <el-option v-for="m in choices" :key="m.id" :value="m.id" :label="materialLabel(m)" />
                    </el-select>
                  </template>
                </el-table-column>
                <el-table-column :label="t('bom.field.quantity')" min-width="105">
                  <template #default="{ row: alt }">
                    <el-input-number v-model="alt.quantity" :min="0" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
                  </template>
                </el-table-column>
                <el-table-column :label="t('bom.field.unit')" min-width="120">
                  <template #default="{ row: alt }">
                    <el-select v-model="alt.unit" size="small" :disabled="readonly" class="cell">
                      <el-option v-for="u in unitChoices(alt.materialId)" :key="u.code" :value="u.code" :label="uomLabel(u)" />
                    </el-select>
                  </template>
                </el-table-column>
                <el-table-column :label="`${t('bom.field.processLoss')} %`" min-width="95">
                  <template #default="{ row: alt }">
                    <el-input-number v-model="alt.processLoss" :min="0" :max="99.99" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
                  </template>
                </el-table-column>
                <el-table-column :label="`${t('bom.field.operationalLoss')} %`" min-width="95">
                  <template #default="{ row: alt }">
                    <el-input-number v-model="alt.operationalLoss" :min="0" :max="99.99" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
                  </template>
                </el-table-column>
                <el-table-column :label="t('bom.field.fixedLoss')" min-width="95">
                  <template #default="{ row: alt }">
                    <el-input-number v-model="alt.fixedLoss" :min="0" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
                  </template>
                </el-table-column>
                <el-table-column :label="t('bom.field.standardQuantity')" min-width="100" align="right">
                  <template #default="{ row: alt }">{{ fmt(standardQuantity(alt.quantity, alt.processLoss, alt.operationalLoss)) }}</template>
                </el-table-column>
                <el-table-column v-if="!readonly" :label="t('common.actions')" width="150">
                  <template #default="{ $index }">
                    <el-button link size="small" :disabled="$index === 0" @click="moveAlternate(row, $index, -1)">↑</el-button>
                    <el-button link size="small" :disabled="$index === row.alternates.length - 1" @click="moveAlternate(row, $index, 1)">↓</el-button>
                    <el-button link type="danger" size="small" @click="row.alternates.splice($index, 1)">{{ t('common.delete') }}</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <el-button v-if="!readonly" size="small" class="add" data-test="add-alternate" @click="row.alternates.push(newAlternate(row))">
                {{ t('bom.alternate.add') }}
              </el-button>
              <el-form label-width="auto" size="small" class="remark" :disabled="readonly">
                <el-form-item :label="t('bom.field.remark')">
                  <el-input v-model="row.remark" maxlength="500" />
                </el-form-item>
              </el-form>
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="t('bom.field.lineNo')" width="52" align="center">
          <template #default="{ row }">{{ lineNo(row) }}</template>
        </el-table-column>
        <el-table-column min-width="150">
          <template #header><span class="required-mark">*</span>{{ t('bom.field.operation') }}</template>
          <template #default="{ row }">
            <el-select v-model="row.operationId" filterable clearable :value-on-clear="null" size="small" :disabled="readonly" class="cell" data-test="item-operation">
              <el-option-group v-for="g in operationGroups" :key="g.label" :label="g.status ? `${g.label}（${t(`status.${g.status}`)}）` : g.label">
                <el-option v-for="o in g.options" :key="o.id" :value="o.id" :label="operationLabel(o.id)" />
              </el-option-group>
            </el-select>
          </template>
        </el-table-column>
        <el-table-column min-width="190">
          <template #header><span class="required-mark">*</span>{{ t('bom.field.material') }}</template>
          <template #default="{ row }">
            <el-select v-model="row.materialId" filterable size="small" :disabled="readonly" class="cell" data-test="item-material" @change="materialChanged(row)">
              <el-option v-for="m in choices" :key="m.id" :value="m.id" :label="materialLabel(m)" />
            </el-select>
            <div v-if="errors.get(row.key)" class="row-error" data-test="item-error">{{ t(errors.get(row.key)!) }}</div>
            <div v-else-if="row.alternates.length > 0" class="alt-note">{{ t('bom.alternate.count', { n: row.alternates.length }) }}</div>
          </template>
        </el-table-column>
        <el-table-column min-width="95">
          <template #header><span class="required-mark">*</span>{{ t('bom.field.quantity') }}</template>
          <template #default="{ row }">
            <el-input-number v-model="row.quantity" :min="0" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" data-test="item-quantity" />
          </template>
        </el-table-column>
        <el-table-column min-width="100">
          <template #header><span class="required-mark">*</span>{{ t('bom.field.unit') }}</template>
          <template #default="{ row }">
            <el-select v-model="row.unit" size="small" :disabled="readonly" class="cell" data-test="item-unit">
              <el-option v-for="u in unitChoices(row.materialId)" :key="u.code" :value="u.code" :label="uomLabel(u)" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column :label="`${t('bom.field.processLoss')} %`" min-width="88">
          <template #default="{ row }">
            <el-input-number v-model="row.processLoss" :min="0" :max="99.99" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
          </template>
        </el-table-column>
        <el-table-column :label="`${t('bom.field.operationalLoss')} %`" min-width="88">
          <template #default="{ row }">
            <el-input-number v-model="row.operationalLoss" :min="0" :max="99.99" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
          </template>
        </el-table-column>
        <el-table-column :label="t('bom.field.fixedLoss')" min-width="88">
          <template #default="{ row }">
            <el-input-number v-model="row.fixedLoss" :min="0" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
          </template>
        </el-table-column>
        <el-table-column :label="t('bom.field.standardQuantity')" min-width="95" align="right">
          <template #default="{ row }">
            <span data-test="item-standard">{{ fmt(standardQuantity(row.quantity, row.processLoss, row.operationalLoss)) }}</span>
          </template>
        </el-table-column>
        <el-table-column v-if="!readonly" :label="t('common.actions')" width="100" fixed="right">
          <template #default="{ row }">
            <el-button link size="small" @click="move(row, -1)">↑</el-button>
            <el-button link size="small" @click="move(row, 1)">↓</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">{{ t('common.delete') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-button v-if="!readonly" size="small" class="add" data-test="add-item" @click="add">{{ t('bom.addItem') }}</el-button>
      <div class="formula">{{ t('bom.formula') }}</div>
    </div>
  </div>
</template>

<style scoped>
.items {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
/* 按工序筛选：一行标签，放在表格上面，把宽度留给表格 */
.filter {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.filter-title {
  margin-inline-end: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.filter-item {
  display: inline-flex;
  gap: 6px;
  max-width: 240px;
  padding: 3px 10px;
  border: 1px solid var(--el-border-color);
  border-radius: 12px;
  background: transparent;
  color: var(--el-text-color-regular);
  font-size: 12px;
  cursor: pointer;
}
.filter-item:hover {
  border-color: var(--el-color-primary-light-5);
}
.filter-item.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.filter-item.missing {
  color: var(--el-color-warning);
}
.filter-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.count {
  color: var(--el-text-color-secondary);
}
.main {
  min-width: 0;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-block-end: 8px;
}
.spacer {
  flex: 1;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.cell {
  width: 100%;
}
.cell :deep(.el-input__inner) {
  text-align: start;
}
.required-mark {
  margin-inline-end: 2px;
  color: var(--el-color-danger);
}
.row-error {
  margin-block-start: 2px;
  color: var(--el-color-danger);
  font-size: 12px;
}
.alt-note {
  margin-block-start: 2px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.expand {
  padding: 8px 16px 8px 48px;
}
.expand-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-block-end: 8px;
}
.group {
  font-weight: 600;
}
.add {
  margin-block-start: 8px;
}
.remark {
  margin-block-start: 8px;
  max-width: 560px;
}
.formula {
  margin-block-start: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
