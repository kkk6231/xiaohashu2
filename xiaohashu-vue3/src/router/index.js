import { createRouter, createWebHistory } from 'vue-router'
import BasicLayout from '@/layouts/BasicLayout.vue'

const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.path !== from.path) return { left: 0, top: 0 }
    return false
  },
  routes: [
    {
      path: '/',
      component: BasicLayout,
      redirect: '/discover',
      children: [
        {
          path: '/discover',
          name: 'Discover',
          component: () => import('@/views/Discover.vue')
        },
        {
          path: '/notifications',
          name: 'Notifications',
          component: () => import('@/views/Notifications.vue')
        },
        {
          path: '/user/profile/:userId',
          name: 'Profile',
          component: () => import('@/views/Profile.vue')
        },
        {
          path: '/search',
          name: 'Search',
          component: () => import('@/views/SearchResult.vue')
        },
        {
          path: '/user/:userId/relation',
          name: 'RelationList',
          component: () => import('@/views/RelationList.vue')
        }
      ]
    }
  ]
})

export default router
