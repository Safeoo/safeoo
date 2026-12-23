<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const props = defineProps({ result: { type: Object, required: true } })
const route = useRoute()
const number = new Intl.NumberFormat('ko-KR')

const change = computed(() => {
  const { cardCount, cardAsOf } = route.query
  const { total, dataAsOf } = props.result
  if (typeof cardCount !== 'string' || !/^\d+$/.test(cardCount)) return null
  const previous = Number(cardCount)
  if (!Number.isSafeInteger(previous) || previous === total) return null

  const currentTime = Date.parse(dataAsOf)
  if (!Number.isFinite(currentTime)) return null
  // A bare cardAsOf parameter records that the card had no source timestamp.
  if (cardAsOf !== null && !(typeof cardAsOf === 'string' && Date.parse(cardAsOf) < currentTime)) return null

  return { previous, total }
})
</script>

<template>
  <span v-if="change" class="update-note" role="status">
    데이터가 갱신되어 카드 {{ number.format(change.previous) }}건 → 현재 {{ number.format(change.total) }}건
  </span>
</template>

<style scoped>
.update-note { color: #804000; }
</style>
