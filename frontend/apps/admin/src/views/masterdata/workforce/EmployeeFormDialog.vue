<script setup lang="ts">
// 人员新建、编辑弹窗（2026-11-22 决策）：基本信息 + 上岗资质两个页签。
// - 人员和登录账号是一套：要登录系统的人选一个账号，操作工可以只填工牌卡号；
// - 固定班组给不轮班的人用；轮班的人在"轮班排班"里加到轮换组；
// - 资质：工序 + 等级 + 有效期，可以从 Excel 粘贴多行。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import {
  EMPLOYEE_STATUSES,
  JOB_TITLE_DICT,
  SKILL_LEVELS,
  type EmployeeFormOptions,
  type EmployeeStatus,
  type EmployeeView,
  type SkillState,
  employeeApi,
} from '@/api/workforce'
import { uomName } from '@/api/uom'
import { type PasteColumn, onGridPaste, optionColumn, skipColumn, textColumn } from '@/components/grid/pasteGrid'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { normalizeDate } from './workforceModel'

const props = defineProps<{ employee: EmployeeView | null; options: EmployeeFormOptions }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

interface SkillRow {
  key: number
  operationId: string | null
  level: number
  validFrom: string | null
  validTo: string | null
  certificateNo: string
  remark: string
  state: SkillState | null
}

const { t } = useI18n()
const isEdit = computed(() => props.employee !== null)
const saving = ref(false)
const tab = ref('basic')
const errors = ref<Record<string, string>>({})
const jobs = ref<{ value: string; label: string }[]>([])
const form = reactive({
  employeeNo: '',
  name: '',
  badgeNo: '',
  departmentId: null as string | null,
  jobTitle: null as string | null,
  phone: '',
  hireDate: null as string | null,
  status: 'ACTIVE' as EmployeeStatus,
  teamId: null as string | null,
  userId: null as string | null,
  remark: '',
})
const skills = ref<SkillRow[]>([])
let nextKey = 1

const operations = computed(() => props.options.operations.filter((o) => o.status !== 'INACTIVE'))
const opLabel = (id: string | null) => {
  const o = props.options.operations.find((x) => x.id === id)
  return o ? `${uomName(o.names, o.code)}（${o.code}）` : ''
}

watch(visible, async (open) => {
  if (!open) return
  errors.value = {}
  tab.value = 'basic'
  const x = props.employee
  Object.assign(form, {
    employeeNo: x?.employeeNo ?? '',
    name: x?.name ?? '',
    badgeNo: x?.badgeNo ?? '',
    departmentId: x?.departmentId ?? null,
    jobTitle: x?.jobTitle ?? null,
    phone: x?.phone ?? '',
    hireDate: x?.hireDate ?? null,
    status: x?.status ?? 'ACTIVE',
    teamId: x?.teamId ?? null,
    userId: x?.userId ?? null,
    remark: x?.remark ?? '',
  })
  skills.value = (x?.skills ?? []).map((s) => ({
    key: nextKey++,
    operationId: s.operationId,
    level: s.level,
    validFrom: s.validFrom,
    validTo: s.validTo,
    certificateNo: s.certificateNo ?? '',
    remark: s.remark ?? '',
    state: s.state,
  }))
  if (jobs.value.length === 0) jobs.value = await dictApi.options(JOB_TITLE_DICT).catch(() => [])
})

function addSkill(): SkillRow {
  skills.value.push({ key: nextKey++, operationId: null, level: 2, validFrom: null, validTo: null, certificateNo: '', remark: '', state: null })
  return skills.value[skills.value.length - 1]!
}

/** 从 Excel 粘贴资质（点一下起始格再粘贴）：工序（编码或名称）、等级（1～4）、开始日期、有效期、证书编号 */
function pasteSkills(event: ClipboardEvent) {
  const date = (set: (r: SkillRow, v: string | null) => void) => (r: SkillRow, v: string) => {
    if (!v.trim()) {
      set(r, null)
      return true
    }
    const d = normalizeDate(v)
    if (!d) return false
    set(r, d)
    return true
  }
  const columns: PasteColumn<SkillRow>[] = [
    optionColumn(
      'operation',
      () => props.options.operations.flatMap((o) => [
        { value: o.id, label: o.code },
        { value: o.id, label: uomName(o.names, o.code) },
      ]),
      (r, v) => (r.operationId = v),
      undefined,
      false,
    ),
    { key: 'level', set: (r, v) => (['1', '2', '3', '4'].includes(v.trim()) ? ((r.level = Number(v.trim())), true) : false) },
    { key: 'validFrom', set: date((r, v) => (r.validFrom = v)) },
    { key: 'validTo', set: date((r, v) => (r.validTo = v)) },
    textColumn('certificateNo', (r, v) => (r.certificateNo = v)),
    skipColumn(),
    skipColumn(),
  ]
  onGridPaste(event, skills.value, columns, addSkill)
}

const statusSuffix = (status: string) => (status === 'ACTIVE' ? '' : `（${t(`status.${status}`)}）`)

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    employeeNo: form.employeeNo.trim(),
    name: form.name.trim(),
    badgeNo: form.badgeNo.trim() || null,
    departmentId: form.departmentId,
    jobTitle: form.jobTitle,
    phone: form.phone.trim() || null,
    hireDate: form.hireDate,
    status: form.status,
    teamId: form.teamId,
    userId: form.userId,
    skills: skills.value
      .filter((s) => s.operationId)
      .map((s) => ({
        operationId: s.operationId!,
        level: s.level,
        validFrom: s.validFrom,
        validTo: s.validTo,
        certificateNo: s.certificateNo.trim() || null,
        remark: s.remark.trim() || null,
      })),
    remark: form.remark.trim() || null,
  }
  try {
    const x = props.employee
    if (x) await employeeApi.update(x.id, { ...body, ext: x.ext, version: x.version })
    else await employeeApi.create({ ...body, ext: {} })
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
  <el-dialog v-model="visible" :title="isEdit ? t('employee.editTitle') : t('employee.createTitle')" width="1000px" top="5vh">
    <el-tabs v-model="tab">
      <el-tab-pane :label="t('employee.tab.basic')" name="basic">
        <el-form label-width="96px" class="grid-form" @submit.prevent="save">
          <el-form-item :label="t('employee.field.employeeNo')" required :error="errors.employeeNo">
            <el-input v-model="form.employeeNo" maxlength="32" data-test="employee-no" />
          </el-form-item>
          <el-form-item :label="t('employee.field.name')" required :error="errors.name">
            <el-input v-model="form.name" maxlength="100" data-test="employee-name" />
          </el-form-item>
          <el-form-item :label="t('employee.field.department')">
            <el-select v-model="form.departmentId" filterable clearable :value-on-clear="null" style="width: 100%">
              <el-option v-for="o in options.departments" :key="o.id" :value="o.id" :label="`${o.name ?? o.code}${statusSuffix(o.status)}`" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('employee.field.jobTitle')">
            <el-select v-model="form.jobTitle" filterable clearable :value-on-clear="null" style="width: 100%">
              <el-option v-for="j in jobs" :key="j.value" :value="j.value" :label="j.label" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('employee.field.team')">
            <el-select v-model="form.teamId" filterable clearable :value-on-clear="null" style="width: 100%" data-test="employee-team">
              <el-option v-for="o in options.teams" :key="o.id" :value="o.id" :label="`${o.name ?? o.code}（${o.code}）${statusSuffix(o.status)}`" />
            </el-select>
            <div class="sub">{{ t('employee.teamHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('employee.field.status')">
            <el-radio-group v-model="form.status">
              <el-radio-button v-for="s in EMPLOYEE_STATUSES" :key="s" :value="s">{{ t(`employee.status.${s}`) }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="t('employee.field.badgeNo')" :error="errors.badgeNo">
            <el-input v-model="form.badgeNo" maxlength="64" :placeholder="t('employee.badgePlaceholder')" />
          </el-form-item>
          <el-form-item :label="t('employee.field.user')" :error="errors.userId">
            <el-select v-model="form.userId" filterable clearable :value-on-clear="null" style="width: 100%" :placeholder="t('employee.userPlaceholder')">
              <el-option v-for="o in options.users" :key="o.id" :value="o.id" :label="`${o.name ?? o.code}（${o.code}）${statusSuffix(o.status)}`" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('employee.field.phone')">
            <el-input v-model="form.phone" maxlength="32" />
          </el-form-item>
          <el-form-item :label="t('employee.field.hireDate')">
            <el-date-picker v-model="form.hireDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="t('employee.field.remark')" class="wide">
            <el-input v-model="form.remark" maxlength="500" />
          </el-form-item>
        </el-form>
      </el-tab-pane>
      <el-tab-pane :label="`${t('employee.tab.skills')}（${skills.filter((s) => s.operationId).length}）`" name="skills">
        <div class="sub skill-hint">{{ t('employee.skillsHint') }}</div>
        <div tabindex="-1" @paste="pasteSkills">
          <el-table :data="skills" row-key="key" border size="small" :empty-text="t('employee.noSkills')" data-test="skill-table">
            <el-table-column :label="t('employee.skill.operation')" min-width="200">
              <template #default="{ row }">
                <el-select v-model="row.operationId" filterable size="small" style="width: 100%">
                  <el-option v-for="o in operations" :key="o.id" :value="o.id" :label="opLabel(o.id)" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column :label="t('employee.skill.level')" width="120">
              <template #default="{ row }">
                <el-select v-model="row.level" size="small">
                  <el-option v-for="l in SKILL_LEVELS" :key="l" :value="l" :label="t(`employee.level.${l}`)" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column :label="t('employee.skill.validFrom')" width="150">
              <template #default="{ row }"><el-date-picker v-model="row.validFrom" type="date" size="small" value-format="YYYY-MM-DD" style="width: 100%" /></template>
            </el-table-column>
            <el-table-column :label="t('employee.skill.validTo')" width="150">
              <template #default="{ row }"><el-date-picker v-model="row.validTo" type="date" size="small" value-format="YYYY-MM-DD" :placeholder="t('employee.longTerm')" style="width: 100%" /></template>
            </el-table-column>
            <el-table-column :label="t('employee.skill.certificateNo')" width="130">
              <template #default="{ row }"><el-input v-model="row.certificateNo" size="small" maxlength="64" /></template>
            </el-table-column>
            <el-table-column :label="t('employee.skill.state')" width="90">
              <template #default="{ row }">
                <el-tag v-if="row.state" size="small" :type="row.state === 'EXPIRED' ? 'danger' : row.state === 'EXPIRING' ? 'warning' : row.state === 'VALID' ? 'success' : 'info'">
                  {{ t(`employee.skillState.${row.state}`) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('common.actions')" width="70">
              <template #default="{ $index }">
                <el-button link type="danger" size="small" @click="skills.splice($index, 1)">{{ t('common.delete') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
        <el-button size="small" class="add-skill" data-test="add-skill" @click="addSkill">{{ t('employee.addSkill') }}</el-button>
      </el-tab-pane>
    </el-tabs>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="save-employee" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.grid-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  column-gap: 16px;
}
.grid-form .wide {
  grid-column: 1 / -1;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
.skill-hint {
  margin-block-end: 8px;
}
.add-skill {
  margin-block-start: 8px;
}
</style>
