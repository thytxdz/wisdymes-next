<script setup lang="ts">
// 选中的人员批量处理：改部门、岗位、固定班组、在职状态、轮换组，或者加同一项资质。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import {
  EMPLOYEE_STATUSES,
  JOB_TITLE_DICT,
  SKILL_LEVELS,
  type BatchField,
  type EmployeeFormOptions,
  type EmployeeStatus,
  employeeApi,
} from '@/api/workforce'
import { uomName } from '@/api/uom'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ ids: string[]; options: EmployeeFormOptions; mode: 'fields' | 'skill' }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ done: [] }>()

const FIELDS: BatchField[] = ['TEAM', 'ROTATION_GROUP', 'DEPARTMENT', 'JOB_TITLE', 'STATUS']

const { t } = useI18n()
const saving = ref(false)
const jobs = ref<{ value: string; label: string }[]>([])
const form = reactive({
  field: 'TEAM' as BatchField,
  departmentId: null as string | null,
  jobTitle: null as string | null,
  teamId: null as string | null,
  status: 'ACTIVE' as EmployeeStatus,
  rotationGroupId: null as string | null,
  operationId: null as string | null,
  level: 2,
  validFrom: null as string | null,
  validTo: null as string | null,
  certificateNo: '',
})
const ready = computed(() => props.mode === 'fields' || !!form.operationId)

watch(visible, async (open) => {
  if (!open) return
  Object.assign(form, {
    field: 'TEAM',
    departmentId: null,
    jobTitle: null,
    teamId: null,
    status: 'ACTIVE',
    rotationGroupId: null,
    operationId: null,
    level: 2,
    validFrom: null,
    validTo: null,
    certificateNo: '',
  })
  if (jobs.value.length === 0) jobs.value = await dictApi.options(JOB_TITLE_DICT).catch(() => [])
})

async function save() {
  saving.value = true
  try {
    if (props.mode === 'skill') {
      await employeeApi.addSkills(props.ids, {
        operationId: form.operationId!,
        level: form.level,
        validFrom: form.validFrom,
        validTo: form.validTo,
        certificateNo: form.certificateNo.trim() || null,
        remark: null,
      })
    } else {
      await employeeApi.batchUpdate({
        ids: props.ids,
        fields: [form.field],
        departmentId: form.departmentId,
        jobTitle: form.jobTitle,
        teamId: form.teamId,
        status: form.status,
        rotationGroupId: form.rotationGroupId,
      })
    }
    showSuccess(t('employee.batchDone', { n: props.ids.length }))
    visible.value = false
    emit('done')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="mode === 'skill' ? t('employee.batchSkillTitle', { n: ids.length }) : t('employee.batchTitle', { n: ids.length })" width="560px">
    <el-form label-width="96px" @submit.prevent>
      <template v-if="mode === 'fields'">
        <el-form-item :label="t('employee.batchField')">
          <el-radio-group v-model="form.field">
            <el-radio v-for="f in FIELDS" :key="f" :value="f">{{ t(`employee.batch.${f}`) }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="t('employee.batchValue')">
          <el-select v-if="form.field === 'TEAM'" v-model="form.teamId" filterable clearable :value-on-clear="null" :placeholder="t('employee.clearValue')" style="width: 100%">
            <el-option v-for="o in options.teams" :key="o.id" :value="o.id" :label="`${o.name ?? o.code}（${o.code}）`" />
          </el-select>
          <el-select v-else-if="form.field === 'ROTATION_GROUP'" v-model="form.rotationGroupId" filterable clearable :value-on-clear="null" :placeholder="t('employee.leaveRotation')" style="width: 100%">
            <el-option v-for="o in options.rotationGroups" :key="o.id" :value="o.id" :label="`${o.name ?? o.code}（${o.code}）`" />
          </el-select>
          <el-select v-else-if="form.field === 'DEPARTMENT'" v-model="form.departmentId" filterable clearable :value-on-clear="null" :placeholder="t('employee.clearValue')" style="width: 100%">
            <el-option v-for="o in options.departments" :key="o.id" :value="o.id" :label="o.name ?? o.code" />
          </el-select>
          <el-select v-else-if="form.field === 'JOB_TITLE'" v-model="form.jobTitle" filterable clearable :value-on-clear="null" :placeholder="t('employee.clearValue')" style="width: 100%">
            <el-option v-for="j in jobs" :key="j.value" :value="j.value" :label="j.label" />
          </el-select>
          <el-radio-group v-else v-model="form.status">
            <el-radio-button v-for="s in EMPLOYEE_STATUSES" :key="s" :value="s">{{ t(`employee.status.${s}`) }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </template>
      <template v-else>
        <el-form-item :label="t('employee.skill.operation')" required>
          <el-select v-model="form.operationId" filterable style="width: 100%" data-test="batch-skill-op">
            <el-option v-for="o in options.operations.filter((x) => x.status !== 'INACTIVE')" :key="o.id" :value="o.id" :label="`${uomName(o.names, o.code)}（${o.code}）`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('employee.skill.level')">
          <el-select v-model="form.level">
            <el-option v-for="l in SKILL_LEVELS" :key="l" :value="l" :label="t(`employee.level.${l}`)" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('employee.skill.validFrom')">
          <el-date-picker v-model="form.validFrom" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item :label="t('employee.skill.validTo')">
          <el-date-picker v-model="form.validTo" type="date" value-format="YYYY-MM-DD" :placeholder="t('employee.longTerm')" />
        </el-form-item>
        <el-form-item :label="t('employee.skill.certificateNo')">
          <el-input v-model="form.certificateNo" maxlength="64" />
        </el-form-item>
        <div class="sub">{{ t('employee.batchSkillHint') }}</div>
      </template>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="!ready" data-test="batch-save" @click="save">{{ t('common.confirm') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
