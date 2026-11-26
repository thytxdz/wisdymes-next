<script setup lang="ts">
// 生产批次列表（2026-11-24 决策）：所有订单的批次。批次跨工段，"批次 × 工单"是执行单位；
// 动作（下达、撤回、暂停 / 继续、完工、裂变）和订单详情里的一样。
import { onMounted, reactive, ref } from 'vue'
import { BATCH_STATUSES, batchApi, type BatchSearch, type BatchView } from '@/api/planning'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { showError } from '@/utils/feedback'
import BatchTable from './BatchTable.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'planning.field.keyword', type: 'text' },
  {
    key: 'statuses',
    label: 'planning.field.status',
    type: 'select',
    options: BATCH_STATUSES.map((s) => ({ value: s, label: `planning.status.${s}` })),
  },
]
// 批次表格的列是固定的（订单详情里也用同一个表格），这里不提供列设置
const COLUMNS: ListColumn[] = []

const view = useViewSettings('planning.batch.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<BatchSearch & Record<string, unknown>>({ page: 1, size: 20 })
const rows = ref<BatchView[]>([])
const total = ref(0)
const loading = ref(false)
const settingsVisible = ref(false)

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const statuses = query.statuses
    const page = await batchApi.search({
      ...query,
      statuses: statuses ? ([] as string[]).concat(statuses as unknown as string) : undefined,
    } as BatchSearch)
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

onMounted(async () => {
  await view.load()
  applyDefaults()
  load()
})
</script>

<template>
  <el-card>
    <SearchBar v-model="query" :fields="view.searchFields.value" @search="search" @reset="reset" @settings="settingsVisible = true" />
    <div v-loading="loading">
      <BatchTable :batches="rows" show-order @changed="load" />
    </div>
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
  </el-card>
</template>

<style scoped>
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
