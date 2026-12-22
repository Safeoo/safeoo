<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { session, logout } from '../auth/session.js'
import { ROLES, menuFor } from '../auth/roles.js'
import logo from '../assets/safeoo-mark.svg'

const route = useRoute()
const router = useRouter()
const menu = computed(() => (session.user ? menuFor(session.user.role) : []))
const sections = [
  { title: '업무 현황', paths: ['/dashboard'] },
  { title: '재고와 추적', paths: ['/inventory', '/inventory/expiring', '/inventory/movements', '/trace'] },
  { title: '위해 대응', paths: ['/notices', '/recalls', '/reports'] },
  { title: '시스템 운영', paths: ['/ops'] },
]
const groups = computed(() => sections.map(section => ({
  title: section.title,
  items: section.paths.map(path => menu.value.find(item => item.path === path)).filter(Boolean),
})).filter(section => section.items.length))
const activeMenu = computed(() => menu.value.find(item => item.path === route.meta.menu?.path))
const currentTitle = computed(() => activeMenu.value?.label || (route.path === '/forbidden' ? '접근 제한' : '페이지'))
const isDetail = computed(() => Boolean(activeMenu.value && route.path !== activeMenu.value.path))

async function onLogout() {
  await logout()
  router.push('/login')
}
</script>

<template>
  <template v-if="session.user">
    <a class="skip-link" href="#main-content">본문으로 건너뛰기</a>
    <aside class="app-sidebar" aria-label="주 메뉴">
      <RouterLink to="/dashboard" class="sidebar-brand" aria-label="Safeoo 대시보드">
        <img :src="logo" alt="" width="42" height="42" />
        <span><strong>Safeoo</strong><small>식품안전 업무 시스템</small></span>
      </RouterLink>
      <nav class="sidebar-nav" aria-label="업무 메뉴">
        <div v-for="group in groups" :key="group.title" class="nav-group">
          <p class="nav-group-title">{{ group.title }}</p>
          <RouterLink v-for="item in group.items" :key="item.path" :to="item.path"
            :class="['nav-item', { 'is-active': activeMenu?.path === item.path }]"
            :aria-current="activeMenu?.path === item.path ? 'page' : undefined">
            {{ item.label }}
          </RouterLink>
        </div>
      </nav>
      <p class="sidebar-foot">Safeoo · 내부 업무 시스템</p>
    </aside>

    <header class="app-topbar">
      <div class="location" aria-label="현재 위치">
        <span class="location-area">업무 공간</span><span aria-hidden="true">/</span>
        <span>{{ currentTitle }}</span>
        <template v-if="isDetail"><span aria-hidden="true">/</span><strong>상세</strong></template>
      </div>
      <div class="topbar-user">
        <span class="user-avatar" aria-hidden="true">{{ (session.user.name || '사').slice(0, 1) }}</span>
        <span class="user-identity"><strong>{{ session.user.name }}</strong><small>{{ ROLES[session.user.role] }}</small></span>
        <button class="logout-button" type="button" @click="onLogout">로그아웃</button>
      </div>
    </header>
  </template>
</template>
