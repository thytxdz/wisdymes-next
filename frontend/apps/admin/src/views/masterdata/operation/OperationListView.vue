<script setup lang="ts">
// 工序（2026-11-19 决策）。工序一般几十到两三百道，一次全部取回，查询在浏览器里完成。
// 工序只定义"这一步做什么、有哪些参数"，和产品无关；参数分 4 类，在编辑弹窗的页签里维护。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { PARAM_TYPES, POLARITIES, operationApi, type OperationView } from '@/api/operation'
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
import { dictKey } from '@/stores/dict'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import OperationFormDialog from './OperationFormDialog.vue'
import OperationImportDialog from './OperationImportDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'operation.field.keyword', type: 'text' },
  {
    key: 'polarity',
    label: 'operation.field.polarity',
    type: 'select',
    options: POLARITIES.map((p) => ({ value: p, label: dictKey('masterdata.polarity', p) })),
  },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'operation.field.code', width: 140 },
  { key: 'name', label: 'operation.field.name', width: 180 },
  { key: 'area', label: 'operation.field.area', width: 140 },
  { key: 'polarity', label: 'operation.field.polarity', width: 90 },
  { key: 'flags', label: 'operation.field.flags', width: 160 },
  { key: 'params', label: 'operation.field.params', width: 220 },
  { key: 'sortOrder', label: 'operation.field.sortOrder', width: 90, visible: false },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'remark', label: 'operation.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.operation.create')
const canEdit = session.can('masterdata.operation.edit')
const canDeleteAny = session.can('masterdata.operation.delete')
const canImport = session.can('masterdata.operation.import')
const canExport = session.can('masterdata.operation.export')

const view = useViewSettings('masterdata.operation.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; polarity?: string; status?: DataStatus }>({})
const all = ref<OperationView[]>([])
const loading = ref(false)

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (o) =>
      (!keyword ||
        o.code.toLowerCase().includes(keyword) ||
        Object.values(o.names).some((n) => n.toLowerCase().includes(keyword))) &&
      (!applied.value.polarity || o.polarity === applied.value.polarity) &&
      (!applied.value.status || o.status === applied.value.status),
  )
})

const settingsVisible = ref(false)
const formVisible = ref(false)
const importVisible = ref(false)
const importKind = ref<'operations' | 'params'>('operations')
const editing = ref<OperationView | null>(null)
const selected = ref<OperationView[]>([])
const status = useDataStatusActions(operationApi, () => load())

/** 标志写成文字，例如"报工 · 赋码" */
function flags(o: OperationView): string {
  return [o.reportPoint && t('operation.field.reportPoint'), o.codingPoint && t('operation.field.codingPoint')]
    .filter(Boolean)
    .join(' · ')
}

/** 每类参数和 NG 代码的个数，例如"产品 3 · 过程 5 · NG 4" */
function paramSummary(o: OperationView): string {
  const parts = PARAM_TYPES.filter((p) => o.paramCounts[p]).map((p) => `${t(`operation.paramShort.${p}`)} ${o.paramCounts[p]}`)
  if (o.ngCount > 0) parts.push(`NG ${o.ngCount}`)
  return parts.join(' · ')
}

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await operationApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openForm(operation: OperationView | null) {
  editing.value = operation
  formVisible.value = true
}

function openImport(kind: 'operations' | 'params') {
  importKind.value = kind
  importVisible.value = true
}

async function exportExcel(kind: 'operations' | 'params') {
  try {
    await (kind === 'operations' ? operationApi.exportExcel() : operationApi.exportParams())
  } catch (error) {
    showError(error)
  }
}

async function remove(row: OperationView) {
  try {
    await ElMessageBox.confirm(t('operation.deleteConfirm', { code: row.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await operationApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('operation.hint')" class="note" />
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openForm(null)">
        {{ t('common.create') }}
      </el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((o) => o.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((o) => o.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
      </template>
      <el-dropdown v-if="canImport" data-test="import" @command="openImport">
        <el-button>{{ t('common.import') }}</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="operations">{{ t('operation.import.operations') }}</el-dropdown-item>
            <el-dropdown-item v-if="canEdit" command="params">{{ t('operation.import.params') }}</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-dropdown v-if="canExport" data-test="export" @command="exportExcel">
        <el-button>{{ t('common.export') }}</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="operations">{{ t('operation.import.operations') }}</el-dropdown-item>
            <el-dropdown-item command="params">{{ t('operation.import.params') }}</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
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
      <template #cell-name="{ row }">{{ uomName(row.names, row.code) }}</template>
      <template #cell-area="{ row }">{{ row.areaName ?? row.areaCode ?? '' }}</template>
      <template #cell-polarity="{ row }">
        {{ row.polarity === 'NONE' ? '' : t(dictKey('masterdata.polarity', row.polarity)) }}
      </template>
      <template #cell-flags="{ row }">{{ flags(row) }}</template>
      <template #cell-params="{ row }">{{ paramSummary(row) }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="openForm(row)">
          {{ canEdit ? t('common.edit') : t('operation.viewAction') }}
        </el-button>
        <el-button v-if="canEdit && canActivate(row.status)" link type="success" @click="status.activate([row.id])">
          {{ t('common.activate') }}
        </el-button>
        <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">
          {{ t('common.deactivate') }}
        </el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" @click="remove(row)">
          {{ t('common.delete') }}
        </el-button>
      </template>
    </ListTable>
    <ViewSettingsDialog
      v-model="settingsVisible"
      :fields="view.searchFields.value"
      :defaults="view.defaults.value"
      :columns="view.tableColumns.value"
      :save="view.save"
      :reset="view.reset"
    />
    <OperationFormDialog v-model="formVisible" :operation="editing" :readonly="!canEdit && editing !== null" @saved="load" />
    <OperationImportDialog v-model="importVisible" :kind="importKind" @imported="load" />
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
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
</style>
