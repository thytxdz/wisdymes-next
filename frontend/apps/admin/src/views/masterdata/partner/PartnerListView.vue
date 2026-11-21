<script setup lang="ts">
// 客户 / 供应商列表页（kind 区分，2026-11-17 决策：两张表，页面共用一个组件）。照物料列表页写，分页查询。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  partnerApi,
  supplierApi,
  SUPPLIER_TYPES,
  type PartnerKind,
  type PartnerSearch,
  type PartnerView,
  type TypeOption,
} from '@/api/partner'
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
import { dictKey } from '@/stores/dict'
import { useSessionStore } from '@/stores/session'
import { countryName } from '@/utils/countries'
import { showError, showSuccess } from '@/utils/feedback'
import PartnerFormDialog from './PartnerFormDialog.vue'

const props = defineProps<{ kind: PartnerKind }>()
const p = props.kind
const isSupplier = p === 'supplier'

const types = ref<TypeOption[]>([])
const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'partner.field.keyword', type: 'text' },
  ...(isSupplier
    ? [
        {
          key: 'supplierType',
          label: 'supplier.field.supplierType',
          type: 'select' as const,
          options: SUPPLIER_TYPES.map((v) => ({ value: v, label: dictKey('masterdata.supplierType', v) })),
        },
      ]
    : []),
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: `${p}.field.code`, width: 140 },
  { key: 'name', label: `${p}.field.name`, width: 220 },
  { key: 'shortName', label: 'partner.field.shortName', width: 120 },
  ...(isSupplier ? [{ key: 'supplierTypes', label: 'supplier.field.supplierType', width: 160 }] : []),
  { key: 'country', label: 'partner.field.country', width: 120 },
  { key: 'contactName', label: 'partner.field.contactName', width: 110 },
  { key: 'contactPhone', label: 'partner.field.contactPhone', width: 130 },
  { key: 'contactEmail', label: 'partner.field.contactEmail', width: 180, visible: false },
  { key: 'address', label: 'partner.field.address', width: 220, visible: false },
  { key: 'status', label: 'common.status', width: 140 },
  { key: 'remark', label: 'partner.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can(`masterdata.${p}.create`)
const canEdit = session.can(`masterdata.${p}.edit`)
const canDeleteAny = session.can(`masterdata.${p}.delete`)

const api = partnerApi(p)
const view = useViewSettings(`masterdata.${p}.list`, SEARCH_FIELDS, COLUMNS)
const query = reactive<PartnerSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<PartnerView[]>([])
const total = ref(0)
const loading = ref(false)

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<PartnerView | null>(null)
const selected = ref<PartnerView[]>([])
const status = useDataStatusActions(api, () => load())

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const page = await api.search(query)
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openForm(row: PartnerView | null) {
  editing.value = row
  formVisible.value = true
}

async function remove(row: PartnerView) {
  try {
    await ElMessageBox.confirm(t(`${p}.deleteConfirm`, { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await api.remove(row.id)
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
  if (isSupplier) types.value = await supplierApi.types().catch(() => [])
})
</script>

<template>
  <el-card>
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="(query.page = 1), load()"
      @reset="applyDefaults(), load()"
      @settings="settingsVisible = true"
    />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openForm(null)">{{ t('common.create') }}</el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((x) => x.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((x) => x.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
      </template>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :selectable="canEdit"
      :actions-width="200"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-supplierTypes="{ row }">{{ (row.supplierTypes ?? []).map((v: string) => t(dictKey('masterdata.supplierType', v))).join(' / ') }}</template>
      <template #cell-country="{ row }">{{ countryName(row.country) }}</template>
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
    <PartnerFormDialog v-model="formVisible" :kind="kind" :partner="editing" :types="types" @saved="load" />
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
