<script setup lang="ts">
defineProps<{
  value?: string | null
}>()
</script>

<template>
  <span
    v-if="value === 'H' || value === 'M' || value === 'L'"
    class="ap-badge"
    :class="`ap-badge--${value.toLowerCase()}`"
    :aria-label="`AP ${value}`"
  >
    {{ value }}
  </span>
  <span v-else class="muted">—</span>
</template>

<style scoped>
.ap-badge {
  display: inline-flex;
  width: 22px;
  height: 22px;
  flex: none;
  align-items: center;
  justify-content: center;
  border-radius: 4px;
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
}

.ap-badge--h {
  background: #dc2626;
}

.ap-badge--m {
  background: #d97706;
}

.ap-badge--l {
  background: #16a34a;
}
</style>
