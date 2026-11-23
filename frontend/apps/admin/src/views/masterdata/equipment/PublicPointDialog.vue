<script setup lang="ts">
// 公共上料点：几台设备共用一个上料点（例如集中供料罐）。先选工序，设备下拉只列型号能做这道工序的设备；
// 选了产线时只列挂在这条产线上的设备。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { type Allowed, type FeedingPointView, type FpFormOptions, feedingPointApi } from '@/api/feedingPoint'
import { uomName } from '@/api/uom'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import AllowedSelect from './AllowedSelect.vue'

const props = defineProps<{ point: FeedingPointView | null; options: FpFormOptions }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({
  code: '',
  name: '',
  operationId: null as string | null,
  lineId: null as string | null,
  equipmentIds: [] as string[],
  allowed: [] as Allowed[],
  remark: '',
})

const equipmentChoices = computed(() =>
  props.options.equipment.filter(
    (e) =>
      (!form.operationId || e.operationIds.includes(form.operationId)) &&
      (!form.lineId || e.lineIds.includes(form.lineId)),
  ),
)

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const p = props.point
  Object.assign(form, {
    code: p?.code ?? '',
    name: p?.name ?? '',
    operationId: p?.operationId ?? null,
    lineId: p?.lineId ?? null,
    equipmentIds: p?.equipment.map((e) => e.id) ?? [],
    allowed: (p?.allowed ?? []).map((a) => ({ materialId: a.materialId, materialGroupId: a.materialGroupId })),
    remark: p?.remark ?? '',
  })
})

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code.trim(),
    name: form.name.trim(),
    operationId: form.operationId,
    lineId: form.lineId,
    equipmentIds: form.equipmentIds,
    allowed: form.allowed,
    remark: form.remark.trim() || null,
  }
  try {
    const p = props.point
    if (p) await feedingPointApi.update(p.id, { ...body, version: p.version })
    else await feedingPointApi.create(body)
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
  <el-dialog v-model="visible" :title="point ? t('feedingPoint.editPublic') : t('feedingPoint.createPublic')" width="640px">
    <el-form label-width="96px" @submit.prevent="save">
      <el-form-item :label="t('feedingPoint.field.code')" required :error="errors.code">
        <el-input v-model="form.code" maxlength="100" data-test="fp-code" />
      </el-form-item>
      <el-form-item :label="t('feedingPoint.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" :placeholder="t('feedingPoint.publicNamePlaceholder')" data-test="fp-name" />
      </el-form-item>
      <el-form-item :label="t('feedingPoint.field.operation')" required :error="errors.operationId">
        <el-select v-model="form.operationId" filterable style="width: 100%" data-test="fp-operation">
          <el-option v-for="o in options.operations.filter((x) => x.status !== 'INACTIVE')" :key="o.id" :value="o.id" :label="`${uomName(o.names, o.code)}（${o.code}）`" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('feedingPoint.field.line')">
        <el-select v-model="form.lineId" filterable clearable :value-on-clear="null" :placeholder="t('feedingPoint.anyLine')" style="width: 100%">
          <el-option v-for="l in options.lines" :key="l.id" :value="l.id" :label="`${l.name ?? l.code}（${l.code}）`" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('feedingPoint.field.equipment')" required :error="errors.equipmentIds">
        <el-select v-model="form.equipmentIds" multiple filterable style="width: 100%" data-test="fp-equipment">
          <el-option v-for="e in equipmentChoices" :key="e.id" :value="e.id" :label="`${e.name ?? e.code}（${e.code}）`" />
        </el-select>
        <div class="sub">{{ t('feedingPoint.equipmentHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('feedingPoint.field.allowed')">
        <AllowedSelect v-model="form.allowed" :materials="options.materials" :groups="options.materialGroups" />
        <div class="sub">{{ t('feedingPoint.allowedHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('feedingPoint.field.remark')">
        <el-input v-model="form.remark" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="fp-save" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
