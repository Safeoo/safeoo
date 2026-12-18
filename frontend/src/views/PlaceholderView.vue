<script setup>
// 아직 만들지 않은 화면 자리. 담당자가 화면 컴포넌트를 만들면 router.js의 screens에 등록한다.
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { session } from '../auth/session.js'
import { labelFor } from '../auth/roles.js'

const route = useRoute()
const title = computed(() => labelFor(route.meta.menu, session.user.role))
</script>

<template>
  <h1>{{ title }}</h1>
  <p class="muted">{{ route.meta.screen }} 화면은 준비 중입니다.</p>
</template>
