<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { LOCALES, type AppLocale } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import { MENU } from './menu'

const { t } = useI18n()
const router = useRouter()
const session = useSessionStore()

const menu = computed(() =>
  MENU.map((group) => ({ ...group, items: group.items.filter((i) => !i.permission || session.can(i.permission)) })).filter(
    (group) => group.items.length > 0,
  ),
)

async function changeLocale(locale: AppLocale) {
  try {
    await session.changeLocale(locale)
  } catch (error) {
    showError(error)
  }
}

async function logout() {
  await session.logout()
  await router.push({ name: 'login' })
}
</script>

<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <router-link to="/" class="brand">{{ t('app.title') }}</router-link>
      <el-menu router :default-active="$route.path" :default-openeds="menu.map((g) => g.title)">
        <el-menu-item index="/">{{ t('nav.home') }}</el-menu-item>
        <el-sub-menu v-for="group in menu" :key="group.title" :index="group.title">
          <template #title>{{ t(group.title) }}</template>
          <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
            {{ t(item.title) }}
          </el-menu-item>
        </el-sub-menu>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="page-title">{{ $route.meta.title ? t($route.meta.title) : '' }}</span>
        <div class="header-right">
          <el-dropdown @command="changeLocale">
            <el-button text>{{ t('nav.language') }}</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="l in LOCALES" :key="l.value" :command="l.value">{{ l.label }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <span class="user">{{ session.me?.displayName }}</span>
          <el-button text @click="router.push({ name: 'change-password' })">{{ t('nav.changePassword') }}</el-button>
          <el-button text @click="logout">{{ t('nav.logout') }}</el-button>
        </div>
      </el-header>
      <el-main>
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout {
  height: 100%;
}
.aside {
  border-inline-end: 1px solid var(--el-border-color);
}
.brand {
  display: block;
  padding: 16px 20px;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-color-primary);
  text-decoration: none;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-block-end: 1px solid var(--el-border-color);
}
.page-title {
  font-size: 16px;
  font-weight: 600;
}
.header-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.user {
  color: var(--el-text-color-regular);
}
</style>
