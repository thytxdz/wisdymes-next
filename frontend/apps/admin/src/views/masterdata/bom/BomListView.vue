<script setup lang="ts">
// BOM 列表（2026-11-21 决策）。BOM 按"产品 + 用途 + 版本"维护，一次全部取回，查询在浏览器里完成。
// 新建、编辑在单独的编辑页（行和替代料多，要大表格）。"当前使用"= 同一产品 + 用途里，
// 已启用、生效日期不晚于今天的版本中最新的那个。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { BOM_USAGES, bomApi, type BomUsage, type BomView } from '@/api/bom'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import CopyVersionDialog, { type CopyProduct } from '@/components/version/CopyVersionDialog.vue'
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

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'bom.field.keyword', type: 'text' },
  { key: 'usage', label: 'bom.field.usage', type: 'select', options: BOM_USAGES.map((u) => ({ value: u, label: `bom.usage.${u}` })) },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'product', label: 'bom.field.product', width: 240 },
  { key: 'usage', label: 'bom.field.usage', width: 90 },
  { key: 'revision', label: 'bom.field.revision', width: 120 },
  { key: 'base', label: 'bom.field.base', width: 110 },
  { key: 'effectiveDate', label: 'bom.field.effectiveDate', width: 110 },
  { key: 'itemCount', label: 'bom.field.itemCount', width: 80 },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'source', label: 'bom.field.source', width: 80 },
  { key: 'remark', label: 'bom.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170 },
]

const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.bom.create')
const canEdit = session.can('masterdata.bom.edit')
const canDeleteAny = session.can('masterdata.bom.delete')

const view = useViewSettings('masterdata.bom.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; usage?: BomUsage; status?: DataStatus }>({})
const all = ref<BomView[]>([])
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<BomView[]>([])
const status = useDataStatusActions(bomApi, () => load())

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (b) =>
      (!keyword ||
        [b.materialCode, b.materialName, b.materialSpec, b.revision].some((s) => s?.toLowerCase().includes(keyword))) &&
      (!applied.value.usage || b.usage === applied.value.usage) &&
      (!applied.value.status || b.status === applied.value.status),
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
    all.value = await bomApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const open = (id: string) => router.push({ name: 'bom-edit', params: { id } })
const label = (b: BomView) => `${b.materialCode}/${t(`bom.usage.${b.usage}`)}/${b.revision}`

// 复制为新版本：可以复制给别的产品（产品列表第一次打开弹窗时取）
const copyVisible = ref(false)
const copyRow = ref<BomView | null>(null)
const copyProducts = ref<CopyProduct[]>([])

async function copy(row: BomView) {
  try {
    if (copyProducts.value.length === 0) {
      copyProducts.value = (await bomApi.formOptions()).materials.filter((m) => m.type === 'PRODUCT')
    }
  } catch (error) {
    showError(error)
    return
  }
  copyRow.value = row
  copyVisible.value = true
}

async function submitCopy(productId: string, revision: string) {
  try {
    const created = await bomApi.copy(copyRow.value!.id, revision, productId)
    showSuccess(t('bom.copied'))
    open(created.id)
  } catch (error) {
    showError(error)
    throw error
  }
}

async function remove(row: BomView) {
  try {
    await ElMessageBox.confirm(t('bom.deleteConfirm', { name: label(row) }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await bomApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('bom.hint')" class="note" />
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="open('new')">{{ t('common.create') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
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
      <template #cell-usage="{ row }">{{ t(`bom.usage.${row.usage}`) }}</template>
      <template #cell-revision="{ row }">
        <el-link type="primary" underline="never" data-test="open-revision" @click="open(row.id)">{{ row.revision }}</el-link>
      </template>
      <template #cell-base="{ row }">{{ row.baseQuantity }} {{ row.baseUnit ?? '' }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-source="{ row }">{{ t(`bom.source.${row.source}`) }}</template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button link type="primary" data-test="open" @click="open(row.id)">
          {{ canEdit ? t('common.edit') : t('bom.viewAction') }}
        </el-button>
        <el-button v-if="canCreate" link type="primary" @click="copy(row)">{{ t('bom.copy') }}</el-button>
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
    <CopyVersionDialog
      v-model="copyVisible"
      :source="copyRow ? label(copyRow) : ''"
      :products="copyProducts"
      :product-id="copyRow?.materialId ?? null"
      :submit="submitCopy"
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
