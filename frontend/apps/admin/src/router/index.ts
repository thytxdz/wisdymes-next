// 路由。meta.title 是菜单和标签页标题的翻译键；meta.permission 是打开页面需要的权限，没有就显示"无权限"。
// 新增页面：在 AdminLayout 的 children 里加一项，再到 layouts/menu.ts 里加菜单。
import { createRouter, createWebHistory } from 'vue-router'
import { setUnauthenticatedHandler } from '@/api/http'
import { useSessionStore } from '@/stores/session'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    permission?: string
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
          path: 'masterdata/materials',
          name: 'material',
          component: () => import('@/views/masterdata/material/MaterialListView.vue'),
          meta: { title: 'nav.material', permission: 'masterdata.material.read' },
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
  // 用初始密码登录的用户，改密码之前哪里都去不了（后端也会拒绝其他接口）
  if (session.me.mustChangePassword && to.name !== 'change-password') return { name: 'change-password' }
  if (to.meta.permission && !session.can(to.meta.permission)) return { name: 'forbidden' }
  return true
})

// 会话过期（服务端返回 401）时回到登录页，登录后回到原来的页面
setUnauthenticatedHandler(() => {
  const session = useSessionStore()
  session.me = null
  const current = router.currentRoute.value
  if (!current.meta.public) router.push({ name: 'login', query: { redirect: current.fullPath } })
})
