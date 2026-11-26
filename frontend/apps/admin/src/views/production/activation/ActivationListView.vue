<script setup lang="ts">
// 设备激活（2026-11-25）：启用的设备和它当前做的批次。勾选多台设备一起激活（例如卷绕 1～5 号机做批次 A），
// 已经在做别的批次的会被顶替；取消激活、查看历史。规则在后端（工序、产线要对得上；批次要已下达或生产中）。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  activationApi,
  operationName,
  type ActivationSearch,
  type EquipmentActivationView,
} from '@/api/production'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import ActivateDialog from './ActivateDialog.vue'
import HistoryDrawer from './HistoryDrawer.vue'

// 产线、工序的选项来自启用设备挂的工位，打开页面时加载（reactive：加载后查询栏跟着更新）
const SEARCH_FIELDS = reactive<SearchField[]>([
  { key: 'lineId', label: 'production.activation.line', type: 'select', options: [], rawOptionLabels: true },
  { key: 'operationId', label: 'production.activation.operation', type: 'select', options: [], rawOptionLabels: true },
  { key: 'keyword', label: 'production.activation.keyword', type: 'text' },
  {
    key: 'activated',
    label: 'production.activation.state',
    type: 'select',
    options: [
      { value: true, label: 'production.activation.activated' },
      { value: false, label: 'production.activation.notActivated' },
    ],
  },
])

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'production.activation.equipment', width: 220 },
  { key: 'lines', label: 'production.activation.line', width: 140 },
  { key: 'operations', label: 'production.activation.operation', width: 160 },
  { key: 'batch', label: 'production.activation.batch', width: 170 },
  { key: 'product', label: 'production.activation.product', width: 220 },
  { key: 'order', label: 'production.activation.order', width: 150, visible: false },
  { key: 'workOrder', label: 'production.activation.workOrder', width: 160, visible: false },
  { key: 'startedBy', label: 'production.activation.startedBy', width: 110 },
  { key: 'startedAt', label: 'production.activation.startedAt', width: 170 },
  { key: 'remark', label: 'production.activation.remark', width: 180, visible: false },
]

const { t, d, locale } = useI18n()
const session = useSessionStore()
const canActivate = session.can('production.activation.activate')

const view = useViewSettings('production.activation.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<ActivationSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<EquipmentActivationView[]>([])
const total = ref(0)
const loading = ref(false)
const settingsVisible = ref(false)
const selected = ref<EquipmentActivationView[]>([])
const activateVisible = ref(false)
const activating = ref<EquipmentActivationView[]>([])
const historyVisible = ref(false)
const historyOf = ref<EquipmentActivationView | null>(null)

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function loadOptions() {
  try {
    const options = await activationApi.options()
    SEARCH_FIELDS[0]!.options = options.lines.map((l) => ({ value: l.id, label: `${l.code ?? ''} ${l.name ?? ''}`.trim() }))
    SEARCH_FIELDS[1]!.options = options.operations.map((o) => ({
      value: o.id,
      label: `${operationName(o, locale.value)}（${o.code ?? ''}）`,
    }))
  } catch (error) {
    showError(error)
  }
}

async function load() {
  loading.value = true
  try {
    const page = await activationApi.search(query)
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

function openActivate(list: EquipmentActivationView[]) {
  if (list.length === 0) {
    showError(new Error(t('production.activation.selectHint')))
    return
  }
  activating.value = list
  activateVisible.value = true
}

async function cancel(row: EquipmentActivationView) {
  const a = row.activation
  if (!a) return
  try {
    await ElMessageBox.confirm(
      t('production.activation.cancelConfirm', { code: row.code, batch: a.batchCode }),
      t('common.confirmTitle'),
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await activationApi.cancel([a.id])
    showSuccess(t('production.activation.cancelled'))
    load()
  } catch (error) {
    showError(error)
  }
}

function linesText(row: EquipmentActivationView) {
  return row.lines.map((l) => l.name ?? l.code ?? '').join('、')
}

function operationsText(row: EquipmentActivationView) {
  return row.operations.map((o) => operationName(o, locale.value)).join('、')
}

function openHistory(row: EquipmentActivationView) {
  historyOf.value = row
  historyVisible.value = true
}

onMounted(async () => {
  await Promise.all([view.load(), loadOptions()])
  applyDefaults()
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('production.activation.hint')" class="note" />
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="search" @reset="reset" @settings="settingsVisible = true" />
    <div v-if="canActivate" class="toolbar">
      <el-button type="primary" data-test="batch-activate" :disabled="selected.length === 0" @click="openActivate(selected)">
        {{ t('production.activation.batchActivate') }}
      </el-button>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="200"
      :selectable="canActivate"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-code="{ row }">{{ row.code }} {{ row.name ?? '' }}</template>
      <template #cell-lines="{ row }">{{ linesText(row) }}</template>
      <template #cell-operations="{ row }">{{ operationsText(row) }}</template>
      <template #cell-batch="{ row }">
        <template v-if="row.activation">
          <span data-test="batch-code">{{ row.activation.batchCode }}</span>
          <el-tag v-if="row.activation.batchStatus === 'PAUSED'" type="warning" size="small" class="tag">
            {{ t('production.activation.batchStatus.PAUSED') }}
          </el-tag>
        </template>
        <span v-else class="muted">{{ t('production.activation.none') }}</span>
      </template>
      <template #cell-product="{ row }">
        {{ row.activation ? `${row.activation.productCode ?? ''} ${row.activation.productName ?? ''}` : '' }}
      </template>
      <template #cell-order="{ row }">{{ row.activation?.orderCode ?? '' }}</template>
      <template #cell-workOrder="{ row }">{{ row.activation?.workOrderCode ?? '' }}</template>
      <template #cell-startedBy="{ row }">{{ row.activation?.startedBy ?? '' }}</template>
      <template #cell-startedAt="{ row }">{{ row.activation ? d(new Date(row.activation.startedAt), 'long') : '' }}</template>
      <template #cell-remark="{ row }">{{ row.activation?.remark ?? '' }}</template>
      <template #actions="{ row }">
        <el-button v-if="canActivate" link type="primary" data-test="activate" @click="openActivate([row])">
          {{ t('production.activation.activate') }}
        </el-button>
        <el-button v-if="canActivate && row.activation" link type="danger" data-test="cancel" @click="cancel(row)">
          {{ t('production.activation.cancel') }}
        </el-button>
        <el-button link type="primary" data-test="history" @click="openHistory(row)">
          {{ t('production.activation.history') }}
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
    <ActivateDialog v-model="activateVisible" :equipment="activating" @activated="load" />
    <HistoryDrawer v-model="historyVisible" :equipment="historyOf" />
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 12px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
.muted {
  color: var(--el-text-color-placeholder);
}
.tag {
  margin-inline-start: 6px;
}
</style>
