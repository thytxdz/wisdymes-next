<script setup lang="ts">
// 新建、修改检查计划（2026-11-26）：点检、保养、校验共用；计划 = 对象类别 + 级别（只有保养）+ 周期 + 项目 + 单台例外。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  carePlanApi,
  type AssetType,
  type CareAssetOption,
  type CareKind,
  type CarePlanDetail,
  type PlanItemInput,
  type TargetClassOption,
  type TriggerType,
  type ValueType,
} from '@/api/equipmentOps'
import { dictApi } from '@/api/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ modelValue: boolean; kind: CareKind; editing: CarePlanDetail | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; saved: [] }>()
const { t, d } = useI18n()

interface ItemRow {
  name: string
  method?: string
  standard?: string
  valueType: ValueType
  unit?: string
  lowerLimit?: number
  upperLimit?: number
}
interface OverrideRow {
  assetId: string
  cycleDays?: number
  excluded: boolean
}

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const tab = ref('basic')
const form = reactive({
  code: '',
  name: '' as string | undefined,
  targetType: 'EQUIPMENT' as AssetType,
  targetClassId: undefined as string | undefined,
  level: undefined as string | undefined,
  triggerType: 'CALENDAR' as TriggerType,
  cycleDays: undefined as number | undefined,
  startDate: undefined as string | undefined,
  requireConfirm: false,
  stopRequired: false,
  remark: undefined as string | undefined,
})
const items = ref<ItemRow[]>([])
const overrides = ref<OverrideRow[]>([])
const classes = ref<TargetClassOption[]>([])
const assets = ref<CareAssetOption[]>([])
const levels = ref<{ value: string; label: string }[]>([])
const errors = ref<Record<string, string>>({})
const saving = ref(false)

const isDraft = computed(() => !props.editing || props.editing.plan.status === 'DRAFT')
const targetLocked = computed(() => !isDraft.value)
const VALUE_TYPES: ValueType[] = ['CHECK', 'NUMBER']

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    tab.value = 'basic'
    errors.value = {}
    const e = props.editing
    Object.assign(form, {
      code: e?.plan.code ?? '',
      name: e?.plan.name ?? undefined,
      targetType: e?.plan.targetType ?? 'EQUIPMENT',
      targetClassId: e?.plan.targetClassId ?? undefined,
      level: e?.plan.level ?? undefined,
      triggerType: e?.plan.triggerType ?? (props.kind === 'INSPECTION' ? 'SHIFT' : 'CALENDAR'),
      cycleDays: e?.plan.cycleDays ?? undefined,
      startDate: e?.plan.startDate ?? undefined,
      requireConfirm: e?.plan.requireConfirm ?? props.kind === 'MAINTENANCE',
      stopRequired: e?.plan.stopRequired ?? false,
      remark: e?.plan.remark ?? undefined,
    })
    items.value = (e?.items ?? []).map((i) => ({
      name: i.name,
      method: i.method ?? undefined,
      standard: i.standard ?? undefined,
      valueType: i.valueType,
      unit: i.unit ?? undefined,
      lowerLimit: i.lowerLimit ?? undefined,
      upperLimit: i.upperLimit ?? undefined,
    }))
    overrides.value = (e?.overrides ?? []).map((o) => ({ assetId: o.assetId, cycleDays: o.cycleDays ?? undefined, excluded: o.excluded }))
    await loadClasses()
    if (e?.plan.targetClassId && !classes.value.some((c) => c.id === e.plan.targetClassId)) {
      classes.value.unshift({ id: e.plan.targetClassId, code: e.plan.targetClassCode ?? '', name: e.plan.targetClassName })
    }
    await loadAssets()
    if (props.kind === 'MAINTENANCE' && levels.value.length === 0) {
      try {
        levels.value = await dictApi.options('equipment.maintenanceLevel')
      } catch (error) {
        showError(error)
      }
    }
  },
)

async function loadClasses(keyword?: string) {
  try {
    classes.value = await carePlanApi.classes(form.targetType, keyword)
  } catch (error) {
    showError(error)
  }
}

async function loadAssets() {
  assets.value = []
  if (!form.targetClassId) return
  try {
    assets.value = await carePlanApi.assets(form.targetType, form.targetClassId)
  } catch (error) {
    showError(error)
  }
}

function onTargetTypeChange() {
  form.targetClassId = undefined
  overrides.value = []
  loadClasses()
}

function onClassChange() {
  overrides.value = []
  loadAssets()
}

function addItem() {
  items.value.push({ name: '', valueType: 'CHECK' })
}

function addOverride() {
  overrides.value.push({ assetId: '', excluded: false })
}

async function save(activate: boolean) {
  saving.value = true
  errors.value = {}
  const body = {
    ...form,
    kind: props.kind,
    level: props.kind === 'MAINTENANCE' ? form.level : undefined,
    cycleDays: form.triggerType === 'CALENDAR' ? form.cycleDays : undefined,
    items: items.value.map(
      (i): PlanItemInput => ({
        name: i.name,
        method: i.method,
        standard: i.standard,
        valueType: i.valueType,
        unit: i.valueType === 'NUMBER' ? i.unit : undefined,
        lowerLimit: i.valueType === 'NUMBER' ? i.lowerLimit : undefined,
        upperLimit: i.valueType === 'NUMBER' ? i.upperLimit : undefined,
      }),
    ),
    overrides: overrides.value.filter((o) => o.assetId),
    activate: props.editing ? undefined : activate,
    version: props.editing?.plan.version,
  }
  try {
    if (props.editing) await carePlanApi.update(props.editing.plan.id, body)
    else await carePlanApi.create(body)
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

const assetCode = (id: string) => assets.value.find((a) => a.id === id)?.code ?? id
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="editing ? t('eqops.plan.editTitle') : t(`eqops.plan.create.${kind}`)"
    width="900px"
    top="5vh"
  >
    <el-tabs v-model="tab">
      <el-tab-pane :label="t('eqops.plan.tabBasic')" name="basic">
        <el-form label-width="130px">
          <el-form-item :label="t('eqops.plan.code')" required :error="errors.code">
            <el-input v-model="form.code" maxlength="64" :disabled="!isDraft" data-test="code" />
          </el-form-item>
          <el-form-item :label="t('eqops.plan.name')" :error="errors.name">
            <el-input v-model="form.name" maxlength="200" data-test="name" />
          </el-form-item>
          <el-form-item :label="t('eqops.plan.targetType')" required>
            <el-radio-group v-model="form.targetType" :disabled="targetLocked" @change="onTargetTypeChange">
              <el-radio value="EQUIPMENT">{{ t('eqops.assetType.EQUIPMENT') }}</el-radio>
              <el-radio value="TOOLING">{{ t('eqops.assetType.TOOLING') }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="t(`eqops.plan.targetClassHint.${form.targetType}`)" :error="errors.targetClassId">
            <el-select
              v-model="form.targetClassId"
              filterable
              remote
              :remote-method="loadClasses"
              :disabled="targetLocked"
              class="mid"
              data-test="target-class"
              @change="onClassChange"
            >
              <el-option v-for="c in classes" :key="c.id" :value="c.id" :label="`${c.code} ${c.name ?? ''}`" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="kind === 'MAINTENANCE'" :label="t('eqops.plan.level')" :error="errors.level">
            <el-select v-model="form.level" clearable class="mid" data-test="level">
              <el-option v-for="l in levels" :key="l.value" :value="l.value" :label="l.label" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('eqops.plan.trigger')" required>
            <el-radio-group v-model="form.triggerType">
              <el-radio v-if="kind === 'INSPECTION'" value="SHIFT">{{ t('eqops.plan.triggerName.SHIFT') }}</el-radio>
              <el-radio value="CALENDAR">{{ t('eqops.plan.triggerName.CALENDAR') }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <template v-if="form.triggerType === 'CALENDAR'">
            <el-form-item :label="t('eqops.plan.cycleDays')" :error="errors.cycleDays">
              <el-input-number v-model="form.cycleDays" :min="1" :max="3660" data-test="cycle" />
            </el-form-item>
            <el-form-item :label="t('eqops.plan.startDate')">
              <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" :placeholder="t('eqops.plan.startDateHint')" />
            </el-form-item>
          </template>
          <el-form-item :label="t('eqops.plan.requireConfirm')">
            <el-switch v-model="form.requireConfirm" />
          </el-form-item>
          <el-form-item :label="t('eqops.plan.stopRequired')">
            <el-switch v-model="form.stopRequired" />
          </el-form-item>
          <el-form-item :label="t('eqops.common.remark')">
            <el-input v-model="form.remark" type="textarea" maxlength="500" />
          </el-form-item>
        </el-form>
      </el-tab-pane>

      <el-tab-pane :label="`${t('eqops.plan.tabItems')} (${items.length})`" name="items">
        <div v-if="errors.items" class="danger block">{{ errors.items }}</div>
        <el-table :data="items" border size="small">
          <el-table-column type="index" width="45" />
          <el-table-column :label="t('eqops.plan.item.name')" min-width="140">
            <template #default="{ row }"><el-input v-model="row.name" maxlength="200" /></template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.item.method')" min-width="110">
            <template #default="{ row }"><el-input v-model="row.method" maxlength="200" /></template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.item.standard')" min-width="140">
            <template #default="{ row }"><el-input v-model="row.standard" maxlength="500" /></template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.item.valueType')" width="130">
            <template #default="{ row }">
              <el-select v-model="row.valueType">
                <el-option v-for="v in VALUE_TYPES" :key="v" :value="v" :label="t(`eqops.plan.item.valueTypeName.${v}`)" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.item.unit')" width="80">
            <template #default="{ row }"><el-input v-model="row.unit" :disabled="row.valueType !== 'NUMBER'" maxlength="32" /></template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.item.lower')" width="100">
            <template #default="{ row }">
              <el-input-number v-model="row.lowerLimit" :disabled="row.valueType !== 'NUMBER'" :controls="false" class="wide" />
            </template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.item.upper')" width="100">
            <template #default="{ row }">
              <el-input-number v-model="row.upperLimit" :disabled="row.valueType !== 'NUMBER'" :controls="false" class="wide" />
            </template>
          </el-table-column>
          <el-table-column width="60">
            <template #default="{ $index }">
              <el-button link type="danger" @click="items.splice($index, 1)">{{ t('common.delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button class="block" data-test="add-item" @click="addItem">{{ t('eqops.plan.item.add') }}</el-button>
      </el-tab-pane>

      <el-tab-pane :label="`${t('eqops.plan.tabOverrides')} (${overrides.length})`" name="overrides">
        <el-alert type="info" :closable="false" :title="t('eqops.plan.override.hint')" class="block" />
        <el-table :data="overrides" border size="small">
          <el-table-column :label="t('eqops.plan.override.asset')" min-width="200">
            <template #default="{ row }">
              <el-select v-model="row.assetId" filterable class="wide">
                <el-option v-for="a in assets" :key="a.id" :value="a.id" :label="`${a.code} ${a.name ?? ''}`" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.override.cycleDays')" width="160">
            <template #default="{ row }"><el-input-number v-model="row.cycleDays" :min="1" :max="3660" :disabled="row.excluded" /></template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.override.excluded')" width="90">
            <template #default="{ row }"><el-switch v-model="row.excluded" /></template>
          </el-table-column>
          <el-table-column width="60">
            <template #default="{ $index }">
              <el-button link type="danger" @click="overrides.splice($index, 1)">{{ t('common.delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button class="block" :disabled="!form.targetClassId" @click="addOverride">{{ t('eqops.plan.override.add') }}</el-button>
      </el-tab-pane>

      <el-tab-pane v-if="editing" :label="t('eqops.plan.tabSchedules')" name="schedules">
        <el-empty v-if="editing.schedules.length === 0" :description="t('eqops.plan.schedule.empty')" />
        <el-table v-else :data="editing.schedules" border size="small">
          <el-table-column :label="t('eqops.plan.schedule.asset')">
            <template #default="{ row }">{{ assetCode(row.assetId) || row.assetCode }}</template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.schedule.lastDone')">
            <template #default="{ row }">{{ row.lastDoneAt ? d(new Date(row.lastDoneAt), 'long') : '' }}</template>
          </el-table-column>
          <el-table-column :label="t('eqops.plan.schedule.nextDue')" prop="nextDue" />
        </el-table>
      </el-tab-pane>
    </el-tabs>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <template v-if="editing">
        <el-button type="primary" :loading="saving" data-test="save" @click="save(false)">{{ t('common.save') }}</el-button>
      </template>
      <template v-else>
        <el-button :loading="saving" data-test="save-draft" @click="save(false)">{{ t('eqops.plan.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="save-activate" @click="save(true)">{{ t('eqops.plan.saveActivate') }}</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped src="./eq.css"></style>
