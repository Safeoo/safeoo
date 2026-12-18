<script setup>
import { session } from '../auth/session.js'
import InventoryMovementView from './InventoryMovementView.vue'
import PlaceholderView from './PlaceholderView.vue'
</script>

<template>
  <InventoryMovementView v-if="session.user?.role === 'INVENTORY_MANAGER'" />
  <PlaceholderView v-else-if="session.user" />
</template>
