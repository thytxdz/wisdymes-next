<script setup lang="ts">
// 角色新建、编辑、复制弹窗。复制：新角色有同样的权限，但不复制用户。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { roleApi, type RoleView } from '@/api/role'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ mode: 'create' | 'edit' | 'copy'; role: RoleView | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({ code: '', name: '', enabled: true, remark: '' })
const title = computed(() => t(`role.${props.mode}Title`))

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const r = props.role
  Object.assign(form, {
    code: props.mode === 'edit' ? (r?.code ?? '') : '',
    name: props.mode === 'edit' ? (r?.name ?? '') : props.mode === 'copy' ? `${r?.name ?? ''} - ${t('role.copySuffix')}` : '',
    enabled: r?.enabled ?? true,
    remark: props.mode === 'edit' ? (r?.remark ?? '') : '',
  })
})

async function save() {
  saving.value = true
  errors.value = {}
  try {
    const r = props.role
    if (props.mode === 'edit' && r) {
      await roleApi.update(r.id, { name: form.name, enabled: form.enabled, remark: form.remark, ext: r.ext, version: r.version })
    } else if (props.mode === 'copy' && r) {
      await roleApi.copy(r.id, form.code, form.name)
    } else {
      await roleApi.create({ code: form.code, name: form.name, remark: form.remark, ext: {} })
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
  <el-dialog v-model="visible" :title="title" width="520px">
    <el-alert v-if="mode === 'copy'" type="info" :closable="false" :title="t('role.copyHint', { name: role?.name })" class="hint-box" />
    <el-form label-width="100px" @submit.prevent="save">
      <el-form-item :label="t('role.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="mode === 'edit'" maxlength="64" />
      </el-form-item>
      <el-form-item :label="t('role.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="100" />
      </el-form-item>
      <el-form-item v-if="mode === 'edit'" :label="t('role.field.enabled')">
        <el-switch v-model="form.enabled" :disabled="role?.builtIn" />
        <div class="hint">{{ t('role.disableHint') }}</div>
      </el-form-item>
      <el-form-item v-if="mode !== 'copy'" :label="t('role.field.remark')" :error="errors.remark">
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
.hint-box {
  margin-block-end: 16px;
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
