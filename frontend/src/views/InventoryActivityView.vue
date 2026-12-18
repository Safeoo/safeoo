<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { session } from '../auth/session.js'
import InventoryMovementView from './InventoryMovementView.vue'
import TransferDiscrepancyView from './TransferDiscrepancyView.vue'

const route = useRoute()
const canViewMovements = computed(() => session.user?.role === 'INVENTORY_MANAGER')
const showDiscrepancies = computed(() => route.query.tab === 'discrepancies' || session.user?.role === 'ADMIN')
</script>

<template>
  <nav v-if="canViewMovements" class="activity-links" aria-label="재고 변동 화면">
    <RouterLink :to="{ query: {} }" :aria-current="!showDiscrepancies ? 'page' : undefined">변동 이력</RouterLink>
    <RouterLink :to="{ query: { tab: 'discrepancies' } }" :aria-current="showDiscrepancies ? 'page' : undefined">이동 불일치</RouterLink>
  </nav>
  <TransferDiscrepancyView v-if="showDiscrepancies && (canViewMovements || session.user?.role === 'ADMIN')" />
  <InventoryMovementView v-else-if="canViewMovements" />
</template>

<style scoped>
.activity-links { display: flex; flex-wrap: wrap; gap: .75rem; margin-bottom: 1rem; }
.activity-links a { padding: .45rem .7rem; border: 1px solid var(--line); border-radius: 6px; }
.activity-links a[aria-current="page"] { background: #eaf2ff; font-weight: 600; }
</style>
