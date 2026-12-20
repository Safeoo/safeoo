import { createApp } from 'vue'
import App from './App.vue'
import { router } from './router.js'
import { setUnauthorizedHandler } from './api/client.js'
import { clearSession } from './auth/session.js'
import './style.css'

// 보호 API가 401을 주면(세션 만료) 로그인 화면으로 보낸다(PROJECT_SPEC §9.2, §10.1).
setUnauthorizedHandler(() => {
  clearSession()
  const current = router.currentRoute.value
  if (current.path !== '/login') router.push({ path: '/login', query: { redirect: current.fullPath } })
})

createApp(App).use(router).mount('#app')
