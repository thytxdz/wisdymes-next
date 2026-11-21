<script setup lang="ts">
// 用户管理：左边按组织筛选（含"未分配组织"），右边是用户列表。
// 列表页照物料样板写（查询栏、表格、"设置"都用公共组件），按钮按权限显示。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { roleApi, type RoleView } from '@/api/role'
import { userApi, type UserSearch, type UserView } from '@/api/user'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import OrgTreePanel, { type OrgSelection } from '@/components/org/OrgTreePanel.vue'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import UserFormDialog from './UserFormDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'user.field.keyword', type: 'text' },
  {
    key: 'enabled',
    label: 'user.field.enabled',
    type: 'select',
    width: 100,
    options: [
      { value: true, label: 'common.enabled' },
      { value: false, label: 'common.disabled' },
    ],
  },
]

const COLUMNS: ListColumn[] = [
  { key: 'username', label: 'user.field.username', width: 130 },
  { key: 'displayName', label: 'user.field.displayName', width: 130 },
  { key: 'orgUnitName', label: 'user.field.org', width: 150 },
  { key: 'roles', label: 'user.field.roles', width: 200 },
  { key: 'enabled', label: 'user.field.enabled', width: 110 },
  { key: 'email', label: 'user.field.email', width: 180, visible: false },
  { key: 'phone', label: 'user.field.phone', width: 130, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('platform.user.create')
const canEdit = session.can('platform.user.edit')
const canDelete = session.can('platform.user.delete')
const canReset = session.can('platform.user.resetPassword')

const view = useViewSettings('platform.user.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<UserSearch & Record<string, unknown>>({ page: 1, size: 20 })
const org = ref<OrgSelection>(null)
const rows = ref<UserView[]>([])
const total = ref(0)
const loading = ref(false)
const roles = ref<RoleView[]>([])
const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<UserView | null>(null)

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value, { page: 1 })
}

async function load() {
  loading.value = true
  try {
    const page = await userApi.search({
      ...query,
      orgUnitId: org.value && org.value !== 'unassigned' ? org.value : undefined,
      unassigned: org.value === 'unassigned' ? true : undefined,
    })
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function selectOrg(selection: OrgSelection) {
  org.value = selection
  query.page = 1
  load()
}

function openCreate() {
  editing.value = null
  formVisible.value = true
}

function openEdit(row: UserView) {
  editing.value = row
  formVisible.value = true
}

async function resetPassword(row: UserView) {
  let password: string
  try {
    const result = await ElMessageBox.prompt(t('user.resetPrompt', { name: row.displayName }), t('user.resetPassword'), {
      inputType: 'password',
      inputValidator: (value: string) => !!value || t('user.passwordRequired'),
    })
    password = result.value
  } catch {
    return
  }
  try {
    await userApi.resetPassword(row.id, password)
    showSuccess(t('user.passwordReset'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function unlock(row: UserView) {
  try {
    await userApi.unlock(row.id)
    showSuccess(t('user.unlocked'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function remove(row: UserView) {
  try {
    await ElMessageBox.confirm(t('user.deleteConfirm', { name: row.displayName }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await userApi.remove(row.id)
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
  roles.value = await roleApi.list().catch(() => [])
})
</script>

<template>
  <el-card>
    <div class="layout">
      <OrgTreePanel @select="selectOrg" />
      <div class="main">
        <SearchBar
          v-model="query"
          :fields="view.searchFields.value"
          @search="((query.page = 1), load())"
          @reset="(applyDefaults(), load())"
          @settings="settingsVisible = true"
        />
        <div class="toolbar">
          <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate">
            {{ t('common.create') }}
          </el-button>
        </div>
        <ListTable
          :columns="view.tableColumns.value"
          :data="rows"
          :loading="loading"
          :actions-width="280"
          @column-width="view.changeColumnWidth"
        >
          <template #cell-roles="{ row }">{{ row.roles.map((r: { name: string }) => r.name).join('、') }}</template>
          <template #cell-enabled="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'">
              {{ row.enabled ? t('common.enabled') : t('common.disabled') }}
            </el-tag>
            <el-tag v-if="row.lockedUntil" type="danger" class="locked">{{ t('user.locked') }}</el-tag>
          </template>
          <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
          <template v-if="canEdit || canDelete || canReset" #actions="{ row }">
            <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
            <el-button v-if="canReset" link type="primary" data-test="reset" @click="resetPassword(row)">
              {{ t('user.resetPassword') }}
            </el-button>
            <el-button v-if="canEdit && row.lockedUntil" link type="warning" @click="unlock(row)">
              {{ t('user.unlock') }}
            </el-button>
            <el-button v-if="canDelete" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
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
      </div>
    </div>
    <ViewSettingsDialog
      v-model="settingsVisible"
      :fields="view.searchFields.value"
      :defaults="view.defaults.value"
      :columns="view.tableColumns.value"
      :save="view.save"
      :reset="view.reset"
    />
    <UserFormDialog
      v-model="formVisible"
      :user="editing"
      :roles="roles"
      :default-org-unit-id="org && org !== 'unassigned' ? org : null"
      @saved="load"
    />
  </el-card>
</template>

<style scoped>
.layout {
  display: flex;
  gap: 16px;
}
.main {
  flex: 1;
  min-inline-size: 0;
}
.toolbar {
  margin-block-end: 12px;
}
.locked {
  margin-inline-start: 4px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
