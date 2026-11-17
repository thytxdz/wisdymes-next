<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { LOCALES, type AppLocale } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import { useMenuStore } from '@/stores/menu'
import { MENU } from './menu'
import { groupKeys, resolveMenu } from './resolveMenu'

const { t, locale } = useI18n()
const router = useRouter()
const session = useSessionStore()

const menuStore = useMenuStore()
// 代码里声明的菜单 + 客户的菜单定制（改名、隐藏、排序、换模块），再按权限过滤。最多三级：一级模块 → 二级模块 → 页面
const menu = computed(() =>
  resolveMenu(MENU, menuStore.overrides, locale.value, (key) => t(key), (p) => session.can(p)),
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
      <el-menu router :default-active="$route.path" :default-openeds="groupKeys(menu)">
        <el-menu-item index="/">{{ t('nav.home') }}</el-menu-item>
        <el-sub-menu v-for="group in menu" :key="group.key" :index="group.key">
          <template #title>{{ group.title }}</template>
          <template v-for="child in group.children" :key="child.key">
            <el-sub-menu v-if="child.kind === 'group'" :index="child.key">
              <template #title>{{ child.title }}</template>
              <template v-for="leaf in child.children" :key="leaf.key">
                <el-menu-item v-if="leaf.kind === 'item'" :index="leaf.path">{{ leaf.title }}</el-menu-item>
              </template>
            </el-sub-menu>
            <el-menu-item v-else :index="child.path">{{ child.title }}</el-menu-item>
          </template>
        </el-sub-menu>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="page-title">{{ $route.meta.title ? menuStore.titleOf($route.meta.key, $route.meta.title) : '' }}</span>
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
