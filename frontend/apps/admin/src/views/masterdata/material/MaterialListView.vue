<script setup lang="ts">
// 物料列表页：列表页的样板。
// 页面只声明"有哪些查询条件、有哪些列"，查询栏、表格和"设置"弹窗由 components/list 里的公共组件生成；
// 每个用户可以自己调整显示哪些条件和列、顺序、列宽和查询条件的初始值。新的列表页照着这个文件写。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { MATERIAL_TYPES, materialApi, type MaterialSearch, type MaterialView } from '@/api/material'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import MaterialFormDialog from './MaterialFormDialog.vue'
import MaterialImportDialog from './MaterialImportDialog.vue'

/** 查询条件。key 和后端接口的查询参数同名。 */
const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'material.field.keyword', type: 'text' },
  {
    key: 'type',
    label: 'material.field.type',
    type: 'select',
    options: MATERIAL_TYPES.map((type) => ({ value: type, label: `material.type.${type}` })),
  },
  {
    key: 'enabled',
    label: 'material.field.enabled',
    type: 'select',
    width: 100,
    options: [
      { value: true, label: 'common.enabled' },
      { value: false, label: 'common.disabled' },
    ],
  },
]

/** 表格列。key 和后端返回的字段同名；visible: false 表示默认不显示，用户可以在"设置"里打开。 */
const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'material.field.code', width: 150 },
  { key: 'name', label: 'material.field.name', width: 200 },
  { key: 'spec', label: 'material.field.spec', width: 150 },
  { key: 'type', label: 'material.field.type', width: 120 },
  { key: 'unit', label: 'material.field.unit', width: 90 },
  { key: 'enabled', label: 'material.field.enabled', width: 90 },
  { key: 'remark', label: 'material.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110 },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170 },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canWrite = session.can('masterdata.material.write')
const canImport = session.can('masterdata.material.import')
const canExport = session.can('masterdata.material.export')

const view = useViewSettings('masterdata.material.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<MaterialSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<MaterialView[]>([])
const total = ref(0)
const loading = ref(false)

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<MaterialView | null>(null)
const importVisible = ref(false)

/** 查询条件回到初始值（用户在"设置"里定的初始值，没有就是空）。 */
function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const page = await materialApi.search(query)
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
    await ElMessageBox.confirm(t('material.deleteConfirm', { code: row.code }), t('common.confirmTitle'), {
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
    await materialApi.exportExcel({ ...query, page: undefined, size: undefined })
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
      <el-button v-if="canWrite" type="primary" data-test="create" @click="openCreate">
        {{ t('common.create') }}
      </el-button>
      <el-button v-if="canImport" data-test="import" @click="importVisible = true">{{ t('common.import') }}</el-button>
      <el-button v-if="canExport" data-test="export" @click="exportExcel">{{ t('common.export') }}</el-button>
    </div>

    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      @column-width="view.changeColumnWidth"
    >
      <template #cell-type="{ row }">{{ t(`material.type.${row.type}`) }}</template>
      <template #cell-enabled="{ row }">
        <el-tag :type="row.enabled ? 'success' : 'info'">
          {{ row.enabled ? t('common.enabled') : t('common.disabled') }}
        </el-tag>
      </template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template v-if="canWrite" #actions="{ row }">
        <el-button link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
        <el-button link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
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
    <MaterialFormDialog v-model="formVisible" :material="editing" @saved="load" />
    <MaterialImportDialog v-model="importVisible" @imported="load" />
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
