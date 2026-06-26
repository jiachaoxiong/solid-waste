import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  // ====== 门户公开页面（PortalLayout 包裹） ======
  {
    path: '/',
    component: () => import('@/layouts/PortalLayout.vue'),
    children: [
      { path: '', name: 'Portal', component: () => import('@/views/Portal.vue'), meta: { title: '首页' } },
      { path: 'waste-list', name: 'WasteList', component: () => import('@/views/WasteList.vue'), meta: { title: '固废市场' } },
      { path: 'waste/:id', name: 'WasteDetail', component: () => import('@/views/WasteDetail.vue'), meta: { title: '固废详情' } },
      { path: 'enterprise/:type/:id', name: 'EnterpriseDetail', component: () => import('@/views/EnterpriseDetail.vue'), meta: { title: '企业详情' } }
    ]
  },

  // ====== 认证页面（AuthLayout 包裹） ======
  {
    path: '/login',
    component: () => import('@/layouts/AuthLayout.vue'),
    children: [
      { path: '', name: 'Login', component: () => import('@/views/Login.vue'), meta: { title: '登录' } }
    ]
  },
  {
    path: '/register',
    component: () => import('@/layouts/AuthLayout.vue'),
    children: [
      { path: '', name: 'Register', component: () => import('@/views/Register.vue'), meta: { title: '注册' } }
    ]
  },

  // ====== 产生企业端 ======
  {
    path: '/producer',
    component: () => import('@/views/producer/ProducerLayout.vue'),
    redirect: '/producer/dashboard',
    children: [
      { path: 'dashboard', name: 'ProducerDashboard', component: () => import('@/views/producer/Dashboard.vue'), meta: { title: '工作台' } },
      { path: 'enterprise', name: 'ProducerEnterprise', component: () => import('@/views/producer/MyEnterprise.vue'), meta: { title: '企业信息' } },
      { path: 'waste', name: 'ProducerWaste', component: () => import('@/views/producer/MyWaste.vue'), meta: { title: '我的固废' } },
      { path: 'waste/publish', name: 'WastePublish', component: () => import('@/views/producer/WastePublish.vue'), meta: { title: '发布固废' } },
      { path: 'orders', name: 'ProducerOrders', component: () => import('@/views/producer/OrderManage.vue'), meta: { title: '订单管理' } }
    ]
  },

  // ====== 处置企业端 ======
  {
    path: '/disposer',
    component: () => import('@/views/disposer/DisposerLayout.vue'),
    redirect: '/disposer/dashboard',
    children: [
      { path: 'dashboard', name: 'DisposerDashboard', component: () => import('@/views/disposer/Dashboard.vue'), meta: { title: '工作台' } },
      { path: 'enterprise', name: 'DisposerEnterprise', component: () => import('@/views/disposer/MyEnterprise.vue'), meta: { title: '企业信息' } },
      { path: 'products', name: 'DisposerProducts', component: () => import('@/views/disposer/MyProducts.vue'), meta: { title: '再生产品' } },
      { path: 'market', name: 'WasteMarket', component: () => import('@/views/disposer/WasteMarket.vue'), meta: { title: '固废市场' } },
      { path: 'plan/:wasteId', name: 'PlanSubmit', component: () => import('@/views/disposer/PlanSubmit.vue'), meta: { title: '提交方案' } },
      { path: 'plans', name: 'MyPlans', component: () => import('@/views/disposer/MyPlans.vue'), meta: { title: '处置方案' } },
      { path: 'orders', name: 'DisposerOrders', component: () => import('@/views/disposer/MyOrders.vue'), meta: { title: '处置订单' } },
      { path: 'route/:orderId', name: 'TransportRoute', component: () => import('@/views/disposer/TransportRoute.vue'), meta: { title: '运输路线' } }
    ]
  },

  // ====== 管理后台 ======
  {
    path: '/admin',
    component: () => import('@/views/admin/AdminLayout.vue'),
    redirect: '/admin/dashboard',
    children: [
      { path: 'dashboard', name: 'AdminDashboard', component: () => import('@/views/admin/DataDashboard.vue'), meta: { title: '数据大屏' } },
      { path: 'enterprises', name: 'EnterpriseAudit', component: () => import('@/views/admin/EnterpriseAudit.vue'), meta: { title: '企业审核' } },
      { path: 'categories', name: 'CategoryManage', component: () => import('@/views/admin/CategoryManage.vue'), meta: { title: '分类管理' } },
      { path: 'knowledge', name: 'KnowledgeManage', component: () => import('@/views/admin/KnowledgeManage.vue'), meta: { title: '知识库管理' } }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 路由守卫 —— 鉴权
router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('token')
  const requiresAuth = to.path.startsWith('/producer') ||
    to.path.startsWith('/disposer') ||
    to.path.startsWith('/admin')
  if (requiresAuth && !token) {
    next('/login')
  } else {
    next()
  }
})

// 路由后置守卫 —— 自动生成面包屑
router.afterEach((to) => {
  import('@/stores/useAppStore').then(({ useAppStore }) => {
    const appStore = useAppStore()
    const matched = to.matched.filter(r => r.meta?.title)
    appStore.setBreadcrumbs(
      matched.map(r => ({ title: r.meta.title, path: r.path }))
    )
  })
})

export default router
