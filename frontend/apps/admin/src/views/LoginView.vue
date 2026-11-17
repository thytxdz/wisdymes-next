<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { LOCALES, setLocale, type AppLocale } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'

const { t, locale } = useI18n()
// 登录前也能切换语言；登录后以用户自己保存的语言为准
const loginLocale = computed({
  get: () => locale.value as AppLocale,
  set: (value: AppLocale) => setLocale(value),
})
const route = useRoute()
const router = useRouter()
const session = useSessionStore()

const form = reactive({ username: '', password: '' })
/** 为什么要重新登录：replaced 在别处登录被挤下线、terminated 被强制下线、expired 长时间没操作 */
const reason = computed(() =>
  typeof route.query.reason === 'string' && ['replaced', 'terminated', 'expired'].includes(route.query.reason)
    ? t(`login.reason.${route.query.reason}`)
    : '',
)
const submitting = ref(false)

async function submit() {
  if (!form.username || !form.password) {
    showError(new Error(t('login.required')))
    return
  }
  submitting.value = true
  try {
    await session.login(form.username, form.password)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    await router.replace(redirect)
  } catch (error) {
    showError(error)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page">
    <el-card class="card">
      <h2>{{ t('login.title') }}</h2>
      <el-alert v-if="reason" class="reason" type="warning" :closable="false" :title="reason" />
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item :label="t('login.username')">
          <el-input v-model="form.username" autocomplete="username" autofocus />
        </el-form-item>
        <el-form-item :label="t('login.password')">
          <el-input v-model="form.password" type="password" autocomplete="current-password" show-password />
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="submitting" class="submit">
          {{ t('login.submit') }}
        </el-button>
      </el-form>
      <div class="locales">
        <el-radio-group v-model="loginLocale" size="small">
          <el-radio-button v-for="l in LOCALES" :key="l.value" :value="l.value">{{ l.label }}</el-radio-button>
        </el-radio-group>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
  background: var(--el-fill-color-light);
}
.card {
  width: 360px;
}
.submit {
  width: 100%;
}
.locales {
  margin-block-start: 16px;
  text-align: center;
}
.reason {
  margin-block-end: 16px;
}
</style>
