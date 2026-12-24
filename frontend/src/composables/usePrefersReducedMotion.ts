import { onMounted, onUnmounted, ref, type Ref } from "vue";

export function usePrefersReducedMotion(): { reduced: Ref<boolean> } {
  const reduced = ref(false);
  let media: MediaQueryList | null = null;

  const sync = () => {
    reduced.value = media?.matches ?? false;
  };

  onMounted(() => {
    media = window.matchMedia("(prefers-reduced-motion: reduce)");
    sync();
    media.addEventListener("change", sync);
  });

  onUnmounted(() => {
    media?.removeEventListener("change", sync);
  });

  return { reduced };
}