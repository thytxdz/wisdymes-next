<script setup lang="ts">
import { ref } from 'vue'
import { showFailToast } from 'vant'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { LOCALES, saveDeviceLocale, setLocale, type AppLocale } from '@/locales'
import { useSessionStore } from '@/stores/session'

const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const username = ref('')
const password = ref('')
const busy = ref(false)

function changeLocale(value: AppLocale) {
  setLocale(value)
  saveDeviceLocale(value)
}

async function submit() {
  if (!username.value || !password.value) return
  busy.value = true
  try {
    await session.login(username.value.trim(), password.value)
    password.value = ''
    if (session.me?.mustChangePassword) {
      showFailToast(t('login.mustChangePassword'))
      await session.logout()
      return
    }
    await router.replace((route.query.redirect as string | undefined) ?? '/')
  } catch (error) {
    showFailToast(error instanceof ApiError ? error.message : t('common.networkError'))
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="page login">
    <h1>{{ t('common.appName') }}</h1>
    <van-form @submit="submit">
      <van-cell-group inset>
        <van-field v-model="username" :label="t('login.username')" autocomplete="username" data-test="username" />
        <van-field
          v-model="password"
          type="password"
          :label="t('login.password')"
          autocomplete="current-password"
          data-test="password"
        />
      </van-cell-group>
      <div class="actions">
        <van-button block type="primary" size="large" native-type="submit" :loading="busy" data-test="login">
          {{ t('login.submit') }}
        </van-button>
      </div>
    </van-form>
    <div class="locales">
      <van-button
        v-for="l in LOCALES"
        :key="l.value"
        size="small"
        :type="locale === l.value ? 'primary' : 'default'"
        plain
        @click="changeLocale(l.value)"
      >
        {{ l.label }}
      </van-button>
    </div>
  </div>
</template>

<style scoped>
.login h1 {
  text-align: center;
  margin: 48px 0 16px;
}
.actions {
  margin: 24px 16px 0;
}
.locales {
  display: flex;
  justify-content: center;
  gap: 8px;
}
</style>
