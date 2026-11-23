<script setup lang="ts">
// 设备批量修改弹窗（2026-11-22 决策）：勾选要改的字段，只改这些字段，其他保持原样；勾选了但留空 = 清空。
// 只放一批设备通常相同的信息（型号、等级、车间、环境区、责任人、部门）；编码、名称、出厂编号这类每台不同，工位用导入改。
// 规则和单台保存一样，有一台不满足就整批不改。新选的只能是启用的。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import { type BatchField, type EquipmentFormOptions, equipmentApi } from '@/api/equipment'
import { dictKey } from '@/stores/dict'
import { showError, showSuccess } from '@/utils/feedback'

const GRADE_DICT = 'masterdata.equipmentGrade'

const props = defineProps<{ ids: string[]; options: EquipmentFormOptions }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const saving = ref(false)
const grades = ref<{ value: string; label: string }[]>([])
const checked = reactive<Record<BatchField, boolean>>({
  MODEL: false,
  GRADE: false,
  WORKSHOP: false,
  ENV_ZONE: false,
  RESPONSIBLE_USER: false,
  DEPARTMENT: false,
})
const values = reactive({
  modelId: null as string | null,
  grade: null as string | null,
  workshopId: null as string | null,
  envZoneId: null as string | null,
  responsibleUserId: null as string | null,
  departmentId: null as string | null,
})

const active = <T extends { status: string }>(list: T[]) => list.filter((x) => x.status === 'ACTIVE')
const fields = computed(() => (Object.keys(checked) as BatchField[]).filter((f) => checked[f]))
/** 勾选了但留空的字段：保存时会清空，提示一下 */
const clearing = computed(() => {
  const value: Record<BatchField, string | null> = {
    MODEL: values.modelId,
    GRADE: values.grade,
    WORKSHOP: values.workshopId,
    ENV_ZONE: values.envZoneId,
    RESPONSIBLE_USER: values.responsibleUserId,
    DEPARTMENT: values.departmentId,
  }
  return fields.value.filter((f) => !value[f])
})

watch(visible, async (open) => {
  if (!open) return
  for (const key of Object.keys(checked) as BatchField[]) checked[key] = false
  for (const key of Object.keys(values) as (keyof typeof values)[]) values[key] = null
  if (grades.value.length === 0) grades.value = await dictApi.options(GRADE_DICT).catch(() => [])
})

async function save() {
  saving.value = true
  try {
    await equipmentApi.batchUpdate({ ids: props.ids, fields: fields.value, ...values })
    showSuccess(t('equipment.batch.done', { count: props.ids.length }))
    visible.value = false
    emit('saved')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('equipment.batch.title', { count: ids.length })" width="620px">
    <el-alert type="info" :closable="false" :title="t('equipment.batch.hint')" class="note" />
    <div class="rows">
      <el-checkbox v-model="checked.MODEL" data-test="batch-MODEL">{{ t('equipment.field.model') }}</el-checkbox>
      <el-select v-model="values.modelId" :disabled="!checked.MODEL" filterable clearable :value-on-clear="null" data-test="batch-model">
        <el-option
          v-for="m in active(options.models)"
          :key="m.id"
          :value="m.id"
          :label="`${m.name ?? m.code}（${m.code}）· ${t(dictKey('masterdata.equipmentCategory', m.category))}`"
        />
      </el-select>

      <el-checkbox v-model="checked.GRADE" data-test="batch-GRADE">{{ t('equipment.field.grade') }}</el-checkbox>
      <el-select v-model="values.grade" :disabled="!checked.GRADE" clearable :value-on-clear="null">
        <el-option v-for="g in grades" :key="g.value" :value="g.value" :label="g.label" />
      </el-select>

      <el-checkbox v-model="checked.WORKSHOP">{{ t('equipment.field.workshop') }}</el-checkbox>
      <el-select v-model="values.workshopId" :disabled="!checked.WORKSHOP" filterable clearable :value-on-clear="null">
        <el-option v-for="w in active(options.workshops)" :key="w.id" :value="w.id" :label="`${w.name}（${w.code}）`" />
      </el-select>

      <el-checkbox v-model="checked.ENV_ZONE">{{ t('equipment.field.envZone') }}</el-checkbox>
      <el-select v-model="values.envZoneId" :disabled="!checked.ENV_ZONE" filterable clearable :value-on-clear="null">
        <el-option v-for="z in active(options.envZones)" :key="z.id" :value="z.id" :label="`${z.name}（${z.code}）`" />
      </el-select>

      <el-checkbox v-model="checked.RESPONSIBLE_USER">{{ t('equipment.field.responsible') }}</el-checkbox>
      <el-select v-model="values.responsibleUserId" :disabled="!checked.RESPONSIBLE_USER" filterable clearable :value-on-clear="null">
        <el-option v-for="u in active(options.users)" :key="u.id" :value="u.id" :label="`${u.name}（${u.code}）`" />
      </el-select>

      <el-checkbox v-model="checked.DEPARTMENT">{{ t('equipment.field.department') }}</el-checkbox>
      <el-select v-model="values.departmentId" :disabled="!checked.DEPARTMENT" filterable clearable :value-on-clear="null">
        <el-option v-for="d in active(options.departments)" :key="d.id" :value="d.id" :label="`${d.name}（${d.code}）`" />
      </el-select>
    </div>
    <el-alert
      v-if="clearing.length > 0"
      type="warning"
      :closable="false"
      class="clearing"
      :title="t('equipment.batch.clearing')"
    />
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="fields.length === 0" data-test="batch-save" @click="save">
        {{ t('common.save') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.note {
  margin-block-end: 16px;
}
.rows {
  display: grid;
  grid-template-columns: 120px 1fr;
  gap: 12px 16px;
  align-items: center;
}
.clearing {
  margin-block-start: 16px;
}
</style>
