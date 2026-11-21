// 路由。meta.title 是菜单和标签页标题的翻译键；meta.permission 是打开页面需要的权限，没有就显示"无权限"；
// meta.key 是菜单编码（和 layouts/menu.ts 一致），用于菜单定制和页面使用统计。
// 新增页面：在 AdminLayout 的 children 里加一项，再到 layouts/menu.ts 里加菜单。
import { createRouter, createWebHistory } from 'vue-router'
import { setUnauthenticatedHandler } from '@/api/http'
import { pageUsageApi } from '@/api/pageUsage'
import { useDictStore } from '@/stores/dict'
import { useMenuStore } from '@/stores/menu'
import { useSessionStore } from '@/stores/session'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    permission?: string
    key?: string
    public?: boolean
  }
}

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
    {
      path: '/',
      component: () => import('@/layouts/AdminLayout.vue'),
      children: [
        { path: '', name: 'home', component: () => import('@/views/HomeView.vue'), meta: { title: 'nav.home' } },
        {
          // 产品和物料共用一个页面组件，按 scope 区分管理哪几种物料类型
          path: 'masterdata/products',
          name: 'product',
          component: () => import('@/views/masterdata/material/MaterialListView.vue'),
          props: { scope: 'product' },
          meta: { title: 'nav.product', permission: 'masterdata.material.read', key: 'masterdata.product' },
        },
        {
          path: 'masterdata/materials',
          name: 'material',
          component: () => import('@/views/masterdata/material/MaterialListView.vue'),
          props: { scope: 'material' },
          meta: { title: 'nav.material', permission: 'masterdata.material.read', key: 'masterdata.material' },
        },
        {
          path: 'masterdata/material-groups',
          name: 'material-group',
          component: () => import('@/views/masterdata/materialgroup/MaterialGroupListView.vue'),
          meta: { title: 'nav.materialGroup', permission: 'masterdata.materialGroup.read', key: 'masterdata.materialGroup' },
        },
        {
          // 客户和供应商共用一个页面组件，按 kind 区分
          path: 'masterdata/customers',
          name: 'customer',
          component: () => import('@/views/masterdata/partner/PartnerListView.vue'),
          props: { kind: 'customer' },
          meta: { title: 'nav.customer', permission: 'masterdata.customer.read', key: 'masterdata.customer' },
        },
        {
          path: 'masterdata/suppliers',
          name: 'supplier',
          component: () => import('@/views/masterdata/partner/PartnerListView.vue'),
          props: { kind: 'supplier' },
          meta: { title: 'nav.supplier', permission: 'masterdata.supplier.read', key: 'masterdata.supplier' },
        },
        {
          path: 'masterdata/operations',
          name: 'operation',
          component: () => import('@/views/masterdata/operation/OperationListView.vue'),
          meta: { title: 'nav.operation', permission: 'masterdata.operation.read', key: 'masterdata.operation' },
        },
        {
          path: 'masterdata/routes',
          name: 'route',
          component: () => import('@/views/masterdata/route/RouteListView.vue'),
          meta: { title: 'nav.route', permission: 'masterdata.route.read', key: 'masterdata.route' },
        },
        {
          // 编辑页（new 是新建）；菜单编码和列表相同，在"菜单定制"里隐藏列表时编辑页也打不开
          path: 'masterdata/routes/:id',
          name: 'route-edit',
          component: () => import('@/views/masterdata/route/RouteEditView.vue'),
          meta: { title: 'nav.routeEdit', permission: 'masterdata.route.read', key: 'masterdata.route' },
        },
        {
          path: 'masterdata/uoms',
          name: 'uom',
          component: () => import('@/views/masterdata/uom/UomListView.vue'),
          meta: { title: 'nav.uom', permission: 'masterdata.uom.read', key: 'masterdata.uom' },
        },
        {
          path: 'masterdata/plant',
          name: 'plant',
          component: () => import('@/views/masterdata/plant/PlantStructureView.vue'),
          meta: { title: 'nav.plant', permission: 'masterdata.plant.read', key: 'masterdata.plant' },
        },
        {
          path: 'masterdata/env-zones',
          name: 'env-zone',
          component: () => import('@/views/masterdata/envzone/EnvZoneListView.vue'),
          meta: { title: 'nav.envZone', permission: 'masterdata.envZone.read', key: 'masterdata.envZone' },
        },
        {
          path: 'platform/site',
          name: 'site',
          component: () => import('@/views/platform/site/SiteSettingsView.vue'),
          // 所有登录用户都能查看工厂信息，有 platform.site.edit 才能修改
          meta: { title: 'nav.site', key: 'platform.site' },
        },
        {
          path: 'platform/org-units',
          name: 'org-unit',
          component: () => import('@/views/platform/org/OrgUnitListView.vue'),
          meta: { title: 'nav.org', permission: 'platform.org.read', key: 'platform.org' },
        },
        {
          path: 'platform/users',
          name: 'user',
          component: () => import('@/views/platform/user/UserListView.vue'),
          meta: { title: 'nav.user', permission: 'platform.user.read', key: 'platform.user' },
        },
        {
          path: 'platform/roles',
          name: 'role',
          component: () => import('@/views/platform/role/RoleListView.vue'),
          meta: { title: 'nav.role', permission: 'platform.role.read', key: 'platform.role' },
        },
        {
          path: 'platform/menu',
          name: 'menu',
          component: () => import('@/views/platform/menu/MenuCustomizationView.vue'),
          meta: { title: 'nav.menu', permission: 'platform.menu.read', key: 'platform.menu' },
        },
        {
          path: 'platform/dicts',
          name: 'dict',
          component: () => import('@/views/platform/dict/DictConfigView.vue'),
          meta: { title: 'nav.dict', permission: '*.dict.read', key: 'platform.dict' },
        },
        {
          path: 'platform/code-rules',
          name: 'code-rule',
          component: () => import('@/views/platform/coderule/CodeRuleView.vue'),
          meta: { title: 'nav.codeRule', permission: '*.codeRule.read', key: 'platform.codeRule' },
        },
        {
          path: 'platform/config',
          name: 'config',
          component: () => import('@/views/platform/config/SystemConfigView.vue'),
          meta: { title: 'nav.config', permission: '*.config.read', key: 'platform.config' },
        },
        {
          path: 'platform/security',
          name: 'security',
          component: () => import('@/views/platform/config/SecuritySettingsView.vue'),
          meta: { title: 'nav.security', permission: 'platform.security.read', key: 'platform.security' },
        },
        {
          path: 'platform/sessions',
          name: 'session',
          component: () => import('@/views/platform/session/OnlineSessionView.vue'),
          meta: { title: 'nav.session', permission: 'platform.session.read', key: 'platform.session' },
        },
        {
          path: 'platform/login-logs',
          name: 'login-log',
          component: () => import('@/views/platform/session/LoginLogView.vue'),
          meta: { title: 'nav.loginLog', permission: 'platform.loginLog.read', key: 'platform.loginLog' },
        },
        {
          path: 'platform/page-usage',
          name: 'page-usage',
          component: () => import('@/views/platform/usage/PageUsageView.vue'),
          meta: { title: 'nav.pageUsage', permission: 'platform.pageUsage.read', key: 'platform.pageUsage' },
        },
        {
          path: 'change-password',
          name: 'change-password',
          component: () => import('@/views/ChangePasswordView.vue'),
          meta: { title: 'password.title' },
        },
        { path: 'forbidden', name: 'forbidden', component: () => import('@/views/ForbiddenView.vue') },
        { path: ':pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue') },
      ],
    },
  ],
})

router.beforeEach(async (to) => {
  const session = useSessionStore()
  await session.load()
  if (to.meta.public) return true
  if (!session.me) return { name: 'login', query: { redirect: to.fullPath } }
  // 用初始密码登录（或密码过期）的用户，改密码之前哪里都去不了（后端也会拒绝其他接口）
  if (session.me.mustChangePassword && to.name !== 'change-password') return { name: 'change-password' }
  if (to.meta.permission && !session.can(to.meta.permission)) return { name: 'forbidden' }
  // 在"菜单定制"里被隐藏的页面，直接输入网址也打不开
  const menu = useMenuStore()
  await Promise.all([menu.load(), useDictStore().load()])
  if (to.meta.key && menu.hidden(to.meta.key)) return { name: 'forbidden' }
  return true
})

// 页面使用统计：只告诉后端"这个页面被打开了一次"，不带任何用户信息
router.afterEach((to, from) => {
  if (to.meta.key && to.path !== from.path && useSessionStore().me) pageUsageApi.view(to.meta.key)
})

// 会话失效（服务端返回 401）时回到登录页，并说明原因（被挤下线、被强制下线、长时间没操作）；登录后回到原来的页面
const REASONS: Record<string, string> = {
  'platform.auth.sessionReplaced': 'replaced',
  'platform.auth.sessionTerminated': 'terminated',
  'platform.auth.sessionExpired': 'expired',
}
setUnauthenticatedHandler((code) => {
  const session = useSessionStore()
  session.me = null
  const current = router.currentRoute.value
  if (!current.meta.public) {
    router.push({ name: 'login', query: { redirect: current.fullPath, reason: REASONS[code] } })
  }
})
