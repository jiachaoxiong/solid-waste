import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  // 前台公开页面
  { path: '/', name: 'Portal', component: () => import('../views/Portal.vue') },
  { path: '/waste/:id', name: 'WasteDetail', component: () => import('../views/WasteDetail.vue') },
  { path: '/enterprise/:type/:id', name: 'EnterpriseDetail', component: () => import('../views/EnterpriseDetail.vue') },
  { path: '/waste-list', name: 'WasteList', component: () => import('../views/WasteList.vue') },

  // 登录注册
  { path: '/login', name: 'Login', component: () => import('../views/Login.vue') },
  { path: '/register', name: 'Register', component: () => import('../views/Register.vue') },

  // 产生企业端
  { path: '/producer', name: 'ProducerLayout', component: () => import('../views/producer/ProducerLayout.vue'), redirect: '/producer/dashboard',
    children: [
      { path: 'dashboard', name: 'ProducerDashboard', component: () => import('../views/producer/Dashboard.vue') },
      { path: 'enterprise', name: 'ProducerEnterprise', component: () => import('../views/producer/MyEnterprise.vue') },
      { path: 'waste', name: 'ProducerWaste', component: () => import('../views/producer/MyWaste.vue') },
      { path: 'waste/publish', name: 'WastePublish', component: () => import('../views/producer/WastePublish.vue') },
      { path: 'orders', name: 'ProducerOrders', component: () => import('../views/producer/OrderManage.vue') }
    ]
  },

  // 处置企业端 ★核心
  { path: '/disposer', name: 'DisposerLayout', component: () => import('../views/disposer/DisposerLayout.vue'), redirect: '/disposer/dashboard',
    children: [
      { path: 'dashboard', name: 'DisposerDashboard', component: () => import('../views/disposer/Dashboard.vue') },
      { path: 'enterprise', name: 'DisposerEnterprise', component: () => import('../views/disposer/MyEnterprise.vue') },
      { path: 'products', name: 'DisposerProducts', component: () => import('../views/disposer/MyProducts.vue') },
      { path: 'market', name: 'WasteMarket', component: () => import('../views/disposer/WasteMarket.vue') },
      { path: 'plan/:wasteId', name: 'PlanSubmit', component: () => import('../views/disposer/PlanSubmit.vue') },
      { path: 'plans', name: 'MyPlans', component: () => import('../views/disposer/MyPlans.vue') },
      { path: 'orders', name: 'DisposerOrders', component: () => import('../views/disposer/MyOrders.vue') },
      { path: 'route/:orderId', name: 'TransportRoute', component: () => import('../views/disposer/TransportRoute.vue') }
    ]
  },

  // 管理后台
  { path: '/admin', name: 'AdminLayout', component: () => import('../views/admin/AdminLayout.vue'), redirect: '/admin/dashboard',
    children: [
      { path: 'dashboard', name: 'AdminDashboard', component: () => import('../views/admin/DataDashboard.vue') },
      { path: 'enterprises', name: 'EnterpriseAudit', component: () => import('../views/admin/EnterpriseAudit.vue') },
      { path: 'categories', name: 'CategoryManage', component: () => import('../views/admin/CategoryManage.vue') },
      { path: 'knowledge', name: 'KnowledgeManage', component: () => import('../views/admin/KnowledgeManage.vue') }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 路由守卫
router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('token')
  const requiresAuth = to.path.startsWith('/producer') || to.path.startsWith('/disposer') || to.path.startsWith('/admin')
  if (requiresAuth && !token) {
    next('/login')
  } else {
    next()
  }
})

export default router
