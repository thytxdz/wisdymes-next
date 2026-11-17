<script setup lang="ts">
// 在线用户：实时列出没有过期的登录（来自数据库里的会话，多台服务器也准确）。有权限的人可以强制下线（不能踢自己）。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { sessionApi, type OnlineSession } from '@/api/session'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'session.field.keyword', type: 'text' },
  {
    key: 'clientType',
    label: 'session.field.clientType',
    type: 'select',
    width: 100,
    options: [
      { value: 'PC', label: 'session.client.PC' },
      { value: 'PDA', label: 'session.client.PDA' },
    ],
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'username', label: 'session.field.username', width: 130 },
  { key: 'displayName', label: 'session.field.displayName', width: 130 },
  { key: 'clientType', label: 'session.field.clientType', width: 90 },
  { key: 'ip', label: 'session.field.ip', width: 140 },
  { key: 'loginAt', label: 'session.field.loginAt', width: 170 },
  { key: 'lastAccessAt', label: 'session.field.lastAccessAt', width: 170 },
  { key: 'expiresAt', label: 'session.field.expiresAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canTerminate = session.can('platform.session.terminate')

const view = useViewSettings('platform.session.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<Record<string, unknown>>({})
const all = ref<OnlineSession[]>([])
const loading = ref(false)
const settingsVisible = ref(false)

const rows = computed(() => {
  const keyword = String(applied.value.keyword ?? '').trim().toLowerCase()
  const client = applied.value.clientType
  return all.value.filter(
    (s) =>
      (!keyword ||
        s.username.toLowerCase().includes(keyword) ||
        (s.displayName ?? '').toLowerCase().includes(keyword) ||
        (s.ip ?? '').includes(keyword)) &&
      (!client || s.clientType === client),
  )
})

async function load() {
  loading.value = true
  try {
    all.value = await sessionApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function terminate(row: OnlineSession) {
  try {
    await ElMessageBox.confirm(t('session.terminateConfirm', { name: row.displayName ?? row.username }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await sessionApi.terminate(row.sessionId)
    showSuccess(t('session.terminated'))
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
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />
    <div class="toolbar">
      <span class="count">{{ t('session.count', { count: rows.length }) }}</span>
      <el-button @click="load">{{ t('common.refresh') }}</el-button>
    </div>
    <ListTable :columns="view.tableColumns.value" :data="rows" :loading="loading" @column-width="view.changeColumnWidth">
      <template #cell-clientType="{ row }">{{ t(`session.client.${row.clientType}`) }}</template>
      <template #cell-loginAt="{ row }">{{ d(new Date(row.loginAt), 'long') }}</template>
      <template #cell-lastAccessAt="{ row }">{{ d(new Date(row.lastAccessAt), 'long') }}</template>
      <template #cell-expiresAt="{ row }">{{ d(new Date(row.expiresAt), 'long') }}</template>
      <template v-if="canTerminate" #actions="{ row }">
        <el-button link type="danger" data-test="terminate" @click="terminate(row)">{{ t('session.terminate') }}</el-button>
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
  </el-card>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-block-end: 12px;
}
.count {
  color: var(--el-text-color-secondary);
}
</style>
