<script setup lang="ts">
// 工艺标准编辑页（2026-11-21 决策）：/masterdata/process-standards/:id（新建是 new）。
// - 上面是表头：产品、版本、生效日期；产品保存后不能改；
// - 下面左边是工序（产出这个产品的工艺流程段里的工序，可以切换成全部工序），右边是这道工序的
//   产品特性：数值参数填 下限 / 标准值 / 上限，是否、文本参数填期望值；
// - 只有草稿能改；启用后要改就"复制为新版本"。
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { type OperationGroup, type ProcessFormOptions, type StandardView, standardApi } from '@/api/process'
import { uomName } from '@/api/uom'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import CopyVersionDialog from '@/components/version/CopyVersionDialog.vue'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import ParamTable from './ParamTable.vue'
import { type ParamRow, groupOperationIds, judgeMissing, paramRows, rangeValid, rowFilled, today } from './processModel'

const PRODUCT_TYPES = ['PRODUCT']

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.processStandard.create')
const canEdit = session.can('masterdata.processStandard.edit')

const loading = ref(false)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const current = ref<StandardView | null>(null)
const options = ref<ProcessFormOptions>({ materials: [], operations: [], params: [], models: [] })
const groups = ref<OperationGroup[]>([])
const showAll = ref(false)
const selected = ref<string | null>(null)
const form = reactive({ materialId: null as string | null, revision: '', effectiveDate: today() as string | null, remark: '' })
/** 每个参数的值（按参数 ID），只放用户打开过或者已经有值的 */
const values = reactive<Record<string, ParamRow>>({})
let saved = ''

const editable = computed(() => (current.value ? canEdit && current.value.status === 'DRAFT' : canCreate))
const readonly = computed(() => !editable.value)
const products = computed(() => options.value.materials)
const paramById = computed(() => new Map(options.value.params.map((p) => [p.id, p])))
const operationById = computed(() => new Map(options.value.operations.map((o) => [o.id, o])))
const filledItems = () => Object.values(values).filter(rowFilled)
const specialIds = () => Object.values(values).filter((r) => r.special).map((r) => r.paramId).sort()
const snapshot = () => JSON.stringify([form, filledItems(), specialIds()])
/** 已保存的特殊特性（打开已有的工艺标准时用；新建时按工序的默认特殊特性） */
let storedSpecials: Set<string> | null = null
const dirty = computed(() => editable.value && snapshot() !== saved)
const title = computed(() =>
  current.value
    ? `${current.value.materialName ?? ''}（${current.value.materialCode ?? ''}）/ ${current.value.revision}`
    : t('standard.createTitle'),
)

/** 左边的工序：流程里产出这个产品的 + 已经填了值的（+ 勾了"全部工序"时所有有产品参数的） */
const operationList = computed(() => {
  const ids = groupOperationIds(groups.value)
  for (const r of filledItems()) {
    const op = paramById.value.get(r.paramId)?.operationId
    if (op && !ids.includes(op)) ids.push(op)
  }
  if (showAll.value) {
    for (const p of options.value.params) if (!ids.includes(p.operationId)) ids.push(p.operationId)
  }
  return ids
    .map((id) => {
      const params = options.value.params.filter((p) => p.operationId === id && PRODUCT_TYPES.includes(p.paramType))
      const filled = params.filter((p) => values[p.id] && rowFilled(values[p.id]!)).length
      const op = operationById.value.get(id)
      // 这道工序填了标准时，判定参数要有上下限
      const warn = filled > 0 && params.some((p) => judgeMissing(p, values[p.id]))
      const any = options.value.params.some((p) => p.operationId === id)
      return { id, label: op ? `${uomName(op.names, op.code)}（${op.code}）` : id, count: params.length, filled, warn, any }
    })
    .filter((o) => o.any || o.filled > 0)
})

const selectedParams = computed(() =>
  options.value.params
    .filter((p) => p.operationId === selected.value && PRODUCT_TYPES.includes(p.paramType))
    .sort((a, b) => PRODUCT_TYPES.indexOf(a.paramType) - PRODUCT_TYPES.indexOf(b.paramType)),
)
/** 这道工序的过程特性：范围在配方里维护，这里只标是不是特殊特性 */
const processParams = computed(() =>
  options.value.params.filter((p) => p.operationId === selected.value && p.paramType === 'PROCESS'),
)
// 打开一道工序时给没有值的参数建空行（在 watch 里建，不在 computed 里改数据）
watch([selectedParams, processParams], ([a, b]) => [...a, ...b].forEach((p) => ensure(p.id)), { immediate: true })
const selectedRows = computed(() => selectedParams.value.map((p) => values[p.id] ?? ensure(p.id)))
const processRows = computed(() => processParams.value.map((p) => ({ p, r: values[p.id] ?? ensure(p.id) })))

/** 建空行；特殊特性：已有的工艺标准按保存的，新建时按工序的默认特殊特性 */
function ensure(paramId: string): ParamRow {
  if (!values[paramId]) {
    const p = paramById.value.get(paramId)!
    const row = paramRows([p], p.operationId, [p.paramType], new Map())[0]!
    row.special = storedSpecials ? storedSpecials.has(paramId) : p.special
    values[paramId] = row
  }
  return values[paramId]!
}

// 新建时：产品的流程工序里的参数都先建好行，工序的默认特殊特性才会随保存带进来（没打开过的工序也算）
watch(groups, (list) => {
  if (storedSpecials) return
  const ops = new Set(groupOperationIds(list))
  options.value.params.filter((p) => ops.has(p.operationId)).forEach((p) => ensure(p.id))
})

onMounted(load)

async function load() {
  loading.value = true
  try {
    const id = route.params.id as string
    const [opts, detail] = await Promise.all([standardApi.formOptions(), id === 'new' ? Promise.resolve(null) : standardApi.get(id)])
    options.value = opts
    fill(detail)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function fill(s: StandardView | null) {
  current.value = s
  Object.assign(form, {
    materialId: s?.materialId ?? null,
    revision: s?.revision ?? '',
    effectiveDate: s ? s.effectiveDate : today(),
    remark: s?.remark ?? '',
  })
  for (const k of Object.keys(values)) delete values[k]
  storedSpecials = s ? new Set(s.specials) : null
  for (const i of s?.items ?? []) {
    values[i.paramId] = { ...i, remark: i.remark ?? '', special: storedSpecials!.has(i.paramId) }
  }
  // 标了特殊特性、但没填标准的参数（例如过程特性）也要有行，保存时才不会丢
  for (const id of s?.specials ?? []) if (paramById.value.has(id)) ensure(id)
  saved = snapshot()
}

watch(
  () => form.materialId,
  async (id) => {
    groups.value = []
    if (!id) return
    try {
      groups.value = await standardApi.operationGroups(id)
    } catch (error) {
      showError(error)
    }
  },
)

// 选中的工序不在列表里了（例如换了产品）：选第一个
watch(operationList, (list) => {
  if (!list.some((o) => o.id === selected.value)) selected.value = list[0]?.id ?? null
})

async function save(activate = false) {
  if (!form.materialId) {
    errors.value = { materialId: t('standard.productRequired') }
    return
  }
  const bad = filledItems().find((r) => !rangeValid(r))
  if (bad) {
    const p = paramById.value.get(bad.paramId)
    ElMessage.warning(t('process.param.fixRange', { name: p ? uomName(p.names, p.code) : bad.paramId }))
    return
  }
  saving.value = true
  errors.value = {}
  const body = {
    revision: form.revision.trim(),
    effectiveDate: form.effectiveDate,
    specials: specialIds(),
    items: filledItems().map((r) => ({
      paramId: r.paramId,
      lowerLimit: r.lowerLimit,
      target: r.target,
      upperLimit: r.upperLimit,
      targetText: r.targetText?.trim() || null,
      remark: r.remark.trim() || null,
    })),
    remark: form.remark.trim() || null,
  }
  try {
    const s = current.value
    let result: StandardView
    if (s) {
      result = await standardApi.update(s.id, { ...body, ext: s.ext, version: s.version })
      // 保存已经成功：先按新数据刷新，启用被拒绝时页面上的版本号也是新的
      fill(result)
      if (activate) {
        await standardApi.activate([s.id])
        result = await standardApi.get(s.id)
      }
    } else {
      result = await standardApi.create({ ...body, materialId: form.materialId, ext: {}, activate })
    }
    showSuccess(t(activate ? 'common.activated' : 'common.saved'))
    fill(result)
    if (!s) router.replace({ name: 'process-standard-edit', params: { id: result.id } })
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

const copyVisible = ref(false)

async function submitCopy(productId: string, revision: string) {
  try {
    const created = await standardApi.copy(current.value!.id, revision, productId)
    showSuccess(t('process.copied'))
    await router.push({ name: 'process-standard-edit', params: { id: created.id } })
    fill(created)
  } catch (error) {
    showError(error)
    throw error
  }
}

onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm(t('process.leaveConfirm'), t('common.confirmTitle'), { type: 'warning' })
    return true
  } catch {
    return false
  }
})
</script>

<template>
  <el-card v-loading="loading">
    <div class="header">
      <el-button link @click="router.push({ name: 'process-standard' })">← {{ t('process.backToList') }}</el-button>
      <span class="title">{{ title }}</span>
      <DataStatusTag v-if="current" :status="current.status" :missing="current.missing" />
      <span class="spacer" />
      <template v-if="editable">
        <el-button :loading="saving" data-test="save" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="save-activate" @click="save(true)">{{ t('common.saveAndActivate') }}</el-button>
      </template>
      <el-button v-if="current && canCreate" data-test="copy" @click="copyVisible = true">{{ t('process.copy') }}</el-button>
    </div>

    <el-alert v-if="current && current.status !== 'DRAFT'" type="info" :closable="false" :title="t('process.lockedHint')" class="note" />
    <el-alert
      v-if="current && current.missing.length > 0"
      type="warning"
      :closable="false"
      class="note"
      :title="t('process.missingHint', { fields: current.missing.map((f) => t(`standard.missing.${f}`)).join('、') })"
    />

    <el-form label-width="auto" :disabled="readonly" class="basic" @submit.prevent>
      <el-form-item :label="t('process.field.product')" required :error="errors.materialId">
        <el-select v-model="form.materialId" filterable :disabled="!!current" class="wide" data-test="product">
          <el-option
            v-for="p in products"
            :key="p.id"
            :value="p.id"
            :label="`${p.name ?? p.code}（${p.code}）${p.status === 'ACTIVE' ? '' : `（${t(`status.${p.status}`)}）`}`"
          />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('process.field.revision')" required :error="errors.revision">
        <el-input v-model="form.revision" maxlength="20" style="width: 120px" data-test="revision" />
      </el-form-item>
      <el-form-item :label="t('process.field.effectiveDate')" required>
        <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DD" style="width: 150px" data-test="effective-date" />
      </el-form-item>
      <el-form-item :label="t('process.field.remark')">
        <el-input v-model="form.remark" maxlength="500" style="width: 240px" />
      </el-form-item>
    </el-form>

    <div class="body">
      <div class="ops" data-test="operation-list">
        <div class="ops-head">
          <span>{{ t('process.operations') }}</span>
          <el-checkbox v-model="showAll" size="small">{{ t('process.showAllOperations') }}</el-checkbox>
        </div>
        <button
          v-for="o in operationList"
          :key="o.id"
          type="button"
          :class="['op', { active: selected === o.id }]"
          @click="selected = o.id"
        >
          <span class="op-label">{{ o.label }}</span>
          <span :class="['count', { warn: o.warn }]">{{ o.filled }}/{{ o.count }}</span>
        </button>
        <div v-if="operationList.length === 0" class="empty">{{ form.materialId ? t('process.noOperations') : t('process.pickProduct') }}</div>
      </div>
      <div class="main">
        <div class="hint">{{ t('standard.paramHint') }}</div>
        <ParamTable
          kind="standard"
          :params="selectedParams"
          :rows="selectedRows"
          :readonly="readonly"
          :empty-text="selected ? undefined : t('process.pickOperationFirst')"
        />
        <template v-if="processRows.length > 0">
          <div class="sub-title">{{ t('standard.processTitle') }}</div>
          <div class="hint">{{ t('standard.processHint') }}</div>
          <el-table :data="processRows" row-key="p.id" border size="small" data-test="process-specials">
            <el-table-column :label="t('process.param.name')" min-width="200">
              <template #default="{ row }">
                {{ uomName(row.p.names, row.p.code) }} <span class="code">{{ row.p.code }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('process.param.unit')" width="80">
              <template #default="{ row }">{{ row.p.unit ?? '' }}</template>
            </el-table-column>
            <el-table-column :label="`☆ ${t('process.param.special')}`" width="90" align="center">
              <template #default="{ row }">
                <el-checkbox v-model="row.r.special" :disabled="readonly" data-test="process-special" />
              </template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </div>

    <CopyVersionDialog
      v-if="current"
      v-model="copyVisible"
      :source="title"
      :products="products"
      :product-id="current.materialId"
      :submit="submitCopy"
    />
  </el-card>
</template>

<style scoped>
.header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-block-end: 12px;
}
.header :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.spacer {
  flex: 1;
}
.note {
  margin-block-end: 10px;
}
.basic {
  display: flex;
  flex-wrap: wrap;
  column-gap: 8px;
}
.wide {
  width: 260px;
}
.body {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.ops {
  flex: 0 0 230px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  padding: 6px;
}
.ops-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 2px 6px 6px;
  font-weight: 600;
}
.op {
  display: flex;
  width: 100%;
  justify-content: space-between;
  gap: 6px;
  padding: 6px 8px;
  border: none;
  border-radius: 4px;
  background: none;
  cursor: pointer;
  text-align: start;
  color: var(--el-text-color-regular);
}
.op:hover {
  background: var(--el-fill-color-light);
}
.op.active {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.op-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.count {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.count.warn {
  color: var(--el-color-warning);
}
.empty {
  padding: 10px 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.main {
  flex: 1;
  min-width: 0;
}
.sub-title {
  margin-block: 14px 4px;
  font-weight: 600;
}
.code {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.hint {
  margin-block-end: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
