<script setup lang="ts">
// 生产工单列表（2026-11-24 决策）：订单按 BOM 层级拆出来的工单 + 不属于订单的工单（ERP 直接下发）。
// 订单下的工单在订单上操作；不属于订单的工单可以在这里新建、下达、撤回、完工。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ORDER_STATUSES, qty, workOrderApi, type WorkOrderSearch, type WorkOrderView } from '@/api/planning'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import ProductionStatusTag from '../common/ProductionStatusTag.vue'
import WorkOrderFormDialog from './WorkOrderFormDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'planning.field.keyword', type: 'text' },
  {
    key: 'statuses',
    label: 'planning.field.status',
    type: 'select',
    options: ORDER_STATUSES.map((s) => ({ value: s, label: `planning.status.${s}` })),
  },
  {
    key: 'standalone',
    label: 'planning.workOrder.onlyStandalone',
    type: 'select',
    options: [{ value: true, label: 'common.yes' }],
    visible: false,
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'planning.field.code', width: 180 },
  { key: 'orderCode', label: 'planning.field.order', width: 160 },
  { key: 'material', label: 'planning.field.material', width: 240 },
  { key: 'bomLevel', label: 'planning.field.level', width: 90 },
  { key: 'quantity', label: 'planning.field.quantity', width: 140 },
  { key: 'routeRevision', label: 'planning.field.route', width: 100 },
  { key: 'bomRevision', label: 'planning.field.bom', width: 100, visible: false },
  { key: 'batchCount', label: 'planning.field.batches', width: 80 },
  { key: 'planStart', label: 'planning.field.planStart', width: 110, visible: false },
  { key: 'planEnd', label: 'planning.field.planEnd', width: 110, visible: false },
  { key: 'status', label: 'planning.field.status', width: 100 },
  { key: 'createdAt', label: 'planning.field.createdAt', width: 170 },
]

const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('planning.workOrder.create')
const canEdit = session.can('planning.workOrder.edit')
const canDelete = session.can('planning.workOrder.delete')

const view = useViewSettings('planning.work-order.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<WorkOrderSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<WorkOrderView[]>([])
const total = ref(0)
const loading = ref(false)
const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<WorkOrderView | null>(null)

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const statuses = query.statuses
    const page = await workOrderApi.search({
      ...query,
      statuses: statuses ? ([] as string[]).concat(statuses as unknown as string) : undefined,
    } as WorkOrderSearch)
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

function openDetail(row: WorkOrderView) {
  router.push({ name: 'work-order-detail', params: { id: row.id } })
}

async function remove(row: WorkOrderView) {
  try {
    await ElMessageBox.confirm(t('planning.workOrder.deleteConfirm', { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await workOrderApi.remove(row.id)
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
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="search" @reset="reset" @settings="settingsVisible = true" />
    <div class="toolbar">
      <el-button
        v-if="canCreate"
        type="primary"
        data-test="create"
        @click="
          editing = null;
          formVisible = true
        "
      >
        {{ t('planning.workOrder.createTitle') }}
      </el-button>
    </div>
    <ListTable :columns="view.tableColumns.value" :data="rows" :loading="loading" :actions-width="140" @column-width="view.changeColumnWidth">
      <template #cell-code="{ row }">
        <el-button link type="primary" @click="openDetail(row)">{{ row.code }}</el-button>
      </template>
      <template #cell-orderCode="{ row }">{{ row.orderCode ?? t('planning.workOrder.standalone') }}</template>
      <template #cell-material="{ row }">{{ row.material.code }} {{ row.material.name ?? '' }}</template>
      <template #cell-quantity="{ row }">{{ qty(row.quantity) }} {{ row.unit }}</template>
      <template #cell-status="{ row }"><ProductionStatusTag :status="row.status" /></template>
      <template #cell-createdAt="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
      <template v-if="canEdit || canDelete" #actions="{ row }">
        <el-button
          v-if="canEdit && row.status !== 'COMPLETED'"
          link
          type="primary"
          @click="
            editing = row;
            formVisible = true
          "
        >
          {{ t('common.edit') }}
        </el-button>
        <el-button v-if="canDelete && row.status === 'DRAFT' && !row.orderId" link type="danger" @click="remove(row)">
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
    <WorkOrderFormDialog v-model="formVisible" :work-order="editing" @saved="(w) => (editing ? load() : openDetail(w))" />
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
