<script setup lang="ts">
// 工艺标准列表（2026-11-21 决策）。一个工艺标准 = 产品 + 版本，各产线通用；一次全部取回，查询在浏览器里完成。
// 启用后不能改，要改就"复制为新版本"（也可以复制给别的产品）。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { type StandardView, standardApi } from '@/api/process'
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
import CopyVersionDialog, { type CopyProduct } from '@/components/version/CopyVersionDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const SEARCH_FIELDS: SearchField[] = [{ key: 'keyword', label: 'process.field.keyword', type: 'text' }, statusSearchField()]

const COLUMNS: ListColumn[] = [
  { key: 'product', label: 'process.field.product', width: 240 },
  { key: 'revision', label: 'process.field.revision', width: 110 },
  { key: 'effectiveDate', label: 'process.field.effectiveDate', width: 110 },
  { key: 'operationCount', label: 'standard.field.operationCount', width: 90 },
  { key: 'itemCount', label: 'standard.field.itemCount', width: 90 },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'remark', label: 'process.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170 },
]

const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.processStandard.create')
const canEdit = session.can('masterdata.processStandard.edit')
const canDeleteAny = session.can('masterdata.processStandard.delete')

const view = useViewSettings('masterdata.processStandard.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; status?: DataStatus }>({})
const all = ref<StandardView[]>([])
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<StandardView[]>([])
const status = useDataStatusActions(standardApi, () => load())

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (s) =>
      (!keyword || [s.materialCode, s.materialName, s.materialSpec, s.revision].some((x) => x?.toLowerCase().includes(keyword))) &&
      (!applied.value.status || s.status === applied.value.status),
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
    all.value = await standardApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const open = (id: string) => router.push({ name: 'process-standard-edit', params: { id } })
const label = (s: StandardView) => `${s.materialCode}/${s.revision}`

const copyVisible = ref(false)
const copyRow = ref<StandardView | null>(null)
const copyProducts = ref<CopyProduct[]>([])

async function copy(row: StandardView) {
  try {
    if (copyProducts.value.length === 0) copyProducts.value = (await standardApi.formOptions()).materials
  } catch (error) {
    showError(error)
    return
  }
  copyRow.value = row
  copyVisible.value = true
}

async function submitCopy(productId: string, revision: string) {
  try {
    const created = await standardApi.copy(copyRow.value!.id, revision, productId)
    showSuccess(t('process.copied'))
    open(created.id)
  } catch (error) {
    showError(error)
    throw error
  }
}

async function remove(row: StandardView) {
  try {
    await ElMessageBox.confirm(t('process.deleteConfirm', { name: label(row) }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await standardApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('standard.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="applied = { ...query }" @reset="applyDefaults" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="open('new')">{{ t('common.create') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">{{ t('common.batchActivate') }}</el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">{{ t('common.batchDeactivate') }}</el-button>
      </template>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="290"
      :selectable="canEdit"
      row-key="id"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-product="{ row }">{{ row.materialName ?? '' }}（{{ row.materialCode }}）</template>
      <template #cell-revision="{ row }">
        <el-link type="primary" underline="never" data-test="open-revision" @click="open(row.id)">{{ row.revision }}</el-link>
      </template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button link type="primary" data-test="open" @click="open(row.id)">
          {{ canEdit && row.status === 'DRAFT' ? t('common.edit') : t('process.viewAction') }}
        </el-button>
        <el-button v-if="canCreate" link type="primary" @click="copy(row)">{{ t('process.copy') }}</el-button>
        <el-button v-if="canEdit && canActivate(row.status)" link type="success" @click="status.activate([row.id])">{{ t('common.activate') }}</el-button>
        <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">{{ t('common.deactivate') }}</el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
      </template>
    </ListTable>
    <CopyVersionDialog v-model="copyVisible" :source="copyRow ? label(copyRow) : ''" :products="copyProducts" :product-id="copyRow?.materialId ?? null" :submit="submitCopy" />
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
