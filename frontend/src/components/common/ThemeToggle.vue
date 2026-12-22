<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import AppIcon from "./AppIcon.vue";

const key = "campusshare:theme";
const light = ref(typeof document !== "undefined" && document.documentElement.dataset.theme === "light");
const next = computed(() => light.value ? "深色" : "浅色");
let fadeTimer: number | undefined;

function clearFade() {
  window.clearTimeout(fadeTimer);
  document.documentElement.classList.remove("theme-fading");
}

function applyTheme(useLight: boolean) {
  if (useLight !== light.value && window.matchMedia?.("(prefers-reduced-motion: no-preference)").matches) {
    window.clearTimeout(fadeTimer);
    document.documentElement.classList.add("theme-fading");
    fadeTimer = window.setTimeout(clearFade, 400);
  }
  light.value = useLight;
  document.documentElement.dataset.theme = useLight ? "light" : "dark";
  const meta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]');
  if (meta) meta.content = useLight ? "#f6f8f6" : "#111413";
}

function toggle() {
  applyTheme(!light.value);
  try {
    localStorage.setItem(key, light.value ? "light" : "dark");
  } catch {
    // Still allow switching for the current page when storage is unavailable.
  }
}

function sync(event: StorageEvent) {
  if (event.key === key || event.key === null) applyTheme(event.newValue === "light");
}
onMounted(() => window.addEventListener("storage", sync));
onBeforeUnmount(() => {
  window.removeEventListener("storage", sync);
  clearFade();
});
</script>

<template>
  <button
    class="theme-toggle"
    type="button"
    :aria-label="`切换到${next}主题`"
    :title="`切换到${next}主题`"
    @click="toggle"
  >
    <AppIcon :name="light ? 'moon' : 'sun'" :size="17" />
    <span>{{ next }}</span>
  </button>
</template>

<style>
@media (prefers-reduced-motion: no-preference) {
  :root.theme-fading,
  :root.theme-fading *,
  :root.theme-fading *::before,
  :root.theme-fading *::after {
    transition-property: background-color, color, border-color, box-shadow, fill, stroke, stop-color !important;
    transition-duration: 350ms !important;
    transition-timing-function: ease-in-out !important;
    transition-delay: 0s !important;
  }
}
</style>

<style scoped>
.theme-toggle {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-height: 40px;
  padding: 0 12px;
  border-radius: 9px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text);
  font-size: 12px;
  line-height: 1.4;
  font-weight: 500;
  letter-spacing: 0;
}
.theme-toggle svg { color: var(--accent); }
.theme-toggle:hover { background: var(--surface-raised); border-color: var(--accent); }
.login-brand .theme-toggle { margin-left: auto; }
@media (max-width: 760px) {
  .theme-toggle { min-width: 44px; min-height: 44px; }
  .topbar .theme-toggle { padding: 0; }
  .topbar .theme-toggle span { display: none; }
}
@media print {
  .theme-toggle { display: none; }
}
</style>
