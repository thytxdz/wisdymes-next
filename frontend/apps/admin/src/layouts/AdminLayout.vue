<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { LOCALES, type AppLocale } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import { useMenuStore } from '@/stores/menu'
import { MENU } from './menu'
import { ancestorKeys, flattenPages, searchPages, type PageEntry } from './menuSearch'
import { resolveMenu } from './resolveMenu'
import { useAsideCollapsed } from './useAsideCollapsed'
import { Expand, Fold, Search } from '@element-plus/icons-vue'
import { HOME_ICON, moduleIcon } from './menuIcons'

const { t, locale } = useI18n()
const router = useRouter()
const route = useRoute()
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

/** 头像上显示的字：显示名的第一个字（英文转大写） */
const initial = computed(() => (session.me?.displayName ?? '').trim().charAt(0).toUpperCase())

function onUserCommand(command: string) {
  if (command === 'logout') void logout()
  else void router.push({ name: 'change-password' })
}

// 页面搜索：在当前用户能看到的菜单里按名称找页面，选中后跳转。⌘K / Ctrl+K 聚焦搜索框
const searchText = ref('')
const searchBox = ref<{ focus: () => void } | null>(null)
const pages = computed(() => [{ title: t('nav.home'), trail: '', path: '/' }, ...flattenPages(menu.value)])
type Suggestion = PageEntry | { empty: true; title: string }

function fetchPages(query: string, show: (items: Suggestion[]) => void) {
  if (!query.trim()) return show([])
  const found = searchPages(pages.value, query)
  show(found.length ? found : [{ empty: true, title: t('nav.searchEmpty') }])
}

function openPage(item: Record<string, unknown>) {
  if ('empty' in item) return
  searchText.value = ''
  void router.push(item.path as string)
}

// 换页面时（点菜单、搜索、浏览器前进后退）展开新页面所在的模块，其他模块按 unique-opened 自动收起
const menuRef = ref<{ open: (index: string) => void } | null>(null)
const currentKeys = computed(() => ancestorKeys(menu.value, route.path))
watch(currentKeys, (keys) => {
  if (collapsed.value) return
  for (const key of keys) menuRef.value?.open(key)
})

/** 顶栏的所属模块路径，例如“基础数据 / 工厂模型”；不在菜单里的页面（如修改密码）不显示 */
const trail = computed(() => pages.value.find((p) => p.path === route.path)?.trail ?? '')

// 左侧目录可以收起，给内容区让出空间；收起时按 ⌘K / Ctrl+K 会先展开再聚焦搜索框
const { collapsed, toggle: toggleAside } = useAsideCollapsed()

const isMac = navigator.platform.toLowerCase().includes('mac')
/** 聚焦搜索框；目录收起时先展开 */
async function focusSearch() {
  if (collapsed.value) {
    collapsed.value = false
    await nextTick()
  }
  searchBox.value?.focus()
}

function onKeydown(event: KeyboardEvent) {
  if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    void focusSearch()
  }
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <el-container class="layout">
    <!-- 目录收起后只留一列图标（72px），鼠标移到一级模块的图标上弹出它的菜单 -->
    <el-aside :width="collapsed ? '72px' : '248px'" class="aside" :class="{ collapsed }">
      <div class="aside-inner">
        <!-- 左上角：客户的标志 + 产品名。标志文件在 public/brand/customer-logo.svg，换客户时替换这个文件 -->
        <router-link to="/" class="brand">
          <img class="customer-logo" src="/brand/customer-logo.svg" :alt="t('app.customerLogo')" />
          <template v-if="!collapsed">
            <span class="brand-divider" aria-hidden="true" />
            <span class="product">{{ t('app.title') }}</span>
          </template>
        </router-link>
        <el-tooltip v-if="collapsed" :content="t('nav.searchPlaceholder')" placement="right">
          <button type="button" class="rail-search" :aria-label="t('nav.searchPlaceholder')" @click="focusSearch">
            <el-icon :size="18"><Search /></el-icon>
          </button>
        </el-tooltip>
        <div v-else class="search-wrap">
        <el-autocomplete
          ref="searchBox"
          v-model="searchText"
          class="page-search"
          :placeholder="t('nav.searchPlaceholder')"
          :fetch-suggestions="fetchPages"
          :trigger-on-focus="false"
          value-key="title"
          popper-class="page-search-popper"
          highlight-first-item
          @select="openPage"
        >
          <template #prefix>
            <el-icon class="search-icon"><Search /></el-icon>
          </template>
          <template #suffix>
            <kbd class="shortcut">{{ isMac ? '⌘K' : 'Ctrl K' }}</kbd>
          </template>
          <template #default="{ item }">
            <div v-if="item.empty" class="search-empty">{{ item.title }}</div>
            <div v-else class="search-item">
              <span class="search-title">{{ item.title }}</span>
              <span v-if="item.trail" class="search-trail">{{ item.trail }}</span>
            </div>
          </template>
        </el-autocomplete>
        </div>
        <!-- 只展开当前页面所在的模块；同一级同时只展开一个（unique-opened），目录不会越点越长。
             收起、展开时重新创建菜单：Element Plus 收起时会关掉所有模块，展开后要重新按当前页面展开 -->
        <el-menu
          ref="menuRef"
          :key="collapsed ? 'rail' : 'full'"
          class="nav"
          router
          unique-opened
          :collapse="collapsed"
          :collapse-transition="false"
          :default-active="$route.path"
          :default-openeds="collapsed ? [] : currentKeys"
        >
          <el-menu-item index="/">
            <el-icon><component :is="HOME_ICON" /></el-icon>
            <template #title>{{ t('nav.home') }}</template>
          </el-menu-item>
          <el-sub-menu v-for="group in menu" :key="group.key" :index="group.key" popper-class="nav-flyout">
            <template #title>
              <el-icon><component :is="moduleIcon(group.key)" /></el-icon>
              <span>{{ group.title }}</span>
            </template>
            <!-- 弹出的菜单第一行显示模块名称，一眼知道是哪个模块 -->
            <li v-if="collapsed" class="flyout-title">{{ group.title }}</li>
            <template v-for="child in group.children" :key="child.key">
              <el-sub-menu v-if="child.kind === 'group'" :index="child.key" popper-class="nav-flyout">
                <template #title>{{ child.title }}</template>
                <template v-for="leaf in child.children" :key="leaf.key">
                  <el-menu-item v-if="leaf.kind === 'item'" :index="leaf.path">{{ leaf.title }}</el-menu-item>
                </template>
              </el-sub-menu>
              <el-menu-item v-else :index="child.path">{{ child.title }}</el-menu-item>
            </template>
          </el-sub-menu>
        </el-menu>
      </div>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="header-left">
          <el-tooltip :content="collapsed ? t('nav.expandMenu') : t('nav.collapseMenu')" placement="bottom">
            <button
              type="button"
              class="aside-toggle"
              :aria-label="collapsed ? t('nav.expandMenu') : t('nav.collapseMenu')"
              :aria-expanded="!collapsed"
              @click="toggleAside"
            >
              <el-icon :size="18"><Expand v-if="collapsed" /><Fold v-else /></el-icon>
            </button>
          </el-tooltip>
          <div class="page-heading">
            <span v-if="trail" class="trail">{{ trail }}</span>
            <span class="page-title">{{ $route.meta.title ? menuStore.titleOf($route.meta.key, $route.meta.title) : '' }}</span>
          </div>
        </div>
        <div class="header-right">
          <el-dropdown @command="changeLocale">
            <el-button text>{{ t('nav.language') }}</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="l in LOCALES" :key="l.value" :command="l.value">{{ l.label }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-dropdown trigger="click" @command="onUserCommand">
            <button type="button" class="user-chip">
              <span class="avatar" aria-hidden="true">{{ initial }}</span>
              <span class="user">{{ session.me?.displayName }}</span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="change-password">{{ t('nav.changePassword') }}</el-dropdown-item>
                <el-dropdown-item command="logout" divided>{{ t('nav.logout') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main">
        <!-- 按路由名称区分组件实例：产品和物料共用一个页面组件，切换时要重新创建 -->
        <router-view v-slot="{ Component, route }">
          <component :is="Component" :key="route.name" />
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
/* 整体：左侧目录是浅灰蓝底色的独立一栏，用一条竖线和右侧分开；右侧顶栏和内容都是白底 */
.layout {
  height: 100%;
  background: var(--el-bg-color);
}
.aside {
  overflow: hidden;
  background: var(--wm-surface-tint);
  border-inline-end: 1px solid var(--el-border-color-light);
  transition: width 0.2s ease;
}

.aside-inner {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding-block-end: 12px;
  box-sizing: border-box;
}

/* 收起后：标志缩小居中，搜索变成一个图标按钮，菜单只显示一级图标 */
.collapsed .brand {
  justify-content: center;
  padding-inline: 0;
}
.collapsed .customer-logo {
  height: auto;
  width: 44px;
}
.rail-search {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  margin: 4px auto 8px;
  padding: 0;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  background: var(--el-bg-color);
  color: var(--el-text-color-secondary);
  cursor: pointer;
}
.rail-search:hover {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary-light-5);
}
.collapsed .nav {
  padding-inline: 12px;
}
.nav.el-menu--collapse {
  width: auto;
}
.nav.el-menu--collapse :deep(.el-menu-item),
.nav.el-menu--collapse :deep(.el-sub-menu__title) {
  justify-content: center;
  padding: 0 !important;
}
.nav.el-menu--collapse :deep(.el-sub-menu.is-active > .el-sub-menu__title) {
  background: var(--wm-tonal-bg);
  color: var(--wm-tonal-text);
}
.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 16px 20px 12px;
  color: var(--el-text-color-primary);
  text-decoration: none;
}
.customer-logo {
  display: block;
  height: 40px;
  width: auto;
}
.brand-divider {
  width: 1px;
  height: 24px;
  background: var(--el-border-color);
}
.product {
  font-size: 16px;
  font-weight: 500;
  color: var(--el-text-color-regular);
  letter-spacing: -0.01em;
}

/* 页面搜索框：白底，放在标志下面 */
/* 外面包一层 div 控制宽度：左右各留 20px，不要贴到侧栏边缘 */
.search-wrap {
  padding: 4px 20px 12px;
}
.page-search {
  width: 100%;
}
.page-search :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--el-border-color-light) inset;
  background: var(--el-bg-color);
}
.page-search :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--el-color-primary) inset, var(--wm-focus-ring);
}
.search-icon {
  color: var(--el-text-color-secondary);
}
.shortcut {
  padding: 0 6px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
  font-family: inherit;
  font-size: 11px;
  line-height: 18px;
  color: var(--el-text-color-secondary);
}

/* 菜单：透明底，菜单项圆角 8，选中项浅蓝底深蓝字 */
.nav {
  --el-menu-bg-color: transparent;
  --el-menu-hover-bg-color: var(--wm-surface-tint-strong);
  --el-menu-text-color: var(--el-text-color-primary);
  --el-menu-active-color: var(--wm-tonal-text);
  --el-menu-item-height: 40px;
  --el-menu-sub-item-height: 40px;
  --el-menu-item-font-size: 14px;
  --el-menu-base-level-padding: 16px;
  --el-menu-level-padding: 24px;
  flex: 1;
  overflow-y: auto;
  border-inline-end: none;
  padding-inline: 12px;
}
.nav :deep(.el-menu) {
  border-inline-end: none;
}
.nav :deep(.el-menu-item),
.nav :deep(.el-sub-menu__title) {
  margin-block: 2px;
  border-radius: 8px;
}
.nav :deep(.el-sub-menu__title) {
  font-weight: 500;
}
.nav :deep(.el-menu-item.is-active) {
  background: var(--wm-tonal-bg);
  font-weight: 500;
}

/* 顶栏：所属模块（小字）+ 页面名称在一行，高度压到 56px，下边一条细线 */
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 56px;
  padding: 0 24px;
  border-block-end: 1px solid var(--el-border-color-lighter);
}
.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.aside-toggle {
  display: inline-grid;
  place-items: center;
  width: 32px;
  height: 32px;
  margin-inline-start: -8px;
  padding: 0;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--el-text-color-secondary);
  cursor: pointer;
}
.aside-toggle:hover {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
}
.page-heading {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
}
.trail {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.trail::after {
  content: ' /';
}
.page-title {
  font-size: 18px;
  font-weight: 500;
  color: var(--el-text-color-primary);
  white-space: nowrap;
}
.header-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 12px 4px 4px;
  border: none;
  border-radius: 8px;
  background: transparent;
  font: inherit;
  cursor: pointer;
}
.user-chip:hover {
  background: var(--wm-surface-tint-strong);
}
.avatar {
  display: inline-grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--el-color-primary);
  color: #fff;
  font-size: 14px;
  font-weight: 500;
}
.user {
  color: var(--el-text-color-regular);
}

/* 主区域：真正滚动的是 el-main，配置页的固定保存栏依赖它的内边距，不要把滚动移到别的元素上 */
.main {
  background: var(--el-bg-color);
}
</style>

<!-- 搜索结果下拉框、收起后弹出的菜单都挂在 body 下，不能用 scoped 样式 -->
<style>
.nav-flyout .el-menu--popup {
  min-width: 200px;
  padding: 6px;
  border-radius: 12px;
}
.nav-flyout .el-menu-item,
.nav-flyout .el-sub-menu__title {
  height: 40px;
  line-height: 40px;
  border-radius: 8px;
}
.nav-flyout .el-menu-item.is-active {
  background: var(--wm-tonal-bg);
  color: var(--wm-tonal-text);
  font-weight: 500;
}
.nav-flyout .flyout-title {
  padding: 8px 12px 6px;
  font-size: 12px;
  font-weight: 500;
  color: var(--el-text-color-secondary);
  list-style: none;
}
.page-search-popper .search-item {
  display: flex;
  flex-direction: column;
  padding-block: 6px;
  line-height: 1.4;
}
.page-search-popper .search-title {
  color: var(--el-text-color-primary);
}
.page-search-popper .search-trail {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.page-search-popper .search-empty {
  color: var(--el-text-color-secondary);
  cursor: default;
}
.page-search-popper .el-autocomplete-suggestion li {
  border-radius: 8px;
}
.page-search-popper .el-autocomplete-suggestion__list {
  padding: 4px;
}
</style>
