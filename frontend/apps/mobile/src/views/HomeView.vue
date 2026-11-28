<script setup lang="ts">
// 首页（2026-11-26）：按权限显示能用的功能，大按钮。
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { LOCALES, saveDeviceLocale, setLocale, type AppLocale } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { tilesFor } from '@/utils/model'

const { t } = useI18n()
const router = useRouter()
const session = useSessionStore()
const tiles = computed(() => tilesFor(session.can))
const localeSheet = ref(false)

function pickLocale(item: { value: AppLocale }) {
  setLocale(item.value)
  saveDeviceLocale(item.value)
  localeSheet.value = false
}

async function logout() {
  await session.logout()
  await router.replace({ name: 'login' })
}
</script>

<template>
  <van-nav-bar :title="t('common.appName')">
    <template #right>
      <van-icon name="setting-o" size="22" @click="localeSheet = true" />
    </template>
  </van-nav-bar>
  <div class="page">
    <div class="muted">{{ t('home.hello', { name: session.me?.displayName ?? session.me?.username ?? '' }) }}</div>
    <div v-if="tiles.length === 0" class="muted">{{ t('common.noPermission') }}</div>
    <button
      v-for="tile in tiles"
      :key="tile.key"
      type="button"
      class="tile"
      :data-test="`tile-${tile.key}`"
      @click="router.push(tile.route)"
    >
      <van-icon :name="tile.icon" size="36" />
      <span class="text">
        <strong>{{ t(`home.tiles.${tile.key}`) }}</strong>
        <span class="muted">{{ t(`home.tileHint.${tile.key}`) }}</span>
      </span>
    </button>
    <van-button block plain size="large" @click="logout">{{ t('common.logout') }}</van-button>
  </div>
  <van-action-sheet
    v-model:show="localeSheet"
    :title="t('common.language')"
    :actions="LOCALES.map((l) => ({ name: l.label, value: l.value }))"
    @select="pickLocale"
  />
</template>

<style scoped>
.tile {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 20px;
  border: none;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 1px 3px rgb(0 0 0 / 6%);
  text-align: start;
  font-size: 18px;
  color: var(--van-primary-color);
}
.text {
  display: flex;
  flex-direction: column;
  gap: 4px;
  color: var(--van-text-color);
}
.text .muted {
  font-size: 14px;
}
</style>
