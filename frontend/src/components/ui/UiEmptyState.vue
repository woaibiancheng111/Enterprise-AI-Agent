<template>
  <div class="ui-empty" role="status">
    <span v-if="icon" class="ui-empty-icon" aria-hidden="true"><component :is="icon" :size="22" :stroke-width="1.6" /></span>
    <p class="ui-empty-title">{{ title }}</p>
    <p v-if="description" class="ui-empty-desc">{{ description }}</p>
    <slot />
  </div>
</template>

<script setup lang="ts">
import type { Component } from "vue";

defineProps<{
  title: string;
  description?: string;
  icon?: Component;
}>();
</script>

<style scoped>
.ui-empty {
  display: grid;
  justify-items: center;
  gap: 8px;
  padding: clamp(28px, 5vw, 48px) 16px;
  text-align: center;
}

.ui-empty-icon {
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  border-radius: 14px;
  color: var(--accent-deep);
  background: var(--accent-soft);
  animation: ui-empty-float 4s ease-in-out infinite;
}

.ui-empty-title {
  margin: 4px 0 0;
  color: var(--ink);
  font-size: 14px;
  font-weight: 620;
}

.ui-empty-desc {
  margin: 0;
  max-width: 360px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.65;
}

@keyframes ui-empty-float {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-3px); }
}

@media (prefers-reduced-motion: reduce) {
  .ui-empty-icon { animation: none; }
}
</style>