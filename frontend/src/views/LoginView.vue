<script setup>
// SCR-01 로그인
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../auth/session.js'
import logo from '../assets/safeoo-mark.svg'

const route = useRoute()
const router = useRouter()
const username = ref('')
const password = ref('')
const error = ref('')
const busy = ref(false)

async function onSubmit() {
  error.value = ''
  busy.value = true
  try {
    await login(username.value, password.value)
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/')
      ? route.query.redirect : '/dashboard'
    router.replace(redirect)
  } catch (e) {
    error.value = e.message
    password.value = ''
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="login" @submit.prevent="onSubmit">
    <div class="login-brand"><img :src="logo" alt="" width="48" height="48" /><div><h1>Safeoo</h1><p>식품안전 업무 시스템</p></div></div>
    <label>아이디 <input v-model="username" autocomplete="username" required /></label>
    <label>비밀번호 <input v-model="password" type="password" autocomplete="current-password" required /></label>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button type="submit" :disabled="busy">로그인</button>
  </form>
</template>
