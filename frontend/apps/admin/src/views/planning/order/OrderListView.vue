<script setup lang="ts">
// 生产订单列表（2026-11-24 决策）：照物料列表页的样板写，查询条件和列由用户自己调整。
// 点订单号进入详情：按 BOM 层级拆出的工单、批次，以及下达、撤回、完工。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ORDER_STATUSES, orderApi, qty, type OrderSearch, type OrderView } from '@/api/planning'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import ProductionStatusTag from '../common/ProductionStatusTag.vue'
import OrderFormDialog from './OrderFormDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'planning.field.keyword', type: 'text' },
  {
    key: 'statuses',
    label: 'planning.field.status',
    type: 'select',
    options: ORDER_STATUSES.map((s) => ({ value: s, label: `planning.status.${s}` })),
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'planning.field.code', width: 170 },
  { key: 'product', label: 'planning.field.product', width: 240 },
  { key: 'quantity', label: 'planning.field.quantity', width: 130 },
  { key: 'batchQuantity', label: 'planning.field.batchQuantity', width: 120 },
  { key: 'completedQuantity', label: 'planning.field.completedQuantity', width: 120 },
  { key: 'planStart', label: 'planning.field.planStart', width: 110, visible: false },
  { key: 'planEnd', label: 'planning.field.planEnd', width: 110, visible: false },
  { key: 'batchMode', label: 'planning.field.batchMode', width: 110 },
  { key: 'workOrderCount', label: 'planning.field.workOrders', width: 80 },
  { key: 'batchCount', label: 'planning.field.batches', width: 80 },
  { key: 'planCode', label: 'planning.field.plan', width: 140, visible: false },
  { key: 'source', label: 'planning.field.source', width: 100, visible: false },
  { key: 'status', label: 'planning.field.status', width: 100 },
  { key: 'releasedAt', label: 'planning.field.releasedAt', width: 170, visible: false },
  { key: 'remark', label: 'planning.field.remark', width: 200, visible: false },
  { key: 'createdAt', label: 'planning.field.createdAt', width: 170 },
]

const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('planning.order.create')
const canEdit = session.can('planning.order.edit')
const canDelete = session.can('planning.order.delete')

const view = useViewSettings('planning.order.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<OrderSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<OrderView[]>([])
const total = ref(0)
const loading = ref(false)
const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<OrderView | null>(null)

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const statuses = query.statuses
    const page = await orderApi.search({
      ...query,
      statuses: statuses ? ([] as string[]).concat(statuses as unknown as string) : undefined,
    } as OrderSearch)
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

function openDetail(row: OrderView) {
  router.push({ name: 'planning-order-detail', params: { id: row.id } })
}

async function remove(row: OrderView) {
  try {
    await ElMessageBox.confirm(t('planning.order.deleteConfirm', { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await orderApi.remove(row.id)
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
        {{ t('common.create') }}
      </el-button>
    </div>
    <ListTable :columns="view.tableColumns.value" :data="rows" :loading="loading" :actions-width="160" @column-width="view.changeColumnWidth">
      <template #cell-code="{ row }">
        <el-button link type="primary" data-test="open" @click="openDetail(row)">{{ row.code }}</el-button>
      </template>
      <template #cell-product="{ row }">{{ row.product.code }} {{ row.product.name ?? '' }}</template>
      <template #cell-quantity="{ row }">{{ qty(row.quantity) }} {{ row.product.unit ?? '' }}</template>
      <template #cell-batchQuantity="{ row }">{{ qty(row.batchQuantity) }}</template>
      <template #cell-completedQuantity="{ row }">{{ qty(row.completedQuantity) }}</template>
      <template #cell-batchMode="{ row }">{{ t(`planning.batchMode.${row.batchMode}`) }}</template>
      <template #cell-source="{ row }">{{ t(`planning.source.${row.source}`) }}</template>
      <template #cell-status="{ row }"><ProductionStatusTag :status="row.status" /></template>
      <template #cell-releasedAt="{ row }">{{ row.releasedAt ? d(new Date(row.releasedAt), 'long') : '' }}</template>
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
        <el-button v-if="canDelete && row.status === 'DRAFT'" link type="danger" data-test="delete" @click="remove(row)">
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
    <OrderFormDialog v-model="formVisible" :order="editing" @saved="(o) => (editing ? load() : openDetail(o))" />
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
