<script setup lang="ts">
// 配方列表（2026-11-21 决策）。一个配方 = 产品 + 工序 + 设备型号（不选 = 通用）+ 版本，三种类型；
// 一次全部取回，查询在浏览器里完成。启用后不能改，要改就"复制为新版本"（也可以复制给别的产品）。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { RECIPE_TYPES, type RecipeType, type RecipeView, recipeApi } from '@/api/process'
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
import CopyVersionDialog, { type CopyProduct } from '@/components/version/CopyVersionDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'process.field.keyword', type: 'text' },
  { key: 'recipeType', label: 'recipe.field.type', type: 'select', options: RECIPE_TYPES.map((x) => ({ value: x, label: `recipe.type.${x}` })) },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'recipeType', label: 'recipe.field.type', width: 110 },
  { key: 'product', label: 'process.field.product', width: 200 },
  { key: 'operation', label: 'process.field.operation', width: 130 },
  { key: 'model', label: 'recipe.field.model', width: 150 },
  { key: 'revision', label: 'process.field.revision', width: 80 },
  { key: 'effectiveDate', label: 'process.field.effectiveDate', width: 100 },
  { key: 'equipmentRecipeCode', label: 'recipe.field.equipmentRecipeCode', width: 130, visible: false },
  { key: 'contentCount', label: 'recipe.field.contentCount', width: 80 },
  { key: 'status', label: 'common.status', width: 120 },
  { key: 'remark', label: 'process.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 160, visible: false },
]

const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.recipe.create')
const canEdit = session.can('masterdata.recipe.edit')
const canDeleteAny = session.can('masterdata.recipe.delete')

const view = useViewSettings('masterdata.recipe.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; recipeType?: RecipeType; status?: DataStatus }>({})
const all = ref<RecipeView[]>([])
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<RecipeView[]>([])
const status = useDataStatusActions(recipeApi, () => load())

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (s) =>
      (!keyword ||
        [s.materialCode, s.materialName, s.operationCode, s.equipmentModelCode, s.equipmentModelName, s.revision, s.equipmentRecipeCode]
          .some((x) => x?.toLowerCase().includes(keyword))) &&
      (!applied.value.recipeType || s.recipeType === applied.value.recipeType) &&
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
    all.value = await recipeApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const open = (id: string) => router.push({ name: 'recipe-edit', params: { id } })
const label = (s: RecipeView) => `${s.materialCode}/${s.operationCode}/${s.equipmentModelCode ?? t('recipe.allModels')}/${s.revision}`

const copyVisible = ref(false)
const copyRow = ref<RecipeView | null>(null)
const copyProducts = ref<CopyProduct[]>([])

async function copy(row: RecipeView) {
  try {
    if (copyProducts.value.length === 0) copyProducts.value = (await recipeApi.formOptions()).materials.filter((m) => m.type === 'PRODUCT')
  } catch (error) {
    showError(error)
    return
  }
  copyRow.value = row
  copyVisible.value = true
}

async function submitCopy(productId: string, revision: string) {
  try {
    const created = await recipeApi.copy(copyRow.value!.id, revision, productId)
    showSuccess(t('process.copied'))
    open(created.id)
  } catch (error) {
    showError(error)
    throw error
  }
}

async function remove(row: RecipeView) {
  try {
    await ElMessageBox.confirm(t('process.deleteConfirm', { name: label(row) }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await recipeApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('recipe.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="applied = { ...query }" @reset="applyDefaults" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-dropdown v-if="canCreate" trigger="click" @command="(x: RecipeType) => router.push({ name: 'recipe-edit', params: { id: 'new' }, query: { type: x } })">
        <el-button type="primary" data-test="create">{{ t('common.create') }} ▾</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item v-for="x in RECIPE_TYPES" :key="x" :command="x">{{ t(`recipe.type.${x}`) }}</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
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
      <template #cell-recipeType="{ row }">{{ t(`recipe.type.${row.recipeType}`) }}</template>
      <template #cell-product="{ row }">{{ row.materialName ?? '' }}（{{ row.materialCode }}）</template>
      <template #cell-operation="{ row }">{{ uomName(row.operationNames, row.operationCode ?? '') }}</template>
      <template #cell-model="{ row }">
        <span v-if="row.equipmentModelId">{{ row.equipmentModelName ?? row.equipmentModelCode }}（{{ row.equipmentModelCode }}）</span>
        <span v-else class="sub">{{ t('recipe.allModels') }}</span>
      </template>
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
.sub {
  color: var(--el-text-color-secondary);
}
</style>
