<script setup lang="ts">
// 设备台账列表（2026-11-21 决策，第 1 批）。一次全部取回，查询在浏览器里完成。
// 位置：生产设备显示挂的工位（产线 / 工位），非生产设备显示车间、环境区；资产状态单独改，会记录。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ASSET_STATUSES, type AssetStatus, type EquipmentFormOptions, type EquipmentView, equipmentApi } from '@/api/equipment'
import { EQUIPMENT_CATEGORIES, type EquipmentCategory } from '@/api/equipmentModel'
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
import EquipmentAssetDialog from './EquipmentAssetDialog.vue'
import EquipmentBatchDialog from './EquipmentBatchDialog.vue'
import EquipmentFormDialog from './EquipmentFormDialog.vue'
import EquipmentImportDialog from './EquipmentImportDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'equipment.field.keyword', type: 'text' },
  {
    key: 'assetStatus',
    label: 'equipment.field.assetStatus',
    type: 'select',
    options: ASSET_STATUSES.map((s) => ({ value: s, label: dictKey('masterdata.assetStatus', s) })),
  },
  {
    key: 'category',
    label: 'equipmentModel.field.category',
    type: 'select',
    options: EQUIPMENT_CATEGORIES.map((c) => ({ value: c, label: dictKey('masterdata.equipmentCategory', c) })),
  },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'equipment.field.code', width: 140 },
  { key: 'name', label: 'equipment.field.name', width: 180 },
  { key: 'model', label: 'equipment.field.model', width: 180 },
  { key: 'category', label: 'equipmentModel.field.category', width: 100 },
  { key: 'location', label: 'equipment.field.location', width: 240 },
  { key: 'assetStatus', label: 'equipment.field.assetStatus', width: 100 },
  { key: 'grade', label: 'equipment.field.grade', width: 100 },
  { key: 'supplierName', label: 'equipmentModel.field.supplier', width: 150, visible: false },
  { key: 'assetNo', label: 'equipment.field.assetNo', width: 130, visible: false },
  { key: 'serialNo', label: 'equipment.field.serialNo', width: 130, visible: false },
  { key: 'responsibleUserName', label: 'equipment.field.responsible', width: 110, visible: false },
  { key: 'departmentName', label: 'equipment.field.department', width: 130, visible: false },
  { key: 'status', label: 'common.status', width: 120 },
  { key: 'updatedAt', label: 'common.updatedAt', width: 160, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.equipment.create')
const canEdit = session.can('masterdata.equipment.edit')
const canDeleteAny = session.can('masterdata.equipment.delete')
const canImport = session.can('masterdata.equipment.import')
const canExport = session.can('masterdata.equipment.export')

const view = useViewSettings('masterdata.equipment.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; assetStatus?: AssetStatus; category?: EquipmentCategory; status?: DataStatus }>({})
const all = ref<EquipmentView[]>([])
const options = ref<EquipmentFormOptions>({ models: [], stations: [], workshops: [], envZones: [], users: [], departments: [] })
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<EquipmentView[]>([])
const dialogVisible = ref(false)
const assetVisible = ref(false)
const importVisible = ref(false)
const batchVisible = ref(false)
const exporting = ref(false)
const editing = ref<EquipmentView | null>(null)
const status = useDataStatusActions(equipmentApi, () => load())

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  const a = applied.value
  return all.value.filter(
    (x) =>
      (!keyword ||
        [x.code, x.name, x.modelCode, x.modelName, x.assetNo, x.serialNo, ...x.stations.map((s) => s.code)].some((v) =>
          v?.toLowerCase().includes(keyword),
        )) &&
      (!a.assetStatus || x.assetStatus === a.assetStatus) &&
      (!a.category || x.category === a.category) &&
      (!a.status || x.status === a.status),
  )
})

/** 位置：挂的工位（产线 / 工位），否则车间、环境区 */
function location(x: EquipmentView): string {
  if (x.stations.length > 0) return x.stations.map((s) => `${s.lineName} / ${s.name}`).join('、')
  return [x.workshopName, x.envZoneName].filter(Boolean).join(' · ')
}

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await equipmentApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function openDialog(row: EquipmentView | null) {
  try {
    options.value = await equipmentApi.formOptions()
  } catch (error) {
    showError(error)
    return
  }
  editing.value = row
  dialogVisible.value = true
}

async function openBatch() {
  try {
    options.value = await equipmentApi.formOptions()
  } catch (error) {
    showError(error)
    return
  }
  batchVisible.value = true
}

async function exportExcel() {
  exporting.value = true
  try {
    await equipmentApi.exportExcel()
  } catch (error) {
    showError(error)
  } finally {
    exporting.value = false
  }
}

function openAsset(row: EquipmentView) {
  editing.value = row
  assetVisible.value = true
}

async function remove(row: EquipmentView) {
  try {
    await ElMessageBox.confirm(t('equipment.deleteConfirm', { name: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await equipmentApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

const assetType = (s: AssetStatus) =>
  s === 'IN_USE' ? 'success' : s === 'COMMISSIONING' ? 'primary' : s === 'IDLE' ? 'warning' : 'info'

onMounted(async () => {
  await view.load()
  applyDefaults()
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('equipment.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="applied = { ...query }" @reset="applyDefaults" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openDialog(null)">{{ t('common.create') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">{{ t('common.batchActivate') }}</el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">{{ t('common.batchDeactivate') }}</el-button>
        <el-button :disabled="selected.length === 0" data-test="batch-edit" @click="openBatch">{{ t('equipment.batch.action') }}</el-button>
      </template>
      <el-button v-if="canImport" data-test="import" @click="importVisible = true">{{ t('common.import') }}</el-button>
      <el-button v-if="canExport" :loading="exporting" data-test="export" @click="exportExcel">{{ t('common.export') }}</el-button>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="250"
      :selectable="canEdit"
      row-key="id"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-model="{ row }">{{ row.modelId ? `${row.modelName ?? row.modelCode}（${row.modelCode}）` : '' }}</template>
      <template #cell-category="{ row }">{{ row.category ? t(dictKey('masterdata.equipmentCategory', row.category)) : '' }}</template>
      <template #cell-location="{ row }">{{ location(row) }}</template>
      <template #cell-assetStatus="{ row }">
        <el-tag size="small" effect="plain" :type="assetType(row.assetStatus)">{{ t(dictKey('masterdata.assetStatus', row.assetStatus)) }}</el-tag>
      </template>
      <template #cell-grade="{ row }">{{ row.grade ? t(dictKey('masterdata.equipmentGrade', row.grade)) : '' }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="openDialog(row)">{{ t('common.edit') }}</el-button>
        <el-button link type="primary" data-test="asset" @click="openAsset(row)">{{ t('equipment.asset.action') }}</el-button>
        <el-button v-if="canEdit && canActivate(row.status)" link type="success" @click="status.activate([row.id])">{{ t('common.activate') }}</el-button>
        <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">{{ t('common.deactivate') }}</el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
      </template>
    </ListTable>
    <EquipmentFormDialog v-model="dialogVisible" :equipment="editing" :options="options" @saved="load" />
    <EquipmentBatchDialog v-model="batchVisible" :ids="selected.map((r) => r.id)" :options="options" @saved="load" />
    <EquipmentImportDialog v-model="importVisible" @imported="load" />
    <EquipmentAssetDialog v-model="assetVisible" :equipment="editing" :can-edit="canEdit" @saved="load" />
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
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
</style>
