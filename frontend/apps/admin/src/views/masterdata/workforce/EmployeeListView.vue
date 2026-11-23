<script setup lang="ts">
// 人员（2026-11-22 决策）：人员和登录账号是一套，账号可选；上岗资质 = 工序 + 等级 + 有效期。
// 操作便捷：
// - 从 Excel 粘贴批量新增、更新（按工号匹配，空着的格子不改）；
// - 选中多人批量改班组、轮换组、部门、岗位、在职状态，或者批量加同一项资质；
// - 快速筛选：按今天的班组、部门、资质状态（已过期、快到期）；
// - "工序资质要求"里设哪些工序必须有资质、提前几天提醒。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  type EmployeeFormOptions,
  type EmployeeView,
  type ImportEmployeeRow,
  type SkillView,
  JOB_TITLE_DICT,
  employeeApi,
} from '@/api/workforce'
import { uomName } from '@/api/uom'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { dictKey } from '@/stores/dict'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import EmployeeBatchDialog from './EmployeeBatchDialog.vue'
import EmployeeFormDialog from './EmployeeFormDialog.vue'
import PasteImportDialog from './PasteImportDialog.vue'
import SkillRulesDialog from './SkillRulesDialog.vue'
import { parsePastedEmployees } from './workforceModel'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'employee.field.keyword', type: 'text' },
  {
    key: 'status',
    label: 'employee.field.status',
    type: 'select',
    options: [
      { value: 'ACTIVE', label: 'employee.status.ACTIVE' },
      { value: 'LEFT', label: 'employee.status.LEFT' },
    ],
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'employeeNo', label: 'employee.field.employeeNo', width: 110 },
  { key: 'name', label: 'employee.field.name', width: 100 },
  { key: 'todayTeam', label: 'employee.field.todayTeam', width: 150 },
  { key: 'rotationGroup', label: 'employee.field.rotationGroup', width: 120 },
  { key: 'department', label: 'employee.field.department', width: 130 },
  { key: 'jobTitle', label: 'employee.field.jobTitle', width: 100 },
  { key: 'skills', label: 'employee.field.skills', width: 260 },
  { key: 'badgeNo', label: 'employee.field.badgeNo', width: 110, visible: false },
  { key: 'username', label: 'employee.field.user', width: 110 },
  { key: 'phone', label: 'employee.field.phone', width: 120, visible: false },
  { key: 'hireDate', label: 'employee.field.hireDate', width: 110, visible: false },
  { key: 'status', label: 'employee.field.status', width: 80 },
]

const { t } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.employee.create')
const canEdit = session.can('masterdata.employee.edit')
const canDeleteAny = session.can('masterdata.employee.delete')
const canImport = session.can('masterdata.employee.import')

const view = useViewSettings('masterdata.employee.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; status?: string }>({})
const all = ref<EmployeeView[]>([])
const options = ref<EmployeeFormOptions>({ departments: [], teams: [], users: [], operations: [], rotationGroups: [] })
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<EmployeeView[]>([])
const dialogVisible = ref(false)
const importVisible = ref(false)
const batchVisible = ref(false)
const batchMode = ref<'fields' | 'skill'>('fields')
const rulesVisible = ref(false)
const editing = ref<EmployeeView | null>(null)
/** 快速筛选 */
const teamFilter = ref<string | null>(null)
const departmentFilter = ref<string | null>(null)
const skillFilter = ref<'' | 'EXPIRED' | 'EXPIRING' | 'NONE'>('')

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (x) =>
      (!keyword || [x.employeeNo, x.name, x.badgeNo, x.username, x.phone].some((s) => s?.toLowerCase().includes(keyword))) &&
      (!applied.value.status || x.status === applied.value.status) &&
      (!teamFilter.value || (teamFilter.value === '-' ? !x.todayTeamId : x.todayTeamId === teamFilter.value)) &&
      (!departmentFilter.value || x.departmentId === departmentFilter.value) &&
      (skillFilter.value === '' ||
        (skillFilter.value === 'EXPIRED' && x.expiredSkills > 0) ||
        (skillFilter.value === 'EXPIRING' && x.expiringSkills > 0) ||
        (skillFilter.value === 'NONE' && x.skills.length === 0)),
  )
})
const counts = computed(() => ({
  expired: all.value.filter((x) => x.status === 'ACTIVE' && x.expiredSkills > 0).length,
  expiring: all.value.filter((x) => x.status === 'ACTIVE' && x.expiringSkills > 0).length,
}))

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, { status: 'ACTIVE' }, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    const [list, opts] = await Promise.all([employeeApi.list(), employeeApi.formOptions()])
    all.value = list
    options.value = opts
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openDialog(row: EmployeeView | null) {
  editing.value = row
  dialogVisible.value = true
}

function openBatch(mode: 'fields' | 'skill') {
  batchMode.value = mode
  batchVisible.value = true
}

async function remove(row: EmployeeView) {
  try {
    await ElMessageBox.confirm(t('employee.deleteConfirm', { name: `${row.name}（${row.employeeNo}）` }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await employeeApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

const skillLabel = (s: SkillView) => `${uomName(s.operationNames, s.operationCode ?? '')} ${t(`employee.levelShort.${s.level}`)}`
const skillType = (s: SkillView) =>
  s.state === 'EXPIRED' ? 'danger' : s.state === 'EXPIRING' ? 'warning' : s.state === 'NOT_STARTED' ? 'info' : 'success'

const IMPORT_COLUMNS: { key: keyof ImportEmployeeRow; label: string }[] = [
  { key: 'employeeNo', label: 'employee.field.employeeNo' },
  { key: 'name', label: 'employee.field.name' },
  { key: 'badgeNo', label: 'employee.field.badgeNo' },
  { key: 'department', label: 'employee.import.department' },
  { key: 'jobTitle', label: 'employee.field.jobTitle' },
  { key: 'phone', label: 'employee.field.phone' },
  { key: 'hireDate', label: 'employee.field.hireDate' },
  { key: 'team', label: 'employee.import.team' },
  { key: 'username', label: 'employee.field.user' },
  { key: 'remark', label: 'employee.field.remark' },
]
const importColumns = computed(() => IMPORT_COLUMNS.map((c) => ({ key: c.key, label: t(c.label) })))

onMounted(async () => {
  await view.load()
  applyDefaults()
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('employee.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="applied = { ...query }" @reset="applyDefaults" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openDialog(null)">{{ t('common.create') }}</el-button>
      <el-button v-if="canImport" data-test="import" @click="importVisible = true">{{ t('employee.pasteImport') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" data-test="batch" @click="openBatch('fields')">{{ t('employee.batchButton') }}</el-button>
        <el-button :disabled="selected.length === 0" data-test="batch-skill" @click="openBatch('skill')">{{ t('employee.batchSkillButton') }}</el-button>
      </template>
      <el-button data-test="rules" @click="rulesVisible = true">{{ t('employee.rulesButton') }}</el-button>
    </div>
    <div class="filters">
      <el-select v-model="teamFilter" clearable :value-on-clear="null" :placeholder="t('employee.filterTeam')" size="small" style="width: 180px">
        <el-option value="-" :label="t('employee.noTeamToday')" />
        <el-option v-for="o in options.teams" :key="o.id" :value="o.id" :label="o.name ?? o.code" />
      </el-select>
      <el-select v-model="departmentFilter" clearable :value-on-clear="null" :placeholder="t('employee.filterDepartment')" size="small" style="width: 180px">
        <el-option v-for="o in options.departments" :key="o.id" :value="o.id" :label="o.name ?? o.code" />
      </el-select>
      <el-radio-group v-model="skillFilter" size="small">
        <el-radio-button value="">{{ t('employee.skillAll') }}</el-radio-button>
        <el-radio-button value="EXPIRED">{{ t('employee.skillExpired', { n: counts.expired }) }}</el-radio-button>
        <el-radio-button value="EXPIRING">{{ t('employee.skillExpiring', { n: counts.expiring }) }}</el-radio-button>
        <el-radio-button value="NONE">{{ t('employee.skillNone') }}</el-radio-button>
      </el-radio-group>
      <span class="sub">{{ t('employee.total', { n: rows.length }) }}</span>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="130"
      :selectable="canEdit"
      row-key="id"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-todayTeam="{ row }">
        <span v-if="row.todayTeamId">{{ row.todayTeamName }}</span>
        <span v-else-if="row.todaySource" class="sub">{{ t('employee.rest') }}</span>
        <el-tag v-if="row.todaySource && row.todaySource !== 'FIXED'" size="small" :type="row.todaySource === 'ADJUST' ? 'warning' : 'info'" class="source">
          {{ t(`employee.source.${row.todaySource}`) }}
        </el-tag>
      </template>
      <template #cell-rotationGroup="{ row }">{{ row.rotationGroupName ?? '' }}</template>
      <template #cell-department="{ row }">{{ row.departmentName ?? '' }}</template>
      <template #cell-jobTitle="{ row }">{{ row.jobTitle ? t(dictKey(JOB_TITLE_DICT, row.jobTitle)) : '' }}</template>
      <template #cell-skills="{ row }">
        <div class="tags">
          <el-tag v-for="s in row.skills" :key="s.operationId" size="small" :type="skillType(s)" :title="s.validTo ? t('employee.validTo', { date: s.validTo }) : t('employee.longTerm')">
            {{ skillLabel(s) }}
          </el-tag>
        </div>
      </template>
      <template #cell-username="{ row }">{{ row.username ?? '' }}</template>
      <template #cell-status="{ row }">
        <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ t(`employee.status.${row.status}`) }}</el-tag>
      </template>
      <template #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="openDialog(row)">{{ t('common.edit') }}</el-button>
        <el-button v-if="canDeleteAny" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
      </template>
    </ListTable>
    <EmployeeFormDialog v-model="dialogVisible" :employee="editing" :options="options" @saved="load" />
    <EmployeeBatchDialog v-model="batchVisible" :ids="selected.map((x) => x.id)" :options="options" :mode="batchMode" @done="load" />
    <SkillRulesDialog v-model="rulesVisible" :operations="options.operations" :can-edit="canEdit" />
    <PasteImportDialog
      v-model="importVisible"
      :title="t('employee.importTitle')"
      :hint="t('employee.importHint')"
      :columns="importColumns"
      :parse="parsePastedEmployees"
      :submit="employeeApi.importRows"
      @done="load"
    />
    <ViewSettingsDialog
      v-model="settingsVisible"
      :fields="view.searchFields.value"
      :defaults="view.defaults.value"
      :columns="view.tableColumns.value"
      :save="view.save"
      :reset="view.reset"
    />
  </el-card>
</template>

<style scoped>
.note,
.toolbar,
.filters {
  margin-block-end: 12px;
}
.toolbar,
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.source {
  margin-inline-start: 4px;
}
</style>
