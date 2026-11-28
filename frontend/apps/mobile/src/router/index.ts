import { createRouter, createWebHistory } from 'vue-router'
import { setUnauthenticatedHandler } from '@/api/http'
import { useSessionStore } from '@/stores/session'

export const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
    { path: '/', name: 'home', component: () => import('@/views/HomeView.vue') },
    {
      path: '/feeding',
      name: 'feeding',
      component: () => import('@/views/FeedingView.vue'),
      meta: { permission: 'production.feeding.use' },
    },
    {
      path: '/receive',
      name: 'receive',
      component: () => import('@/views/ReceiveListView.vue'),
      meta: { permission: 'production.materialRequest.receive' },
    },
    {
      path: '/receive/:id',
      name: 'receive-detail',
      component: () => import('@/views/ReceiveView.vue'),
      meta: { permission: 'production.materialRequest.receive' },
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  const session = useSessionStore()
  await session.load()
  if (to.meta.public) return true
  if (!session.me) return { name: 'login', query: { redirect: to.fullPath } }
  const permission = to.meta.permission as string | undefined
  if (permission && !session.can(permission)) return { name: 'home' }
  return true
})

setUnauthenticatedHandler(() => {
  const session = useSessionStore()
  session.me = null
  void router.push({ name: 'login' })
})
