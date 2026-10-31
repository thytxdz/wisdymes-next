<script setup lang="ts">
// 修改密码。用初始密码登录的用户会被强制带到这里，改完才能使用系统。
import { reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const { t } = useI18n()
const router = useRouter()
const session = useSessionStore()

const form = reactive({ current: '', next: '', confirm: '' })
const saving = ref(false)

async function submit() {
  if (!form.current || !form.next || !form.confirm) return showError(new Error(t('password.required')))
  if (form.next !== form.confirm) return showError(new Error(t('password.mismatch')))
  saving.value = true
  try {
    await session.changePassword(form.current, form.next)
    showSuccess(t('password.changed'))
    await router.replace('/')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-card class="card">
    <el-alert v-if="session.me?.mustChangePassword" type="warning" :closable="false" :title="t('password.mustChange')" />
    <el-form label-position="top" class="form" @submit.prevent="submit">
      <el-form-item :label="t('password.current')">
        <el-input v-model="form.current" type="password" autocomplete="current-password" show-password />
      </el-form-item>
      <el-form-item :label="t('password.new')">
        <el-input v-model="form.next" type="password" autocomplete="new-password" show-password />
        <div class="hint">{{ t('password.rule') }}</div>
      </el-form-item>
      <el-form-item :label="t('password.confirm')">
        <el-input v-model="form.confirm" type="password" autocomplete="new-password" show-password />
      </el-form-item>
      <el-button type="primary" native-type="submit" :loading="saving">{{ t('common.save') }}</el-button>
    </el-form>
  </el-card>
</template>

<style scoped>
.card {
  max-width: 420px;
}
.form {
  margin-block-start: 16px;
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
