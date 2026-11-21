<script setup lang="ts">
// 组织架构：树形列表页的样板。
// 和物料列表页一样用 components/list 的查询栏、表格和"设置"弹窗（用户可以自己调整列），区别是：
// - 数据一次全部取回，查询在浏览器里完成，符合条件的组织连同它的上级一起显示；
// - 表格按树显示（ListTable 把 row-key 等属性原样交给 el-table），不分页；
// - 每行多一个"新增下级"。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { orgUnitApi, type OrgUnitView } from '@/api/orgUnit'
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
} from '@/components/status/dataStatus'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import OrgUnitFormDialog from './OrgUnitFormDialog.vue'
import { buildOrgTree, type OrgFilter } from './orgTree'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'org.field.keyword', type: 'text' },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'name', label: 'org.field.name', width: 260 },
  { key: 'code', label: 'org.field.code', width: 150 },
  { key: 'sortOrder', label: 'org.field.sortOrder', width: 100 },
  { key: 'status', label: 'common.status', width: 90 },
  { key: 'remark', label: 'org.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110 },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170 },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('platform.org.create')
const canEdit = session.can('platform.org.edit')
const canDeleteAny = session.can('platform.org.delete')

const view = useViewSettings('platform.org.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<OrgFilter & Record<string, unknown>>({})
/** 点"查询"时才生效的条件，免得每输入一个字就重新过滤 */
const applied = ref<OrgFilter>({})
const all = ref<OrgUnitView[]>([])
const loading = ref(false)
const tree = computed(() => buildOrgTree(all.value, applied.value))

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<OrgUnitView | null>(null)
const newParentId = ref<string | null>(null)
const selected = ref<OrgUnitView[]>([])
const status = useDataStatusActions(orgUnitApi, () => load())

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await orgUnitApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function search() {
  applied.value = { ...query }
}

function reset() {
  applyDefaults()
}

function openCreate(parent: OrgUnitView | null) {
  editing.value = null
  newParentId.value = parent?.id ?? null
  formVisible.value = true
}

function openEdit(row: OrgUnitView) {
  editing.value = all.value.find((o) => o.id === row.id) ?? row
  formVisible.value = true
}

async function remove(row: OrgUnitView) {
  try {
    await ElMessageBox.confirm(t('org.deleteConfirm', { name: row.name }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await orgUnitApi.remove(row.id)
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
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="search"
      @reset="reset"
      @settings="settingsVisible = true"
    />

    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate(null)">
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
    </div>

    <ListTable
      :columns="view.tableColumns.value"
      :data="tree"
      :loading="loading"
      :actions-width="260"
      :selectable="canEdit"
      row-key="id"
      default-expand-all
      @column-width="view.changeColumnWidth"
      @selection="(rows) => (selected = rows)"
    >
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template v-if="canCreate || canEdit || canDeleteAny" #actions="{ row }">
        <el-button v-if="canCreate" link type="primary" data-test="create-child" @click="openCreate(row)">
          {{ t('org.createChild') }}
        </el-button>
        <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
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
    <OrgUnitFormDialog
      v-model="formVisible"
      :org="editing"
      :parent-id="newParentId"
      :all="all"
      @saved="load"
    />
  </el-card>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
</style>
