<script setup lang="ts">
// 用户新建/编辑弹窗。所属组织可以不填，只能选启用的组织；角色可以多选。
// 新建时，所属组织默认为列表左边选中的组织（选的是"全部用户""未分配组织"或未启用的组织时为空）。
// 新建时填初始密码，用户第一次登录可能要求先改成自己的密码（看"登录与安全设置"）。
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { orgUnitApi, type OrgUnitView } from '@/api/orgUnit'
import type { RoleView } from '@/api/role'
import { userApi, type UserView } from '@/api/user'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { buildOrgTree } from '@/views/platform/org/orgTree'

const props = defineProps<{ user: UserView | null; roles: RoleView[]; defaultOrgUnitId?: number | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.user !== null)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const orgs = ref<OrgUnitView[]>([])
/** 只能选启用的组织；编辑时保留用户现在的组织（即使它后来被停用了） */
const orgTree = computed(() =>
  buildOrgTree(orgs.value).map(function disable(node): ReturnType<typeof buildOrgTree>[number] & { disabled: boolean } {
    return { ...node, disabled: node.status !== 'ACTIVE', children: node.children?.map(disable) }
  }),
)

const form = reactive({
  username: '',
  displayName: '',
  password: '',
  orgUnitId: null as number | null,
  roleIds: [] as number[],
  email: '',
  phone: '',
  enabled: true,
  remark: '',
})

async function loadOrgs() {
  orgs.value = await orgUnitApi.list().catch(() => [])
}

onMounted(loadOrgs)

/** 新建时的默认组织：只有启用的组织才能选 */
function defaultOrg() {
  const id = props.defaultOrgUnitId
  return id != null && orgs.value.some((o) => o.id === id && o.status === 'ACTIVE') ? id : null
}

watch(visible, async (open) => {
  if (!open) return
  errors.value = {}
  const u = props.user
  Object.assign(form, {
    username: u?.username ?? '',
    displayName: u?.displayName ?? '',
    password: '',
    orgUnitId: u?.orgUnitId ?? null,
    roleIds: u?.roles.map((r) => r.id) ?? [],
    email: u?.email ?? '',
    phone: u?.phone ?? '',
    enabled: u?.enabled ?? true,
    remark: u?.remark ?? '',
  })
  if (!u) {
    // 组织可能在别的页面刚启用过，打开弹窗时重新读一次再定默认值
    await loadOrgs()
    if (visible.value && form.orgUnitId === null) form.orgUnitId = defaultOrg()
  }
})

async function save() {
  saving.value = true
  errors.value = {}
  try {
    const u = props.user
    const common = {
      displayName: form.displayName,
      orgUnitId: form.orgUnitId ?? undefined,
      roleIds: form.roleIds,
      email: form.email || undefined,
      phone: form.phone || undefined,
      remark: form.remark,
    }
    if (u) {
      await userApi.update(u.id, { ...common, orgUnitId: form.orgUnitId, enabled: form.enabled, ext: u.ext, version: u.version })
    } else {
      await userApi.create({ ...common, username: form.username, password: form.password, ext: {} })
    }
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="isEdit ? t('user.editTitle') : t('user.createTitle')" width="600px">
    <el-form label-width="110px" @submit.prevent="save">
      <el-form-item :label="t('user.field.username')" required :error="errors.username">
        <el-input v-model="form.username" :disabled="isEdit" maxlength="64" />
        <div v-if="!isEdit" class="hint">{{ t('user.usernameHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('user.field.displayName')" required :error="errors.displayName">
        <el-input v-model="form.displayName" maxlength="100" />
      </el-form-item>
      <el-form-item v-if="!isEdit" :label="t('user.field.password')" required :error="errors.password">
        <el-input v-model="form.password" type="password" show-password autocomplete="new-password" />
      </el-form-item>
      <el-form-item :label="t('user.field.org')" :error="errors.orgUnitId">
        <el-tree-select
          v-model="form.orgUnitId"
          :data="orgTree"
          :props="{ label: 'name', children: 'children', disabled: 'disabled' }"
          node-key="id"
          value-key="id"
          check-strictly
          clearable
          filterable
          default-expand-all
          :placeholder="t('user.orgPlaceholder')"
          style="width: 100%"
        />
      </el-form-item>
      <el-form-item :label="t('user.field.roles')" :error="errors.roleIds">
        <el-select v-model="form.roleIds" multiple filterable style="width: 100%">
          <el-option v-for="r in roles" :key="r.id" :value="r.id" :label="r.name" :disabled="!r.enabled" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('user.field.email')" :error="errors.email">
        <el-input v-model="form.email" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('user.field.phone')" :error="errors.phone">
        <el-input v-model="form.phone" maxlength="50" />
      </el-form-item>
      <el-form-item v-if="isEdit" :label="t('user.field.enabled')">
        <el-switch v-model="form.enabled" />
      </el-form-item>
      <el-form-item :label="t('user.field.remark')" :error="errors.remark">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
