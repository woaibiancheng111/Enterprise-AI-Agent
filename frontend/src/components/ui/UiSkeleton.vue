<template>
  <span class="ui-skeleton" :class="variant" :style="style" aria-hidden="true"></span>
</template>

<script setup lang="ts">
import { computed } from "vue";

const props = withDefaults(
  defineProps<{
    width?: string;
    height?: string;
    variant?: "text" | "block" | "circle";
  }>(),
  { variant: "text", width: "100%", height: "0.85rem" }
);

const style = computed(() => ({
  width: props.width,
  height: props.variant === "circle" ? props.width : props.height
}));
</script>

<style scoped>
.ui-skeleton {
  display: inline-block;
  border-radius: 6px;
  background: linear-gradient(
    90deg,
    var(--skeleton-base) 0%,
    var(--skeleton-shine) 45%,
    var(--skeleton-base) 90%
  );
  background-size: 200% 100%;
  animation: ui-shimmer 1.2s ease-in-out infinite;
}

.ui-skeleton.block {
  border-radius: var(--radius-md);
}

.ui-skeleton.circle {
  border-radius: 50%;
}

@keyframes ui-shimmer {
  0% { background-position: 100% 0; }
  100% { background-position: -100% 0; }
}

@media (prefers-reduced-motion: reduce) {
  .ui-skeleton {
    animation: none;
    background: var(--skeleton-base);
  }
}
</style>