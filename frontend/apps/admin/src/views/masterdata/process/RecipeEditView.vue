<script setup lang="ts">
// 配方编辑页（2026-11-21 决策）：/masterdata/recipes/:id（新建是 new）。
// - 表头：类型、产品、工序、设备型号（不选 = 这道工序的所有型号通用）、版本、生效日期、设备配方号；
//   匀浆制胶多一个目标固含量。类型、产品、工序保存后不能改；
// - 标签页按类型：匀浆制胶"配比和工步"，化成分容"工步"，三种都有"参数"（这道工序的设备设定、过程特性）；
// - 只有草稿能改；启用后要改就"复制为新版本"。
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import {
  type FormationStep,
  type MixingStep,
  type OperationGroup,
  type ProcessFormOptions,
  RECIPE_TYPES,
  type RecipeMaterial,
  type RecipeType,
  type RecipeView,
  recipeApi,
} from '@/api/process'
import { uomName } from '@/api/uom'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import CopyVersionDialog from '@/components/version/CopyVersionDialog.vue'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import FormationEditor from './FormationEditor.vue'
import MixingEditor from './MixingEditor.vue'
import ParamTable from './ParamTable.vue'
import { type ParamRow, groupOperationIds, paramRows, rangeValid, rowFilled, today } from './processModel'

const RECIPE_PARAM_TYPES = ['SETTING', 'PROCESS']

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.recipe.create')
const canEdit = session.can('masterdata.recipe.edit')

const loading = ref(false)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const current = ref<RecipeView | null>(null)
const options = ref<ProcessFormOptions>({ materials: [], operations: [], params: [], models: [] })
const groups = ref<OperationGroup[]>([])
const showAll = ref(false)
const tab = ref('params')
const form = reactive({
  recipeType: 'PARAMETER' as RecipeType,
  materialId: null as string | null,
  operationId: null as string | null,
  equipmentModelId: null as string | null,
  revision: '',
  effectiveDate: today() as string | null,
  equipmentRecipeCode: '',
  targetSolidContent: null as number | null,
  remark: '',
})
const values = reactive<Record<string, ParamRow>>({})
const materials = ref<RecipeMaterial[]>([])
const mixingSteps = ref<MixingStep[]>([])
const formationSteps = ref<FormationStep[]>([])
let saved = ''

const editable = computed(() => (current.value ? canEdit && current.value.status === 'DRAFT' : canCreate))
const readonly = computed(() => !editable.value)
const products = computed(() => options.value.materials.filter((m) => m.type === 'PRODUCT'))
const operationById = computed(() => new Map(options.value.operations.map((o) => [o.id, o])))
const paramById = computed(() => new Map(options.value.params.map((p) => [p.id, p])))
const models = computed(() => options.value.models.filter((m) => !!form.operationId && m.operationIds.includes(form.operationId)))
const params = computed(() =>
  options.value.params
    .filter((p) => p.operationId === form.operationId && RECIPE_PARAM_TYPES.includes(p.paramType))
    .sort((a, b) => RECIPE_PARAM_TYPES.indexOf(a.paramType) - RECIPE_PARAM_TYPES.indexOf(b.paramType)),
)
watch(params, (list) => list.forEach((p) => ensure(p.id)), { immediate: true })
const rows = computed(() => params.value.map((p) => values[p.id] ?? ensure(p.id)))
const filledParams = () => rows.value.filter(rowFilled)

/** 工序下拉：产出这个产品的流程段里的工序，按流程分组；可以切换成全部工序 */
const operationChoices = computed(() => {
  const result = groups.value.map((g) => ({
    label: g.routeStatus === 'ACTIVE' ? g.routeLabel : `${g.routeLabel}（${t(`status.${g.routeStatus}`)}）`,
    ids: g.operationIds,
  }))
  const listed = new Set(groupOperationIds(groups.value))
  if (showAll.value || groups.value.length === 0) {
    result.push({ label: t('process.allOperations'), ids: options.value.operations.map((o) => o.id).filter((id) => !listed.has(id)) })
  } else if (form.operationId && !listed.has(form.operationId)) {
    result.push({ label: t('process.otherOperations'), ids: [form.operationId] })
  }
  return result
})

const snapshot = () =>
  JSON.stringify([form, filledParams(), materials.value, mixingSteps.value, formationSteps.value])
const dirty = computed(() => editable.value && snapshot() !== saved)
const title = computed(() => {
  const r = current.value
  if (!r) return t('recipe.createTitle')
  const model = r.equipmentModelCode ?? t('recipe.allModels')
  return `${r.materialName ?? ''}（${r.materialCode ?? ''}）/ ${uomName(r.operationNames, r.operationCode ?? '')} / ${model} / ${r.revision}`
})
const tabs = computed(() => {
  if (form.recipeType === 'MIXING') return ['mixing', 'params']
  if (form.recipeType === 'FORMATION') return ['formation', 'params']
  return ['params']
})
// 换了类型（或打开了另一种类型的配方）：显示这种类型的第一个标签页
watch(tabs, (list) => (tab.value = list[0]!), { immediate: true })

function ensure(paramId: string): ParamRow {
  if (!values[paramId]) {
    const p = paramById.value.get(paramId)!
    values[paramId] = paramRows([p], p.operationId, [p.paramType], new Map())[0]!
  }
  return values[paramId]!
}

function operationLabel(id: string) {
  const op = operationById.value.get(id)
  return op ? `${uomName(op.names, op.code)}（${op.code}）${op.status === 'ACTIVE' ? '' : `（${t(`status.${op.status}`)}）`}` : id
}

onMounted(load)

async function load() {
  loading.value = true
  try {
    const id = route.params.id as string
    const [opts, detail] = await Promise.all([recipeApi.formOptions(), id === 'new' ? Promise.resolve(null) : recipeApi.get(id)])
    options.value = opts
    fill(detail)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function fill(r: RecipeView | null) {
  current.value = r
  Object.assign(form, {
    recipeType: r?.recipeType ?? (route.query.type as RecipeType | undefined) ?? 'PARAMETER',
    materialId: r?.materialId ?? null,
    operationId: r?.operationId ?? null,
    equipmentModelId: r?.equipmentModelId ?? null,
    revision: r?.revision ?? '',
    effectiveDate: r ? r.effectiveDate : today(),
    equipmentRecipeCode: r?.equipmentRecipeCode ?? '',
    targetSolidContent: r?.targetSolidContent ?? null,
    remark: r?.remark ?? '',
  })
  for (const k of Object.keys(values)) delete values[k]
  for (const p of r?.params ?? []) values[p.paramId] = { ...p, remark: p.remark ?? '', special: false }
  params.value.forEach((p) => ensure(p.id))
  materials.value = (r?.materials ?? []).map((m) => ({
    materialId: m.materialId,
    kind: m.kind,
    dryRatio: m.dryRatio,
    solidContent: m.solidContent,
    remark: m.remark,
  }))
  mixingSteps.value = (r?.mixingSteps ?? []).map(({ stepNo: _n, materialCode: _c, ...s }) => s)
  formationSteps.value = (r?.formationSteps ?? []).map(({ stepNo: _n, ...s }) => s)
  saved = snapshot()
}

watch(
  () => form.materialId,
  async (id) => {
    groups.value = []
    if (!id) return
    try {
      groups.value = await recipeApi.operationGroups(id)
    } catch (error) {
      showError(error)
    }
  },
)

// 换了工序：设备型号不是这道工序的就清掉
watch(
  () => form.operationId,
  () => {
    if (form.equipmentModelId && !models.value.some((m) => m.id === form.equipmentModelId)) form.equipmentModelId = null
  },
)

/** 过程特性的范围还空着时，从对应的设定参数带出来 */
function copyRanges() {
  let n = 0
  for (const p of params.value) {
    if (p.paramType !== 'PROCESS' || !p.settingCode) continue
    const setting = params.value.find((s) => s.code === p.settingCode)
    const row = values[p.id]
    const from = setting ? values[setting.id] : undefined
    if (!row || !from || row.lowerLimit !== null || row.upperLimit !== null) continue
    row.lowerLimit = from.lowerLimit
    row.upperLimit = from.upperLimit
    n++
  }
  ElMessage.info(t('recipe.rangesCopied', { n }))
}

async function save(activate = false) {
  const required: Record<string, string> = {}
  if (!form.materialId) required.materialId = t('recipe.productRequired')
  if (!form.operationId) required.operationId = t('recipe.operationRequired')
  if (Object.keys(required).length > 0) {
    errors.value = required
    return
  }
  const bad = filledParams().find((r) => !rangeValid(r))
  if (bad) {
    const p = paramById.value.get(bad.paramId)
    ElMessage.warning(t('process.param.fixRange', { name: p ? uomName(p.names, p.code) : bad.paramId }))
    return
  }
  if (materials.value.some((m) => !m.materialId)) {
    ElMessage.warning(t('recipe.mixing.pickMaterial'))
    return
  }
  saving.value = true
  errors.value = {}
  const body = {
    equipmentModelId: form.equipmentModelId,
    revision: form.revision.trim(),
    effectiveDate: form.effectiveDate,
    equipmentRecipeCode: form.equipmentRecipeCode.trim() || null,
    targetSolidContent: form.recipeType === 'MIXING' ? form.targetSolidContent : null,
    params: filledParams().map((r) => ({
      paramId: r.paramId,
      target: r.target,
      lowerLimit: r.lowerLimit,
      upperLimit: r.upperLimit,
      targetText: r.targetText?.trim() || null,
      remark: r.remark.trim() || null,
    })),
    materials: form.recipeType === 'MIXING' ? materials.value : [],
    mixingSteps: form.recipeType === 'MIXING' ? mixingSteps.value : [],
    formationSteps: form.recipeType === 'FORMATION' ? formationSteps.value : [],
    remark: form.remark.trim() || null,
  }
  try {
    const r = current.value
    let result: RecipeView
    if (r) {
      result = await recipeApi.update(r.id, { ...body, ext: r.ext, version: r.version })
      // 保存已经成功：先按新数据刷新，启用被拒绝时页面上的版本号也是新的
      fill(result)
      if (activate) {
        await recipeApi.activate([r.id])
        result = await recipeApi.get(r.id)
      }
    } else {
      result = await recipeApi.create({
        ...body,
        recipeType: form.recipeType,
        materialId: form.materialId!,
        operationId: form.operationId!,
        ext: {},
        activate,
      })
    }
    showSuccess(t(activate ? 'common.activated' : 'common.saved'))
    fill(result)
    if (!r) router.replace({ name: 'recipe-edit', params: { id: result.id } })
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
    const created = await recipeApi.copy(current.value!.id, revision, productId)
    showSuccess(t('process.copied'))
    await router.push({ name: 'recipe-edit', params: { id: created.id } })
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
      <el-button link @click="router.push({ name: 'recipe' })">← {{ t('process.backToList') }}</el-button>
      <span class="title">{{ title }}</span>
      <template v-if="current">
        <el-tag size="small" effect="plain">{{ t(`recipe.type.${current.recipeType}`) }}</el-tag>
        <DataStatusTag :status="current.status" :missing="current.missing" />
      </template>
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
      :title="t('process.missingHint', { fields: current.missing.map((f) => t(`recipe.missing.${f}`)).join('、') })"
    />

    <el-form label-width="auto" :disabled="readonly" class="basic" @submit.prevent>
      <el-form-item :label="t('recipe.field.type')" required>
        <el-radio-group v-model="form.recipeType" :disabled="!!current" data-test="recipe-type">
          <el-radio-button v-for="x in RECIPE_TYPES" :key="x" :value="x">{{ t(`recipe.type.${x}`) }}</el-radio-button>
        </el-radio-group>
      </el-form-item>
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
      <el-form-item :label="t('process.field.operation')" required :error="errors.operationId">
        <el-select v-model="form.operationId" filterable :disabled="!!current" class="wide" data-test="operation">
          <el-option-group v-for="g in operationChoices" :key="g.label" :label="g.label">
            <el-option v-for="id in g.ids" :key="id" :value="id" :label="operationLabel(id)" />
          </el-option-group>
        </el-select>
        <el-checkbox v-if="!current" v-model="showAll" size="small" class="inline-check">{{ t('process.showAllOperations') }}</el-checkbox>
      </el-form-item>
      <el-form-item :label="t('recipe.field.model')">
        <el-select v-model="form.equipmentModelId" clearable :value-on-clear="null" :placeholder="t('recipe.allModels')" class="wide" data-test="model">
          <el-option
            v-for="m in models"
            :key="m.id"
            :value="m.id"
            :label="`${m.name ?? m.code}（${m.code}）${m.supplierName ? ` · ${m.supplierName}` : ''}${m.status === 'ACTIVE' ? '' : `（${t(`status.${m.status}`)}）`}`"
          />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('process.field.revision')" required :error="errors.revision">
        <el-input v-model="form.revision" maxlength="20" style="width: 120px" data-test="revision" />
      </el-form-item>
      <el-form-item :label="t('process.field.effectiveDate')" required>
        <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DD" style="width: 150px" data-test="effective-date" />
      </el-form-item>
      <el-form-item :label="t('recipe.field.equipmentRecipeCode')">
        <el-input v-model="form.equipmentRecipeCode" maxlength="64" style="width: 160px" data-test="equipment-recipe-code" />
      </el-form-item>
      <el-form-item v-if="form.recipeType === 'MIXING'" :label="t('recipe.field.targetSolidContent')" required>
        <el-input-number v-model="form.targetSolidContent" :min="0" :max="100" :value-on-clear="null" :controls="false" style="width: 100px" data-test="target-solid" />
        <span class="unit">%</span>
      </el-form-item>
      <el-form-item :label="t('process.field.remark')">
        <el-input v-model="form.remark" maxlength="500" style="width: 240px" />
      </el-form-item>
    </el-form>
    <div class="hint">{{ t(`recipe.typeHint.${form.recipeType}`) }}</div>

    <el-tabs v-model="tab">
      <el-tab-pane v-if="tabs.includes('mixing')" :label="t('recipe.tab.mixing')" name="mixing">
        <MixingEditor
          v-model:rows="materials"
          v-model:steps="mixingSteps"
          :materials="options.materials"
          :product-id="form.materialId"
          :target-solid="form.targetSolidContent"
          :readonly="readonly"
        />
      </el-tab-pane>
      <el-tab-pane v-if="tabs.includes('formation')" :label="t('recipe.tab.formation')" name="formation">
        <FormationEditor v-model:steps="formationSteps" :readonly="readonly" />
      </el-tab-pane>
      <el-tab-pane :label="t('recipe.tab.params')" name="params">
        <div class="params-head">
          <span class="hint">{{ form.operationId ? t('recipe.paramHint') : t('recipe.pickOperation') }}</span>
          <span class="spacer" />
          <el-button v-if="!readonly && params.some((p) => p.settingCode)" size="small" @click="copyRanges">{{ t('recipe.copyRanges') }}</el-button>
        </div>
        <ParamTable
          kind="recipe"
          :params="params"
          :rows="rows"
          :special-ids="current ? current.specialParamIds : params.filter((p) => p.special).map((p) => p.id)"
          :readonly="readonly" :empty-text="form.operationId ? undefined : t('recipe.pickOperation')" />
      </el-tab-pane>
    </el-tabs>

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
.inline-check {
  margin-inline-start: 8px;
}
.unit {
  margin-inline-start: 4px;
}
.hint {
  margin-block: -8px 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.params-head {
  display: flex;
  align-items: center;
  margin-block-end: 6px;
}
.params-head .hint {
  margin: 0;
}
</style>
