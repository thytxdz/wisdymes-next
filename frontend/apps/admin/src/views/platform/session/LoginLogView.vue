<script setup lang="ts">
// 登录日志：登录成功、失败、锁定、退出、被挤下线、被强制下线。超过"登录日志保留天数"的会被自动删除。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { LOGIN_EVENTS, loginLogApi, type LoginLogView } from '@/api/loginLog'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { showError } from '@/utils/feedback'

/** 时间范围：用天数表示，查询时换算成开始时间 */
const PERIODS = [1, 7, 30, 90]

const SEARCH_FIELDS: SearchField[] = [
  { key: 'username', label: 'loginLog.field.username', type: 'text' },
  {
    key: 'event',
    label: 'loginLog.field.event',
    type: 'select',
    width: 140,
    options: LOGIN_EVENTS.map((e) => ({ value: e, label: `loginLog.event.${e}` })),
  },
  { key: 'ip', label: 'loginLog.field.ip', type: 'text', visible: false },
  {
    key: 'days',
    label: 'loginLog.field.period',
    type: 'select',
    width: 120,
    options: PERIODS.map((p) => ({ value: p, label: `loginLog.period.${p}` })),
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'occurredAt', label: 'loginLog.field.occurredAt', width: 170 },
  { key: 'username', label: 'loginLog.field.username', width: 130 },
  { key: 'event', label: 'loginLog.field.event', width: 140 },
  { key: 'ip', label: 'loginLog.field.ip', width: 140 },
  { key: 'clientType', label: 'loginLog.field.clientType', width: 90 },
  { key: 'userAgent', label: 'loginLog.field.userAgent', visible: false },
]

const { t, d } = useI18n()
const view = useViewSettings('platform.loginLog.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({ page: 1, size: 50 })
const rows = ref<LoginLogView[]>([])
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
    const days = typeof query.days === 'number' ? query.days : undefined
    const from = days ? new Date(Date.now() - days * 24 * 3600 * 1000).toISOString() : undefined
    const page = await loginLogApi.search({
      username: query.username as string | undefined,
      event: query.event as string | undefined,
      ip: query.ip as string | undefined,
      from,
      page: query.page as number,
      size: query.size as number,
    })
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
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
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="((query.page = 1), load())"
      @reset="(applyDefaults(), load())"
      @settings="settingsVisible = true"
    />
    <ListTable :columns="view.tableColumns.value" :data="rows" :loading="loading" @column-width="view.changeColumnWidth">
      <template #cell-occurredAt="{ row }">{{ d(new Date(row.occurredAt), 'long') }}</template>
      <template #cell-event="{ row }">
        <el-tag :type="row.event === 'LOGIN' ? 'success' : row.event === 'LOGOUT' ? 'info' : 'warning'">
          {{ t(`loginLog.event.${row.event}`) }}
        </el-tag>
      </template>
      <template #cell-clientType="{ row }">{{ row.clientType ? t(`session.client.${row.clientType}`) : '' }}</template>
    </ListTable>
    <el-pagination
      v-model:current-page="query.page as number"
      v-model:page-size="query.size as number"
      class="pagination"
      :total="total"
      :page-sizes="[50, 100, 200]"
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
