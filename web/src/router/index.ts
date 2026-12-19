import { createRouter, createWebHistory } from 'vue-router'
import Auth from '../views/Auth.vue'
import Profile from '../views/Profile.vue'
import { useSession } from '../stores/session'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: Auth },
    { path: '/register', component: Auth },
    { path: '/me', component: Profile },
    { path: '/learning', component: () => import('../views/Learning.vue') },
    { path: '/admin/failures', component: () => import('../views/Failures.vue') },
    { path: '/duel', component: () => import('../views/Duel.vue') },
    { path: '/bank', component: () => import('../views/Bank.vue') },
    { path: '/favorites', component: () => import('../views/Bank.vue') },
    { path: '/practice/:id', component: () => import('../views/Practice.vue') },
    { path: '/history', component: () => import('../views/History.vue') },
    { path: '/admin', component: () => import('../views/Admin.vue') },
    { path: '/:pathMatch(.*)*', redirect: '/me' }
  ]
})

router.beforeEach(to => {
  const me = useSession().me
  const auth = ['/login','/register'].includes(to.path)
  if (!me) return auth || '/login'
  if (auth) return '/me'
  if (to.path !== '/me' && to.path.startsWith('/admin') !== (me.role === 'ADMIN')) return '/me'
})
