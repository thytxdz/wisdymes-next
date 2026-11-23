<script setup lang="ts">
// 设备型号列表（2026-11-21 决策）：编码、名称、厂家（设备供应商）、能做的工序（可以多道）。
// 一次全部取回，查询在浏览器里完成。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { type EquipmentModelView, type ModelOperation, type ModelSupplier, equipmentModelApi } from '@/api/equipmentModel'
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
import EquipmentModelFormDialog from './EquipmentModelFormDialog.vue'

const SEARCH_FIELDS: SearchField[] = [{ key: 'keyword', label: 'equipmentModel.field.keyword', type: 'text' }, statusSearchField()]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'equipmentModel.field.code', width: 150 },
  { key: 'name', label: 'equipmentModel.field.name', width: 220 },
  { key: 'category', label: 'equipmentModel.field.category', width: 90 },
  { key: 'supplier', label: 'equipmentModel.field.supplier', width: 200 },
  { key: 'operations', label: 'equipmentModel.field.operation', width: 260 },
  { key: 'alarmCount', label: 'equipmentModel.field.alarmCount', width: 90 },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'remark', label: 'equipmentModel.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170 },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.equipmentModel.create')
const canEdit = session.can('masterdata.equipmentModel.edit')
const canDeleteAny = session.can('masterdata.equipmentModel.delete')

const view = useViewSettings('masterdata.equipmentModel.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; status?: DataStatus }>({})
const all = ref<EquipmentModelView[]>([])
const operations = ref<ModelOperation[]>([])
const suppliers = ref<ModelSupplier[]>([])
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<EquipmentModelView[]>([])
const dialogVisible = ref(false)
const editing = ref<EquipmentModelView | null>(null)
const status = useDataStatusActions(equipmentModelApi, () => load())

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (m) =>
      (!keyword ||
        [m.code, m.name, m.supplierCode, m.supplierName, ...m.operations.map((o) => o.code)].some((x) =>
          x?.toLowerCase().includes(keyword),
        )) &&
      (!applied.value.status || m.status === applied.value.status),
  )
})

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await equipmentModelApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function openDialog(row: EquipmentModelView | null) {
  if (operations.value.length === 0) {
    try {
      const options = await equipmentModelApi.formOptions()
      operations.value = options.operations
      suppliers.value = options.suppliers
    } catch (error) {
      showError(error)
      return
    }
  }
  // 编辑时取完整的型号（列表里不带告警代码）
  if (row) {
    try {
      editing.value = await equipmentModelApi.get(row.id)
    } catch (error) {
      showError(error)
      return
    }
  } else {
    editing.value = null
  }
  dialogVisible.value = true
}

async function remove(row: EquipmentModelView) {
  try {
    await ElMessageBox.confirm(t('equipmentModel.deleteConfirm', { name: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await equipmentModelApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('equipmentModel.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="applied = { ...query }" @reset="applyDefaults" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openDialog(null)">{{ t('common.create') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">{{ t('common.batchActivate') }}</el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">{{ t('common.batchDeactivate') }}</el-button>
      </template>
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
      <template #cell-category="{ row }">{{ t(dictKey('masterdata.equipmentCategory', row.category)) }}</template>
      <template #cell-supplier="{ row }">{{ row.supplierId ? `${row.supplierName ?? row.supplierCode}（${row.supplierCode}）` : '' }}</template>
      <template #cell-operations="{ row }">{{ row.operations.map((o: ModelOperation) => uomName(o.names, o.code)).join('、') }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="openDialog(row)">{{ t('common.edit') }}</el-button>
        <el-button v-if="canEdit && canActivate(row.status)" link type="success" @click="status.activate([row.id])">{{ t('common.activate') }}</el-button>
        <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">{{ t('common.deactivate') }}</el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
      </template>
    </ListTable>
    <EquipmentModelFormDialog
      v-model="dialogVisible"
      :model="editing"
      :operations="operations"
      :suppliers="suppliers"
      :others="all"
      @saved="load"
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
