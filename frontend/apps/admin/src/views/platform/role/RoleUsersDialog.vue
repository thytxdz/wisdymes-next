<script setup lang="ts">
// 角色的用户：查看、移除，以及"添加用户"（左边按组织找、也可以搜索姓名或用户名，"未分配组织"里是没填组织的用户）。
import { ElMessageBox } from 'element-plus'
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { roleApi, type RoleUserView, type RoleView } from '@/api/role'
import { userApi, type UserView } from '@/api/user'
import OrgTreePanel, { type OrgSelection } from '@/components/org/OrgTreePanel.vue'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ role: RoleView | null; editable: boolean }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ changed: [] }>()

const { t } = useI18n()
const users = ref<RoleUserView[]>([])
const loading = ref(false)

const pickerVisible = ref(false)
const org = ref<OrgSelection>(null)
const keyword = ref('')
const candidates = ref<UserView[]>([])
const picked = ref<UserView[]>([])
const adding = ref(false)

watch(visible, (open) => {
  if (open) load()
})

async function load() {
  if (!props.role) return
  loading.value = true
  try {
    users.value = await roleApi.users(props.role.id)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function remove(user: RoleUserView) {
  if (!props.role) return
  try {
    await ElMessageBox.confirm(t('role.removeUserConfirm', { name: user.displayName, role: props.role.name }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await roleApi.removeUser(props.role.id, user.userId)
    showSuccess(t('role.userRemoved'))
    load()
    emit('changed')
  } catch (error) {
    showError(error)
  }
}

async function search() {
  try {
    const page = await userApi.search({
      keyword: keyword.value || undefined,
      orgUnitId: org.value && org.value !== 'unassigned' ? org.value : undefined,
      unassigned: org.value === 'unassigned' ? true : undefined,
      enabled: true,
      page: 1,
      size: 200,
    })
    const existing = new Set(users.value.map((u) => u.userId))
    candidates.value = page.items.filter((u) => !existing.has(u.id))
  } catch (error) {
    showError(error)
  }
}

function openPicker() {
  org.value = null
  keyword.value = ''
  picked.value = []
  pickerVisible.value = true
  search()
}

async function add() {
  if (!props.role || picked.value.length === 0) return
  adding.value = true
  try {
    await roleApi.addUsers(props.role.id, picked.value.map((u) => u.id))
    showSuccess(t('role.usersAdded', { count: picked.value.length }))
    pickerVisible.value = false
    load()
    emit('changed')
  } catch (error) {
    showError(error)
  } finally {
    adding.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('role.usersTitle', { name: role?.name })" width="720px">
    <div v-if="editable" class="toolbar">
      <el-button type="primary" data-test="add-users" @click="openPicker">{{ t('role.addUsers') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="users" border max-height="420">
      <el-table-column prop="username" :label="t('user.field.username')" width="140" />
      <el-table-column prop="displayName" :label="t('user.field.displayName')" width="140" />
      <el-table-column prop="orgUnitName" :label="t('user.field.org')" />
      <el-table-column :label="t('user.field.enabled')" width="90">
        <template #default="{ row }">{{ row.enabled ? t('common.enabled') : t('common.disabled') }}</template>
      </el-table-column>
      <el-table-column v-if="editable" :label="t('common.actions')" width="90">
        <template #default="{ row }">
          <el-button link type="danger" @click="remove(row)">{{ t('role.removeUser') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="pickerVisible" :title="t('role.addUsers')" width="820px" append-to-body>
      <div class="picker">
        <OrgTreePanel @select="(s) => ((org = s), search())" />
        <div class="picker-main">
          <el-input v-model="keyword" :placeholder="t('user.field.keyword')" clearable @keyup.enter="search" @clear="search">
            <template #append><el-button @click="search">{{ t('common.search') }}</el-button></template>
          </el-input>
          <el-table :data="candidates" border max-height="380" class="candidates" @selection-change="(rows: UserView[]) => (picked = rows)">
            <el-table-column type="selection" width="44" />
            <el-table-column prop="username" :label="t('user.field.username')" width="140" />
            <el-table-column prop="displayName" :label="t('user.field.displayName')" width="140" />
            <el-table-column prop="orgUnitName" :label="t('user.field.org')" />
          </el-table>
        </div>
      </div>
      <template #footer>
        <el-button @click="pickerVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :disabled="picked.length === 0" :loading="adding" @click="add">
          {{ t('role.addSelected', { count: picked.length }) }}
        </el-button>
      </template>
    </el-dialog>
  </el-dialog>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
.picker {
  display: flex;
  gap: 16px;
}
.picker-main {
  flex: 1;
  min-inline-size: 0;
}
.candidates {
  margin-block-start: 12px;
}
</style>
