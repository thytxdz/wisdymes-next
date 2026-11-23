<script setup lang="ts">
// 设备新建、编辑弹窗（2026-11-21 决策）：基本信息、位置、资产信息三块，可以全屏。
// - 名称、型号是"启用前必填"；厂家、设备类别、能做的工序跟着型号；
// - 位置：生产设备挂工位（只能选型号能做的工序对应的工位，可以多个）；非生产设备填车间、环境区；
// - 资产状态新建时可以选（老设备补录可以直接选"在用"），以后在列表上单独改，会记录。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import {
  ASSET_STATUSES,
  type AssetStatus,
  type EquipmentFormOptions,
  type EquipmentView,
  equipmentApi,
  mountable,
} from '@/api/equipment'
import { uomName } from '@/api/uom'
import { useDialogFullscreen } from '@/components/dialog/useDialogFullscreen'
import { codeEditable } from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const GRADE_DICT = 'masterdata.equipmentGrade'

const props = defineProps<{ equipment: EquipmentView | null; options: EquipmentFormOptions }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const { fullscreen, toggle: toggleFullscreen } = useDialogFullscreen('equipment')
const isEdit = computed(() => props.equipment !== null)
const isDraft = computed(() => codeEditable(props.equipment?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const grades = ref<{ value: string; label: string }[]>([])
const form = reactive({
  code: '',
  name: '',
  modelId: null as string | null,
  grade: null as string | null,
  assetStatus: 'COMMISSIONING' as AssetStatus,
  assetNo: '',
  serialNo: '',
  manufactureDate: null as string | null,
  arrivalDate: null as string | null,
  acceptanceDate: null as string | null,
  stationIds: [] as string[],
  workshopId: null as string | null,
  envZoneId: null as string | null,
  responsibleUserId: null as string | null,
  departmentId: null as string | null,
  remark: '',
})

const model = computed(() => props.options.models.find((m) => m.id === form.modelId))
const currentAsset = computed(() => props.equipment?.assetStatus ?? form.assetStatus)
/** 工位：做型号能做的工序的；已经挂着的也列出来（可能后来停用了） */
const stationChoices = computed(() => {
  const ops = new Set(model.value?.operationIds ?? [])
  const mounted = new Set(props.equipment?.stations.map((s) => s.id) ?? [])
  return props.options.stations.filter(
    (s) => mounted.has(s.id) || (s.status === 'ACTIVE' && !!s.operationId && ops.has(s.operationId)),
  )
})
/** 启用的 + 已经选了的（可能后来停用了） */
const choices = <T extends { id: string; status: string }>(list: T[], selected: string | null | undefined) =>
  list.filter((x) => x.status === 'ACTIVE' || x.id === selected)

watch(visible, async (open) => {
  if (!open) return
  errors.value = {}
  const x = props.equipment
  Object.assign(form, {
    code: x?.code ?? '',
    name: x?.name ?? '',
    modelId: x?.modelId ?? null,
    grade: x?.grade ?? null,
    assetStatus: x?.assetStatus ?? 'COMMISSIONING',
    assetNo: x?.assetNo ?? '',
    serialNo: x?.serialNo ?? '',
    manufactureDate: x?.manufactureDate ?? null,
    arrivalDate: x?.arrivalDate ?? null,
    acceptanceDate: x?.acceptanceDate ?? null,
    stationIds: x?.stations.map((s) => s.id) ?? [],
    workshopId: x?.workshopId ?? null,
    envZoneId: x?.envZoneId ?? null,
    responsibleUserId: x?.responsibleUserId ?? null,
    departmentId: x?.departmentId ?? null,
    remark: x?.remark ?? '',
  })
  if (grades.value.length === 0) grades.value = await dictApi.options(GRADE_DICT).catch(() => [])
})

// 换了型号：去掉新型号做不了的工位
watch(
  () => form.modelId,
  () => {
    const allowed = new Set(stationChoices.value.map((s) => s.id))
    form.stationIds = form.stationIds.filter((id) => allowed.has(id))
  },
)

const suffix = (status: string) => (status === 'ACTIVE' ? '' : `（${t(`status.${status}`)}）`)
const stationLabel = (s: EquipmentFormOptions['stations'][number]) =>
  `${s.lineName} / ${s.name}（${s.code}）· ${uomName(s.operationNames, s.operationCode ?? '')}${suffix(s.status)}`

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code.trim(),
    name: form.name.trim() || null,
    modelId: form.modelId,
    grade: form.grade,
    assetNo: form.assetNo.trim() || null,
    serialNo: form.serialNo.trim() || null,
    manufactureDate: form.manufactureDate,
    arrivalDate: form.arrivalDate,
    acceptanceDate: form.acceptanceDate,
    stationIds: form.stationIds,
    workshopId: form.workshopId,
    envZoneId: form.envZoneId,
    responsibleUserId: form.responsibleUserId,
    departmentId: form.departmentId,
    remark: form.remark.trim() || null,
  }
  try {
    const x = props.equipment
    if (x) await equipmentApi.update(x.id, { ...body, ext: x.ext, version: x.version })
    else await equipmentApi.create({ ...body, assetStatus: form.assetStatus, ext: {}, activate })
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
</script>

<template>
  <el-dialog v-model="visible" width="860px" top="5vh" :fullscreen="fullscreen">
    <template #header>
      <div class="dialog-head">
        <span class="dialog-title">{{ isEdit ? t('equipment.editTitle') : t('equipment.createTitle') }}</span>
        <el-button link data-test="fullscreen" @click="toggleFullscreen">
          {{ t(fullscreen ? 'common.exitFullscreen' : 'common.fullscreen') }}
        </el-button>
      </div>
    </template>
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <div class="section">{{ t('equipment.section.basic') }}</div>
      <div class="grid">
        <el-form-item :label="t('equipment.field.code')" required :error="errors.code">
          <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" data-test="eq-code" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.name')" required :error="errors.name">
          <el-input v-model="form.name" maxlength="200" data-test="eq-name" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.model')" required :error="errors.modelId">
          <el-select v-model="form.modelId" filterable clearable :value-on-clear="null" style="width: 100%" data-test="eq-model">
            <el-option
              v-for="m in choices(options.models, equipment?.modelId)"
              :key="m.id"
              :value="m.id"
              :label="`${m.name ?? m.code}（${m.code}）· ${t(dictKey('masterdata.equipmentCategory', m.category))}${suffix(m.status)}`"
            />
          </el-select>
          <div v-if="model" class="hint">
            {{ t('equipment.modelInfo', { category: t(dictKey('masterdata.equipmentCategory', model.category)), supplier: model.supplierName ?? '—' }) }}
          </div>
        </el-form-item>
        <el-form-item :label="t('equipment.field.grade')" :error="errors.grade">
          <el-select v-model="form.grade" clearable :value-on-clear="null" style="width: 100%">
            <el-option v-for="g in grades" :key="g.value" :value="g.value" :label="g.label" />
            <el-option v-if="form.grade && !grades.some((g) => g.value === form.grade)" :value="form.grade" :label="t(dictKey(GRADE_DICT, form.grade))" />
          </el-select>
        </el-form-item>
      </div>

      <div class="section">{{ t('equipment.section.location') }}</div>
      <el-form-item :label="t('equipment.field.stations')" :error="errors.stationIds">
        <el-select
          v-model="form.stationIds"
          multiple
          filterable
          :disabled="!form.modelId || !mountable(currentAsset)"
          :placeholder="form.modelId ? '' : t('equipment.pickModelFirst')"
          style="width: 100%"
          data-test="eq-stations"
        >
          <el-option v-for="s in stationChoices" :key="s.id" :value="s.id" :label="stationLabel(s)" />
        </el-select>
        <div class="hint">{{ mountable(currentAsset) ? t('equipment.stationsHint') : t('equipment.notMountableHint') }}</div>
      </el-form-item>
      <div class="grid">
        <el-form-item :label="t('equipment.field.workshop')">
          <el-select v-model="form.workshopId" filterable clearable :value-on-clear="null" style="width: 100%">
            <el-option v-for="w in choices(options.workshops, equipment?.workshopId)" :key="w.id" :value="w.id" :label="`${w.name}（${w.code}）${suffix(w.status)}`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('equipment.field.envZone')">
          <el-select v-model="form.envZoneId" filterable clearable :value-on-clear="null" style="width: 100%">
            <el-option v-for="z in choices(options.envZones, equipment?.envZoneId)" :key="z.id" :value="z.id" :label="`${z.name}（${z.code}）${suffix(z.status)}`" />
          </el-select>
        </el-form-item>
      </div>
      <div class="hint place-hint">{{ t('equipment.placeHint') }}</div>

      <div class="section">{{ t('equipment.section.asset') }}</div>
      <div class="grid">
        <el-form-item :label="t('equipment.field.assetStatus')">
          <el-select v-if="!isEdit" v-model="form.assetStatus" style="width: 100%" data-test="eq-asset-status">
            <el-option v-for="s in ASSET_STATUSES" :key="s" :value="s" :label="t(dictKey('masterdata.assetStatus', s))" />
          </el-select>
          <span v-else>{{ t(dictKey('masterdata.assetStatus', currentAsset)) }}<span class="hint inline">{{ t('equipment.assetEditHint') }}</span></span>
        </el-form-item>
        <el-form-item :label="t('equipment.field.assetNo')">
          <el-input v-model="form.assetNo" maxlength="64" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.serialNo')">
          <el-input v-model="form.serialNo" maxlength="64" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.manufactureDate')">
          <el-date-picker v-model="form.manufactureDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.arrivalDate')">
          <el-date-picker v-model="form.arrivalDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.acceptanceDate')">
          <el-date-picker v-model="form.acceptanceDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item :label="t('equipment.field.responsible')">
          <el-select v-model="form.responsibleUserId" filterable clearable :value-on-clear="null" style="width: 100%">
            <el-option v-for="u in choices(options.users, equipment?.responsibleUserId)" :key="u.id" :value="u.id" :label="`${u.name}（${u.code}）${suffix(u.status)}`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('equipment.field.department')">
          <el-select v-model="form.departmentId" filterable clearable :value-on-clear="null" style="width: 100%">
            <el-option v-for="d in choices(options.departments, equipment?.departmentId)" :key="d.id" :value="d.id" :label="`${d.name}（${d.code}）${suffix(d.status)}`" />
          </el-select>
        </el-form-item>
      </div>
      <el-form-item :label="t('equipment.field.remark')">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="isEdit" type="primary" :loading="saving" @click="save()">{{ t('common.save') }}</el-button>
      <template v-else>
        <el-button :loading="saving" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="eq-save-activate" @click="save(true)">{{ t('common.saveAndActivate') }}</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-inline-end: 24px;
}
.dialog-title {
  flex: 1;
  font-size: 18px;
  line-height: 24px;
}
.draft-hint {
  margin-block-end: 12px;
}
.section {
  margin-block: 4px 10px;
  font-weight: 600;
}
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  column-gap: 16px;
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.hint.inline {
  inline-size: auto;
  margin-inline-start: 8px;
}
.place-hint {
  margin-block: -10px 12px;
  padding-inline-start: 110px;
}
</style>
