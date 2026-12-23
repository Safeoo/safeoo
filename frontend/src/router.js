import { createRouter, createWebHistory } from 'vue-router'
import { MENU, checkAccess } from './auth/roles.js'
import { session, loadSession } from './auth/session.js'
import LoginView from './views/LoginView.vue'
import DashboardView from './views/DashboardView.vue'
import InventoryExpiryView from './views/InventoryExpiryView.vue'
import InventoryView from './views/InventoryView.vue'
import InventoryActivityView from './views/InventoryActivityView.vue'
import NoticeListView from './views/NoticeListView.vue'
import NoticeDetailView from './views/NoticeDetailView.vue'
import OpsView from './views/OpsView.vue'
import ReportsView from './views/ReportsView.vue'
import PlaceholderView from './views/PlaceholderView.vue'
import ForbiddenView from './views/ForbiddenView.vue'
import NotFoundView from './views/NotFoundView.vue'
import RecallView from './views/RecallView.vue'
import TraceView from './views/TraceView.vue'

// 각 화면 담당자는 PlaceholderView 자리를 자기 화면 컴포넌트로 바꾼다. 경로·권한(meta.roles)은 roles.js의 MENU에서 온다.
const screens = {
  '/dashboard': DashboardView,
  '/inventory/expiring': InventoryExpiryView,
  '/inventory': InventoryView,
  '/inventory/movements': InventoryActivityView,
  '/notices': NoticeListView,
  '/reports': ReportsView,
  '/ops': OpsView,
  '/recalls': RecallView,
  '/trace': TraceView,
}

const menuRoutes = MENU.map((m) => ({
  path: m.path,
  component: screens[m.path] ?? PlaceholderView,
  meta: { roles: m.roles, screen: m.screen, menu: m },
}))

/** 메뉴에 없는 상세 화면. 권한은 상위 메뉴와 같다 */
const detailOf = (menuPath, path, component) => {
  const m = MENU.find((item) => item.path === menuPath)
  return { path, component, meta: { roles: m.roles, screen: m.screen, menu: m } }
}
const detailRoutes = [
  detailOf('/notices', '/notices/:id(\\d+)', NoticeDetailView),
]

export const routes = [
  { path: '/', redirect: '/dashboard' },
  { path: '/login', component: LoginView, meta: { public: true, guestOnly: true, bare: true } },
  ...menuRoutes,
  { path: '/recalls/:id', component: RecallView, meta: { roles: MENU.find(m => m.path === '/recalls').roles } },
  ...detailRoutes,
  { path: '/forbidden', component: ForbiddenView },
  { path: '/:pathMatch(.*)*', component: NotFoundView, meta: { public: true } },
]

export const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach(async (to) => {
  await loadSession()
  switch (checkAccess(to.meta, session.user)) {
    case 'login':
      return { path: '/login', query: { redirect: to.fullPath } }
    case 'home':
      return '/dashboard'
    case 'forbidden':
      return { path: '/forbidden', query: { from: to.fullPath } }
    default:
      return true
  }
})
