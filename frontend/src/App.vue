<script setup>
import { useRoute } from 'vue-router'
import AppHeader from './components/AppHeader.vue'
import { session } from './auth/session.js'

const route = useRoute()
</script>

<template>
  <main v-if="route.meta.bare" class="bare"><RouterView /></main>
  <div v-else class="app-shell" :class="{ 'guest-shell': !session.user }">
    <AppHeader />
    <main id="main-content" class="page"><RouterView /></main>
  </div>
</template>
