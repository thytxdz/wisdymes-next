<script setup lang="ts">
// 修改密码。用初始密码登录、密码过期、或密码不符合当前规则（设置为强制修改时）的用户会被带到这里，改完才能使用系统。
// 密码规则来自"登录与安全设置"。
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { authApi, type PasswordRules } from '@/api/auth'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const { t } = useI18n()
const router = useRouter()
const session = useSessionStore()

const form = reactive({ current: '', next: '', confirm: '' })
const saving = ref(false)
const rules = ref<PasswordRules | null>(null)
/** 为什么要改：已过期、不符合当前规则、初始密码 */
const reason = computed(() => {
  const notice = session.me?.passwordNotice
  if (notice === 'EXPIRED') return t('password.expired')
  if (notice === 'WEAK') return t('password.weak')
  return session.me?.mustChangePassword ? t('password.mustChange') : ''
})

onMounted(async () => {
  rules.value = await authApi.passwordRules().catch(() => null)
})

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
    <el-alert v-if="reason" type="warning" :closable="false" :title="reason" />
    <el-form label-position="top" class="form" @submit.prevent="submit">
      <el-form-item :label="t('password.current')">
        <el-input v-model="form.current" type="password" autocomplete="current-password" show-password />
      </el-form-item>
      <el-form-item :label="t('password.new')">
        <el-input v-model="form.next" type="password" autocomplete="new-password" show-password />
        <div v-if="rules" class="hint">{{ t('password.rule', { min: rules.minLength, classes: rules.minCharClasses }) }}</div>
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
