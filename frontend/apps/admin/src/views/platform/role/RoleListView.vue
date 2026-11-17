<script setup lang="ts">
// 角色管理：角色列表，每行可以编辑、配置权限、关联用户、复制、删除。
// 内置的系统管理员角色拥有全部权限，不能删除、停用，也不能改权限。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { roleApi, type RoleView } from '@/api/role'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import RoleFormDialog from './RoleFormDialog.vue'
import RolePermissionDialog from './RolePermissionDialog.vue'
import RoleUsersDialog from './RoleUsersDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'role.field.keyword', type: 'text' },
  {
    key: 'enabled',
    label: 'role.field.enabled',
    type: 'select',
    width: 100,
    options: [
      { value: true, label: 'common.enabled' },
      { value: false, label: 'common.disabled' },
    ],
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'role.field.code', width: 140 },
  { key: 'name', label: 'role.field.name', width: 160 },
  { key: 'enabled', label: 'role.field.enabled', width: 110 },
  { key: 'userCount', label: 'role.field.userCount', width: 100 },
  { key: 'remark', label: 'role.field.remark', width: 200 },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('platform.role.create')
const canEdit = session.can('platform.role.edit')
const canDelete = session.can('platform.role.delete')

const view = useViewSettings('platform.role.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<Record<string, unknown>>({})
const all = ref<RoleView[]>([])
const loading = ref(false)
const settingsVisible = ref(false)
const formVisible = ref(false)
const formMode = ref<'create' | 'edit' | 'copy'>('create')
const current = ref<RoleView | null>(null)
const permissionVisible = ref(false)
const usersVisible = ref(false)

const rows = computed(() => {
  const keyword = String(applied.value.keyword ?? '').trim().toLowerCase()
  const enabled = applied.value.enabled
  return all.value.filter(
    (r) =>
      (!keyword || r.code.toLowerCase().includes(keyword) || r.name.toLowerCase().includes(keyword)) &&
      (enabled === undefined || enabled === null || r.enabled === enabled),
  )
})

async function load() {
  loading.value = true
  try {
    all.value = await roleApi.list()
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

function open(mode: 'create' | 'edit' | 'copy', role: RoleView | null) {
  formMode.value = mode
  current.value = role
  formVisible.value = true
}

function openPermissions(role: RoleView) {
  current.value = role
  permissionVisible.value = true
}

function openUsers(role: RoleView) {
  current.value = role
  usersVisible.value = true
}

async function remove(role: RoleView) {
  try {
    await ElMessageBox.confirm(t('role.deleteConfirm', { name: role.name }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await roleApi.remove(role.id)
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
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />
    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="open('create', null)">
        {{ t('common.create') }}
      </el-button>
    </div>
    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="330"
      @column-width="view.changeColumnWidth"
    >
      <template #cell-name="{ row }">
        {{ row.name }}
        <el-tag v-if="row.builtIn" size="small" class="builtin">{{ t('role.builtIn') }}</el-tag>
      </template>
      <template #cell-enabled="{ row }">
        <el-tag :type="row.enabled ? 'success' : 'info'">
          {{ row.enabled ? t('common.enabled') : t('common.disabled') }}
        </el-tag>
      </template>
      <template #cell-userCount="{ row }">
        <el-button link type="primary" @click="openUsers(row)">{{ row.userCount }}</el-button>
      </template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button v-if="canEdit" link type="primary" @click="open('edit', row)">{{ t('common.edit') }}</el-button>
        <el-button link type="primary" data-test="permissions" @click="openPermissions(row)">
          {{ canEdit && !row.builtIn ? t('role.configPermissions') : t('role.viewPermissions') }}
        </el-button>
        <el-button link type="primary" @click="openUsers(row)">{{ t('role.users') }}</el-button>
        <el-button v-if="canCreate" link type="primary" @click="open('copy', row)">{{ t('role.copy') }}</el-button>
        <el-button v-if="canDelete && !row.builtIn" link type="danger" @click="remove(row)">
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
    <RoleFormDialog v-model="formVisible" :mode="formMode" :role="current" @saved="load" />
    <RolePermissionDialog v-model="permissionVisible" :role="current" :editable="canEdit" @saved="load" />
    <RoleUsersDialog v-model="usersVisible" :role="current" :editable="canEdit" @changed="load" />
  </el-card>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
.builtin {
  margin-inline-start: 4px;
}
</style>
