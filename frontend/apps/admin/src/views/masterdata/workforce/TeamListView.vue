<script setup lang="ts">
// 班组列表（2026-11-22 决策）：班组 = 工序组合 + 固定班次。一次全部取回，查询在浏览器里完成。
// "快速生成"：同一组工序给每个班次各建一个班组；"今天人数"点开能看到今天在这个班组的人。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { type OperationRef, type TeamFormOptions, type TeamView, teamApi } from '@/api/workforce'
import { uomName } from '@/api/uom'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import {
  canActivate,
  canDeactivate,
  canDelete,
  statusSearchField,
  useDataStatusActions,
  type DataStatus,
} from '@/components/status/dataStatus'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import TeamFormDialog from './TeamFormDialog.vue'
import TeamGenerateDialog from './TeamGenerateDialog.vue'

const SEARCH_FIELDS: SearchField[] = [{ key: 'keyword', label: 'team.field.keyword', type: 'text' }, statusSearchField()]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'team.field.code', width: 140 },
  { key: 'name', label: 'team.field.name', width: 160 },
  { key: 'shift', label: 'team.field.shift', width: 100 },
  { key: 'memberCount', label: 'team.field.memberCount', width: 90 },
  { key: 'leader', label: 'team.field.leader', width: 110 },
  { key: 'status', label: 'common.status', width: 110 },
  { key: 'operations', label: 'team.field.operations', width: 320 },
  { key: 'lines', label: 'team.field.lines', width: 160 },
  { key: 'remark', label: 'team.field.remark', width: 200, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.team.create')
const canEdit = session.can('masterdata.team.edit')
const canDeleteAny = session.can('masterdata.team.delete')

const view = useViewSettings('masterdata.team.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; status?: DataStatus }>({})
const all = ref<TeamView[]>([])
const options = ref<TeamFormOptions>({ shifts: [], operations: [], lines: [], employees: [] })
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<TeamView[]>([])
const dialogVisible = ref(false)
const generateVisible = ref(false)
const editing = ref<TeamView | null>(null)
const shiftFilter = ref<string | null>(null)
const status = useDataStatusActions(teamApi, () => load())

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (x) =>
      (!keyword ||
        [x.code, x.name, x.leaderName, ...x.operations.map((o) => o.code), ...x.operations.map((o) => uomName(o.names, o.code))].some(
          (s) => s?.toLowerCase().includes(keyword),
        )) &&
      (!applied.value.status || x.status === applied.value.status) &&
      (!shiftFilter.value || x.shiftId === shiftFilter.value),
  )
})
/** 按班次过滤的按钮：只列出班组用到的班次 */
const shiftTabs = computed(() => {
  const seen = new Map<string, { id: string; name: string; color: string | null; count: number }>()
  for (const x of all.value) {
    if (!x.shiftId) continue
    const s = seen.get(x.shiftId) ?? { id: x.shiftId, name: x.shiftName ?? '', color: x.shiftColor, count: 0 }
    s.count++
    seen.set(x.shiftId, s)
  }
  return [...seen.values()]
})

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await teamApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function ensureOptions() {
  options.value = await teamApi.formOptions()
}

async function openDialog(row: TeamView | null) {
  try {
    await ensureOptions()
    editing.value = row ? await teamApi.get(row.id) : null
    dialogVisible.value = true
  } catch (error) {
    showError(error)
  }
}

async function openGenerate() {
  try {
    await ensureOptions()
    generateVisible.value = true
  } catch (error) {
    showError(error)
  }
}

/** 点"今天人数"看成员 */
const membersOf = ref<Record<string, TeamView>>({})
async function loadMembers(row: TeamView) {
  if (membersOf.value[row.id]) return
  try {
    membersOf.value = { ...membersOf.value, [row.id]: await teamApi.get(row.id) }
  } catch (error) {
    showError(error)
  }
}

async function remove(row: TeamView) {
  try {
    await ElMessageBox.confirm(t('team.deleteConfirm', { name: row.name ?? row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await teamApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(async () => {
  await view.load()
  applyDefaults()
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('team.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="applied = { ...query }" @reset="applyDefaults" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openDialog(null)">{{ t('common.create') }}</el-button>
      <el-button v-if="canCreate" data-test="generate" @click="openGenerate">{{ t('team.generate') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">{{ t('common.batchActivate') }}</el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">{{ t('common.batchDeactivate') }}</el-button>
      </template>
      <span class="spacer" />
      <el-radio-group v-if="shiftTabs.length > 1" v-model="shiftFilter" size="small">
        <el-radio-button :value="null">{{ t('team.allShifts') }}</el-radio-button>
        <el-radio-button v-for="s in shiftTabs" :key="s.id" :value="s.id">
          <i class="dot" :style="{ background: s.color ?? '#8A96A3' }" />{{ s.name }}（{{ s.count }}）
        </el-radio-button>
      </el-radio-group>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="200"
      :selectable="canEdit"
      row-key="id"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-shift="{ row }">
        <span v-if="row.shiftId"><i class="dot" :style="{ background: row.shiftColor ?? '#8A96A3' }" />{{ row.shiftName }}</span>
      </template>
      <template #cell-operations="{ row }">{{ row.operations.map((o: OperationRef) => uomName(o.names, o.code)).join('、') }}</template>
      <template #cell-lines="{ row }">
        <span v-if="row.lines.length === 0" class="sub">{{ t('team.allLines') }}</span>
        <span v-else>{{ row.lines.map((l: { name: string | null; code: string }) => l.name ?? l.code).join('、') }}</span>
      </template>
      <template #cell-leader="{ row }">{{ row.leaderName ?? '' }}</template>
      <template #cell-memberCount="{ row }">
        <el-popover trigger="click" width="280" @show="loadMembers(row)">
          <template #reference>
            <el-button link type="primary" data-test="member-count">{{ row.memberCount }}</el-button>
          </template>
          <div class="sub">{{ t('team.todayMembers') }}</div>
          <div class="members">
            <el-tag v-for="m in membersOf[row.id]?.members ?? []" :key="m.id" size="small" type="info">{{ m.name }}</el-tag>
            <span v-if="(membersOf[row.id]?.members ?? []).length === 0" class="sub">{{ t('team.noMembers') }}</span>
          </div>
        </el-popover>
      </template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="openDialog(row)">{{ t('common.edit') }}</el-button>
        <el-button v-if="canEdit && canActivate(row.status)" link type="success" @click="status.activate([row.id])">{{ t('common.activate') }}</el-button>
        <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">{{ t('common.deactivate') }}</el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
      </template>
    </ListTable>
    <TeamFormDialog v-model="dialogVisible" :team="editing" :options="options" @saved="load" />
    <TeamGenerateDialog v-model="generateVisible" :options="options" @saved="load" />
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
.toolbar {
  margin-block-end: 12px;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.spacer {
  flex: 1;
}
.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-inline-end: 4px;
  border-radius: 50%;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.members {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-block-start: 6px;
}
</style>
