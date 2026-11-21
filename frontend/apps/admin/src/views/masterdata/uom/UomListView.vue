<script setup lang="ts">
// 计量单位（2026-11-17 决策）。单位只有几十个，一次全部取回，查询在浏览器里完成。
// 同一类别里的单位按换算系数自动换算（1 t = 1000 kg）；包装类（卷、桶、箱……）没有通用换算，要在物料上维护。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { CATEGORY_BASE, UOM_CATEGORIES, uomApi, uomName, type UomView } from '@/api/uom'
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
import UomFormDialog from './UomFormDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'uom.field.keyword', type: 'text' },
  {
    key: 'category',
    label: 'uom.field.category',
    type: 'select',
    options: UOM_CATEGORIES.map((c) => ({ value: c, label: dictKey('masterdata.uomCategory', c) })),
  },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'uom.field.code', width: 110 },
  { key: 'name', label: 'uom.field.name', width: 160 },
  { key: 'category', label: 'uom.field.category', width: 100 },
  { key: 'factor', label: 'uom.field.factor', width: 200 },
  { key: 'decimals', label: 'uom.field.decimals', width: 90 },
  { key: 'standardCode', label: 'uom.field.standardCode', width: 110 },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'remark', label: 'uom.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.uom.create')
const canEdit = session.can('masterdata.uom.edit')
const canDeleteAny = session.can('masterdata.uom.delete')

const view = useViewSettings('masterdata.uom.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; category?: string; status?: DataStatus }>({})
const all = ref<UomView[]>([])
const loading = ref(false)

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (u) =>
      (!keyword ||
        u.code.toLowerCase().includes(keyword) ||
        Object.values(u.names).some((n) => n.toLowerCase().includes(keyword))) &&
      (!applied.value.category || u.category === applied.value.category) &&
      (!applied.value.status || u.status === applied.value.status),
  )
})

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<UomView | null>(null)
const selected = ref<UomView[]>([])
const status = useDataStatusActions(uomApi, () => load())

/** 换算关系写成一句话，例如"1 t = 1000 kg"；包装类显示"在物料上维护" */
function factorText(u: UomView): string {
  if (u.category === 'PACKAGE') return t('uom.perMaterial')
  const base = u.category ? CATEGORY_BASE[u.category] : null
  if (u.factor == null || !base) return ''
  return u.code === base ? t('uom.isBase') : `1 ${u.code} = ${u.factor} ${base}`
}

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await uomApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openForm(uom: UomView | null) {
  editing.value = uom
  formVisible.value = true
}

async function remove(row: UomView) {
  try {
    await ElMessageBox.confirm(t('uom.deleteConfirm', { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await uomApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('uom.hint')" class="note" />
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
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((u) => u.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((u) => u.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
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
      <template #cell-name="{ row }">{{ uomName(row.names, row.code) }}</template>
      <template #cell-category="{ row }">{{ row.category ? t(dictKey('masterdata.uomCategory', row.category)) : '' }}</template>
      <template #cell-factor="{ row }">{{ factorText(row) }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template v-if="canEdit || canDeleteAny" #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="openForm(row)">{{ t('common.edit') }}</el-button>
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
    <UomFormDialog v-model="formVisible" :uom="editing" @saved="load" />
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 12px;
}
</style>
