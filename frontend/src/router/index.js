import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import HomeView from '../views/HomeView.vue'
import { useAuthStore } from '../stores/auth'
import { LOGIN_ROLES } from '../utils/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      name: 'home',
      component: HomeView,
      meta: {
        // 首页为公开浏览页，登录与未登录用户均可访问
        requiresAuth: false,
      },
    },
    {
      path: '/products/:id',
      name: 'productDetail',
      component: () => import('../views/ProductDetailView.vue'),
      meta: {
        requiresAuth: false,
      },
    },
    {
      path: '/shops/:id',
      name: 'shop',
      component: () => import('../views/ShopView.vue'),
      meta: {
        requiresAuth: false,
      },
    },
    {
      // 旧店铺评价链接保留兼容，统一重定向到店铺主页
      path: '/merchants/:id',
      name: 'merchantReviews',
      redirect: (to) => ({ name: 'shop', params: { id: to.params.id } }),
    },
    {
      path: '/login',
      name: 'login',
      component: () => import('../views/LoginView.vue'),
      meta: {
        guestOnly: true,
      },
    },
    {
      path: '/register',
      name: 'register',
      component: () => import('../views/RegisterView.vue'),
      meta: {
        guestOnly: true,
      },
    },
    {
      path: '/profile',
      name: 'profile',
      component: () => import('../views/ProfileView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/wallet',
      name: 'wallet',
      component: () => import('../views/WalletView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/points',
      name: 'points',
      component: () => import('../views/PointsView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/cart',
      name: 'cart',
      component: () => import('../views/CartView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/orders',
      name: 'orderList',
      component: () => import('../views/OrderListView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/orders/:id',
      name: 'orderDetail',
      component: () => import('../views/OrderDetailView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/returns',
      name: 'returns',
      component: () => import('../views/ReturnsView.vue'),
      meta: {
        requiresAuth: true,
        roles: [...LOGIN_ROLES],
      },
    },
    {
      path: '/merchant/apply',
      name: 'merchantApply',
      component: () => import('../views/MerchantApplyView.vue'),
      meta: {
        requiresAuth: true,
        // 仅普通用户可申请商家，ADMIN 由角色守卫拦截
        roles: ['USER'],
      },
    },
    {
      path: '/merchant/products',
      name: 'myProducts',
      component: () => import('../views/MyProductsView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['USER'],
      },
    },
    {
      path: '/merchant/products/create',
      name: 'merchantProductCreate',
      component: () => import('../views/MerchantProductFormView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['USER'],
      },
    },
    {
      path: '/merchant/products/:id/edit',
      name: 'merchantProductEdit',
      component: () => import('../views/MerchantProductFormView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['USER'],
      },
    },
    {
      path: '/merchant/orders',
      name: 'merchantOrders',
      component: () => import('../views/merchant/MerchantOrdersView.vue'),
      meta: {
        requiresAuth: true,
        // 商家身份由后端根据用户与 merchant 记录校验，这里只限制普通用户角色
        roles: ['USER'],
      },
    },
    {
      path: '/merchant/orders/:id',
      name: 'merchantOrderDetail',
      component: () => import('../views/merchant/MerchantOrderDetailView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['USER'],
      },
    },
    {
      path: '/merchant/reviews',
      name: 'merchantReviewsManage',
      component: () => import('../views/merchant/MerchantReviewsView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['USER'],
      },
    },
    {
      path: '/admin/users',
      name: 'adminUsers',
      component: () => import('../views/admin/AdminUsersView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/merchants',
      name: 'adminMerchants',
      component: () => import('../views/AdminMerchantsView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/products',
      name: 'adminProducts',
      component: () => import('../views/AdminProductsView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/reviews',
      name: 'adminReviews',
      component: () => import('../views/admin/AdminReviewsView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/categories',
      name: 'adminCategories',
      component: () => import('../views/admin/AdminCategoriesView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/platform-wallet',
      name: 'adminPlatformWallet',
      component: () => import('../views/admin/AdminPlatformWalletView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/orders',
      name: 'adminOrders',
      component: () => import('../views/admin/AdminOrdersView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
    {
      path: '/admin/orders/:id',
      name: 'adminOrderDetail',
      component: () => import('../views/admin/AdminOrderDetailView.vue'),
      meta: {
        requiresAuth: true,
        roles: ['ADMIN'],
      },
    },
  ],
})

router.beforeEach(async (to) => {
  const authStore = useAuthStore()

  // 首次导航前完成认证初始化，后续导航直接使用已初始化的状态，不会重复请求 /users/me
  await authStore.initializeAuth()

  if (authStore.isLoggedIn && !LOGIN_ROLES.includes(authStore.userRole)) {
    authStore.logout()
    ElMessage.error('登录信息无效，请重新登录')
  }

  if (to.meta.requiresAuth && !authStore.isLoggedIn) {
    return {
      name: 'login',
      query: { redirect: to.fullPath },
    }
  }

  if (to.meta.guestOnly && authStore.isLoggedIn) {
    return { name: 'home' }
  }

  const requiredRoles = to.meta.roles

  if (requiredRoles?.length && !requiredRoles.includes(authStore.userRole)) {
    ElMessage.error('没有权限访问该页面')
    return { name: 'home' }
  }

  return true
})

export default router
