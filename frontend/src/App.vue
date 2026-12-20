<script setup>
import { useRoute } from 'vue-router'
import AppHeader from './components/AppHeader.vue'

const route = useRoute()
</script>

<template>
  <AppHeader v-if="!route.meta.bare" />
  <main :class="route.meta.bare ? 'bare' : 'page'">
    <RouterView />
  </main>
</template>
