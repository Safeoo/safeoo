<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { session, logout } from '../auth/session.js'
import { ROLES, menuFor } from '../auth/roles.js'

const router = useRouter()
const menu = computed(() => (session.user ? menuFor(session.user.role) : []))

async function onLogout() {
  await logout()
  router.push('/login')
}
</script>

<template>
  <header class="app-header" v-if="session.user">
    <RouterLink to="/dashboard" class="brand">Safeoo</RouterLink>
    <nav>
      <RouterLink v-for="m in menu" :key="m.path" :to="m.path">{{ m.label }}</RouterLink>
    </nav>
    <div class="user">
      <span>{{ session.user.name }} · {{ ROLES[session.user.role] }}</span>
      <button type="button" @click="onLogout">로그아웃</button>
    </div>
  </header>
</template>
