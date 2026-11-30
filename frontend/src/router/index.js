import { createRouter, createWebHashHistory } from 'vue-router'
import { useUserStore } from '../stores/user'

const routes = [
  { path: '/login', component: () => import('../views/Login.vue'), meta: { public: true } },
  {
    path: '/',
    component: () => import('../views/Layout.vue'),
    redirect: '/projects',
    children: [
      { path: 'projects', component: () => import('../views/ProjectList.vue'), meta: { title: '我的项目' } },
      {
        path: 'projects/:id',
        component: () => import('../views/ProjectDetail.vue'),
        redirect: (to) => `/projects/${to.params.id}/overview`,
        children: [
          { path: 'overview', component: () => import('../views/ProjectOverview.vue') },
          { path: 'records', component: () => import('../views/RecordList.vue') },
          { path: 'graph', component: () => import('../views/GraphView.vue') },
          { path: 'reports', component: () => import('../views/ReportList.vue') }
        ]
      },
      { path: 'records/:id', component: () => import('../views/RecordDetail.vue'), meta: { title: '记录详情' } },
      { path: 'reports/:id', component: () => import('../views/ReportDetail.vue'), meta: { title: '成果详情' } },
      { path: 'profile', component: () => import('../views/Profile.vue'), meta: { title: '个人设置' } },
      { path: 'admin/overview', component: () => import('../views/admin/AdminStats.vue'), meta: { title: '系统概览', admin: true } },
      { path: 'admin/users', component: () => import('../views/admin/AdminUsers.vue'), meta: { title: '用户管理', admin: true } },
      { path: 'admin/config', component: () => import('../views/admin/AdminConfig.vue'), meta: { title: '模型配置', admin: true } }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

const router = createRouter({ history: createWebHashHistory(), routes, scrollBehavior: () => ({ top: 0 }) })

/** 前端路由守卫（F1.3）：未登录跳登录页，非管理员不能进后台 */
router.beforeEach(async (to) => {
  if (to.meta.public) return true
  const store = useUserStore()
  if (!store.token) return { path: '/login', query: { redirect: to.fullPath } }
  if (!store.user) {
    try { await store.fetchMe() } catch (e) { return { path: '/login' } }
  }
  if (to.meta.admin && !store.isAdmin) {
    const { ElMessage } = await import('element-plus')
    ElMessage.error('权限不足，仅管理员可访问')
    return { path: '/projects' }
  }
  return true
})

export default router
