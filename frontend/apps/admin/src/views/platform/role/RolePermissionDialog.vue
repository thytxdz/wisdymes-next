<script setup lang="ts">
// 配置角色的权限：按"模块 → 对象 → 动作"勾选，每个对象一行，动作（查看、新增、编辑、删除、导出、导入和特殊动作）横着排。
// 自己没有的权限不能勾选（不能授予自己没有的权限，后端也会检查）；内置的系统管理员拥有全部权限，只能查看。
// 保存后立即生效，用户不用重新登录。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { roleApi, type PermissionGroupNode, type PermissionModule, type RoleView } from '@/api/role'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ role: RoleView | null; editable: boolean }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const session = useSessionStore()
const tree = ref<PermissionModule[]>([])
const checked = ref(new Set<string>())
const all = ref(false)
const version = ref(0)
const loading = ref(false)
const saving = ref(false)

const readonly = computed(() => !props.editable || all.value)
const count = computed(() => (all.value ? allPermissions().length : checked.value.size))

watch(visible, async (open) => {
  if (!open || !props.role) return
  loading.value = true
  try {
    const [modules, current] = await Promise.all([roleApi.permissionTree(), roleApi.permissions(props.role.id)])
    tree.value = modules
    all.value = current.all
    version.value = current.version
    checked.value = new Set(current.permissions)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
})

function allPermissions() {
  return tree.value.flatMap((m) => m.groups.flatMap((g) => g.actions.map((a) => a.permission)))
}

function isChecked(permission: string) {
  return all.value || checked.value.has(permission)
}

/** 自己没有的权限不能新勾选；已经勾上的可以取消 */
function isDisabled(permission: string) {
  return readonly.value || (!session.can(permission) && !checked.value.has(permission))
}

function toggle(permission: string, value: boolean) {
  const next = new Set(checked.value)
  if (value) next.add(permission)
  else next.delete(permission)
  checked.value = next
}

function groupState(permissions: string[]) {
  const on = permissions.filter(isChecked).length
  return { all: on === permissions.length && on > 0, some: on > 0 && on < permissions.length }
}

function toggleMany(permissions: string[], value: boolean) {
  const next = new Set(checked.value)
  for (const p of permissions) {
    if (isDisabled(p)) continue
    if (value) next.add(p)
    else next.delete(p)
  }
  checked.value = next
}

const groupPermissions = (g: PermissionGroupNode) => g.actions.map((a) => a.permission)
const modulePermissions = (m: PermissionModule) => m.groups.flatMap(groupPermissions)

async function save() {
  if (!props.role) return
  saving.value = true
  try {
    const saved = await roleApi.savePermissions(props.role.id, [...checked.value], version.value)
    version.value = saved.version
    showSuccess(t('role.permissionsSaved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('role.permissionsTitle', { name: role?.name })" width="860px" top="5vh">
    <div v-loading="loading" class="body">
      <el-alert v-if="all" type="info" :closable="false" :title="t('role.allPermissions')" class="note" />
      <el-alert v-else-if="editable" type="info" :closable="false" :title="t('role.permissionsHint')" class="note" />
      <section v-for="module in tree" :key="module.code" class="module">
        <div class="module-head">
          <el-checkbox
            :model-value="groupState(modulePermissions(module)).all"
            :indeterminate="groupState(modulePermissions(module)).some"
            :disabled="readonly"
            @change="(v: unknown) => toggleMany(modulePermissions(module), !!v)"
          >
            <strong>{{ module.label }}</strong>
          </el-checkbox>
        </div>
        <div v-for="group in module.groups" :key="group.code" class="group" :data-test="group.code">
          <el-checkbox
            class="group-name"
            :model-value="groupState(groupPermissions(group)).all"
            :indeterminate="groupState(groupPermissions(group)).some"
            :disabled="readonly"
            @change="(v: unknown) => toggleMany(groupPermissions(group), !!v)"
          >
            {{ group.label }}
          </el-checkbox>
          <div class="actions">
            <el-checkbox
              v-for="action in group.actions"
              :key="action.permission"
              :model-value="isChecked(action.permission)"
              :disabled="isDisabled(action.permission)"
              :data-test="action.permission"
              @change="(v: unknown) => toggle(action.permission, !!v)"
            >
              {{ action.label }}
            </el-checkbox>
          </div>
        </div>
      </section>
    </div>
    <template #footer>
      <span class="count">{{ t('role.permissionCount', { count }) }}</span>
      <el-button @click="visible = false">{{ readonly ? t('common.close') : t('common.cancel') }}</el-button>
      <el-button v-if="!readonly" type="primary" :loading="saving" data-test="save" @click="save">
        {{ t('common.save') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.body {
  max-block-size: 65vh;
  overflow: auto;
}
.note {
  margin-block-end: 12px;
}
.module {
  margin-block-end: 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}
.module-head {
  padding: 6px 12px;
  background: var(--el-fill-color-light);
}
.group {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 6px 12px;
  border-block-start: 1px solid var(--el-border-color-extra-light);
}
.group-name {
  inline-size: 180px;
  flex: none;
}
.actions {
  display: flex;
  flex-wrap: wrap;
  column-gap: 4px;
}
.count {
  margin-inline-end: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
