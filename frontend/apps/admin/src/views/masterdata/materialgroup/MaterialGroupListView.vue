<script setup lang="ts">
// 物料组（2026-11-17 决策，对应 ISA-95 的 Material Class）：客户维护的分类树。
// 照组织架构（树形列表页的样板）写。只有顶层组选物料类型，子组和物料自动带出。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { MATERIAL_TYPES } from '@/api/material'
import { buildGroupTree, materialGroupApi, type MaterialGroupView } from '@/api/materialGroup'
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
import MaterialGroupFormDialog from './MaterialGroupFormDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'materialGroup.field.keyword', type: 'text' },
  {
    key: 'materialType',
    label: 'materialGroup.field.materialType',
    type: 'select',
    options: MATERIAL_TYPES.map((v) => ({ value: v, label: dictKey('masterdata.materialType', v) })),
  },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'name', label: 'materialGroup.field.name', width: 260 },
  { key: 'code', label: 'materialGroup.field.code', width: 140 },
  { key: 'materialType', label: 'materialGroup.field.materialType', width: 140 },
  { key: 'sortOrder', label: 'materialGroup.field.sortOrder', width: 80 },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'remark', label: 'materialGroup.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.materialGroup.create')
const canEdit = session.can('masterdata.materialGroup.edit')
const canDeleteAny = session.can('masterdata.materialGroup.delete')

const view = useViewSettings('masterdata.materialGroup.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; materialType?: string; status?: DataStatus }>({})
const all = ref<MaterialGroupView[]>([])
const loading = ref(false)
const tree = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return buildGroupTree(
    all.value,
    (g) =>
      (!keyword || g.code.toLowerCase().includes(keyword) || (g.name ?? '').toLowerCase().includes(keyword)) &&
      (!applied.value.materialType || g.effectiveMaterialType === applied.value.materialType) &&
      (!applied.value.status || g.status === applied.value.status),
  )
})

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<MaterialGroupView | null>(null)
const newParentId = ref<string | null>(null)
const selected = ref<MaterialGroupView[]>([])
const status = useDataStatusActions(materialGroupApi, () => load())

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await materialGroupApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openCreate(parent: MaterialGroupView | null) {
  editing.value = null
  newParentId.value = parent?.id ?? null
  formVisible.value = true
}

function openEdit(row: MaterialGroupView) {
  editing.value = all.value.find((g) => g.id === row.id) ?? row
  formVisible.value = true
}

async function remove(row: MaterialGroupView) {
  try {
    await ElMessageBox.confirm(t('materialGroup.deleteConfirm', { name: row.name ?? row.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await materialGroupApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('materialGroup.hint')" class="note" />
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate(null)">
        {{ t('materialGroup.createTop') }}
      </el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((g) => g.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((g) => g.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
      </template>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="tree"
      :loading="loading"
      :actions-width="280"
      :selectable="canEdit"
      row-key="id"
      default-expand-all
      @column-width="view.changeColumnWidth"
      @selection="(rows) => (selected = rows)"
    >
      <template #cell-materialType="{ row }">
        <span v-if="row.effectiveMaterialType" :class="{ inherited: !row.materialType }">
          {{ t(dictKey('masterdata.materialType', row.effectiveMaterialType)) }}
        </span>
      </template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template v-if="canCreate || canEdit || canDeleteAny" #actions="{ row }">
        <el-button v-if="canCreate" link type="primary" data-test="create-child" @click="openCreate(row)">
          {{ t('materialGroup.createChild') }}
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
    <MaterialGroupFormDialog v-model="formVisible" :group="editing" :parent-id="newParentId" :all="all" @saved="load" />
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 12px;
}
.inherited {
  color: var(--el-text-color-secondary);
}
</style>
