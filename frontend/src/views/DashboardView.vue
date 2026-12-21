<script setup>
// SCR-02 대시보드. 카드 데이터는 대시보드 API가 생기면 채운다. 지금은 역할별 카드 구성(§9.1)만 보인다.
import { computed } from 'vue'
import SiteFreshness from '../components/SiteFreshness.vue'
import { session } from '../auth/session.js'
import { dashboardCards } from '../auth/roles.js'

const cards = computed(() => dashboardCards(session.user.role))
</script>

<template>
  <h1>대시보드</h1>
  <div class="cards">
    <RouterLink v-for="c in cards" :key="c.title" :to="c.to" class="card">
      <strong>{{ c.title }}</strong>
      <span class="muted">준비 중</span>
    </RouterLink>
  </div>
  <SiteFreshness />
</template>
