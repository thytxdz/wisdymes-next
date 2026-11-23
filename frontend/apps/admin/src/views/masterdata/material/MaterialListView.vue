<script setup lang="ts">
// 物料列表页：列表页的样板。"产品"和"物料"两个页面都用它（scope 区分，见 materialScope.ts）。
// 页面只声明"有哪些查询条件、有哪些列"，查询栏、表格和"设置"弹窗由 components/list 里的公共组件生成；
// 每个用户可以自己调整显示哪些条件和列、顺序、列宽和查询条件的初始值。新的列表页照着这个文件写。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { materialApi, type MaterialSearch, type MaterialView } from '@/api/material'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import {
  canActivate,
  canDeactivate,
  canDelete,
  statusSearchField,
  useDataStatusActions,
} from '@/components/status/dataStatus'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { dictKey } from '@/stores/dict'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import MaterialFormDialog from './MaterialFormDialog.vue'
import MaterialImportDialog from './MaterialImportDialog.vue'
import { SCOPES, type MaterialScope } from './materialScope'

const props = withDefaults(defineProps<{ scope?: MaterialScope }>(), { scope: 'material' })
const scope = SCOPES[props.scope]
const p = scope.i18n

/** 查询条件。key 和后端接口的查询参数同名。 */
const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: `${p}.field.keyword`, type: 'text' },
  {
    key: 'type',
    label: `${p}.field.type`,
    type: 'select',
    // 物料类型是系统字典：名称取自字典配置（客户可以改）；只列这个页面管理的类型
    options: scope.types.map((type) => ({ value: type, label: dictKey('masterdata.materialType', type) })),
  },
  statusSearchField(),
]

/** 表格列。key 和后端返回的字段同名；visible: false 表示默认不显示，用户可以在"设置"里打开。 */
const COLUMNS: ListColumn[] = [
  { key: 'code', label: `${p}.field.code`, width: 150 },
  { key: 'name', label: `${p}.field.name`, width: 200 },
  { key: 'spec', label: `${p}.field.spec`, width: 150 },
  { key: 'revision', label: `${p}.field.revision`, width: 80 },
  { key: 'groupName', label: `${p}.field.group`, width: 140 },
  { key: 'type', label: `${p}.field.type`, width: 100, visible: false },
  { key: 'unit', label: `${p}.field.unit`, width: 90 },
  { key: 'stockUnit', label: 'material.unit.stockUnit', width: 110, visible: false },
  ...(scope.i18n === 'material' ? [{ key: 'suppliers', label: 'material.field.suppliers', width: 200, visible: false }] : []),
  { key: 'bomUnit', label: 'material.unit.bomUnit', width: 110, visible: false },
  { key: 'status', label: 'common.status', width: 90 },
  { key: 'remark', label: `${p}.field.remark`, width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110 },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170 },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.material.create')
const canEdit = session.can('masterdata.material.edit')
const canDeleteAny = session.can('masterdata.material.delete')
const canImport = session.can('masterdata.material.import')
const canExport = session.can('masterdata.material.export')

const view = useViewSettings(scope.viewKey, SEARCH_FIELDS, COLUMNS)
const query = reactive<MaterialSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<MaterialView[]>([])
const total = ref(0)
const loading = ref(false)

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<MaterialView | null>(null)
const importVisible = ref(false)
const selected = ref<MaterialView[]>([])
const status = useDataStatusActions(materialApi, () => load())

/** 查询条件回到初始值（用户在"设置"里定的初始值，没有就是空）。 */
function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const page = await materialApi.search({ ...query, types: scope.types })
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  applyDefaults()
  load()
}

function openCreate() {
  editing.value = null
  formVisible.value = true
}

function openEdit(row: MaterialView) {
  editing.value = row
  formVisible.value = true
}

async function remove(row: MaterialView) {
  try {
    await ElMessageBox.confirm(t(`${p}.deleteConfirm`, { code: row.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await materialApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function exportExcel() {
  try {
    await materialApi.exportExcel({ ...query, types: scope.types, page: undefined, size: undefined })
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
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="search"
      @reset="reset"
      @settings="settingsVisible = true"
    />

    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate">
        {{ t('common.create') }}
      </el-button>
      <template v-if="canEdit">
        <el-button
          data-test="batch-activate"
          :disabled="selected.length === 0"
          @click="status.activate(selected.map((m) => m.id))"
        >
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button
          data-test="batch-deactivate"
          :disabled="selected.length === 0"
          @click="status.deactivate(selected.map((m) => m.id))"
        >
          {{ t('common.batchDeactivate') }}
        </el-button>
      </template>
      <el-button v-if="canImport" data-test="import" @click="importVisible = true">{{ t('common.import') }}</el-button>
      <el-button v-if="canExport" data-test="export" @click="exportExcel">{{ t('common.export') }}</el-button>
    </div>

    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :selectable="canEdit"
      :actions-width="200"
      @column-width="view.changeColumnWidth"
      @selection="(rows) => (selected = rows)"
    >
      <template #cell-type="{ row }">{{ row.type ? t(dictKey('masterdata.materialType', row.type)) : '' }}</template>
      <template #cell-suppliers="{ row }">{{ row.suppliers.map((s: { name: string | null; code: string }) => s.name ?? s.code).join('、') }}</template>
      <template #cell-stockUnit="{ row }">{{ row.stockUnit ?? row.unit ?? '' }}</template>
      <template #cell-bomUnit="{ row }">{{ row.bomUnit ?? row.unit ?? '' }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template v-if="canEdit || canDeleteAny" #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
        <el-button
          v-if="canEdit && canActivate(row.status)"
          link
          type="success"
          data-test="activate"
          @click="status.activate([row.id])"
        >
          {{ t('common.activate') }}
        </el-button>
        <el-button
          v-if="canEdit && canDeactivate(row.status)"
          link
          type="warning"
          data-test="deactivate"
          @click="status.deactivate([row.id])"
        >
          {{ t('common.deactivate') }}
        </el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" data-test="delete" @click="remove(row)">
          {{ t('common.delete') }}
        </el-button>
      </template>
    </ListTable>

    <el-pagination
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      class="pagination"
      :total="total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      @change="load"
    />

    <ViewSettingsDialog
      v-model="settingsVisible"
      :fields="view.searchFields.value"
      :defaults="view.defaults.value"
      :columns="view.tableColumns.value"
      :save="view.save"
      :reset="view.reset"
    />
    <MaterialFormDialog v-model="formVisible" :material="editing" :scope="props.scope" @saved="load" />
    <MaterialImportDialog v-model="importVisible" :scope="props.scope" @imported="load" />
  </el-card>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
