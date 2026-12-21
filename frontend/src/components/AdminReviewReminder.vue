<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import AppIcon from "./common/AppIcon.vue";
import { refreshReviewTasks, useReviewTasks } from "../composables/useReviewTasks";

const { tasks } = useReviewTasks();
const available = computed(() => tasks.value.every((task) => task.count !== undefined));
const activeTasks = computed(() => tasks.value.filter((task) => (task.count ?? 0) > 0));
const firstTask = computed(() => activeTasks.value[0]);
const total = computed(() => activeTasks.value.reduce((sum, task) => sum + (task.count ?? 0), 0));
const disclosure = ref<HTMLDetailsElement>();
const trigger = ref<HTMLElement>();
let timer: number | undefined;

function refreshVisible() {
  if (document.visibilityState === "visible") void refreshReviewTasks();
}

function close() {
  if (disclosure.value) disclosure.value.open = false;
}

function onFocusOut(event: FocusEvent) {
  if (!disclosure.value?.contains(event.relatedTarget as Node | null)) close();
}

function onEscape() {
  if (!disclosure.value?.open) return;
  close();
  trigger.value?.focus();
}

onMounted(() => {
  refreshVisible();
  timer = window.setInterval(refreshVisible, 60_000);
  document.addEventListener("visibilitychange", refreshVisible);
});
onBeforeUnmount(() => {
  window.clearInterval(timer);
  document.removeEventListener("visibilitychange", refreshVisible);
});
</script>

<template>
  <div v-if="available && firstTask" class="review-reminder">
    <RouterLink v-if="activeTasks.length === 1" class="button secondary review-trigger" :to="firstTask.to">
      <AppIcon name="clipboard" :size="16" />待办审核 <span class="count-pill">{{ total }}</span>
    </RouterLink>
    <details v-else ref="disclosure" @focusout="onFocusOut" @keydown.esc="onEscape">
      <summary ref="trigger" class="button secondary review-trigger">
        <AppIcon name="clipboard" :size="16" />待办审核 <span class="count-pill">{{ total }}</span>
      </summary>
      <ul class="review-links">
        <li v-for="task in activeTasks" :key="task.label">
          <RouterLink :to="task.to" @click="close">
            <AppIcon :name="task.icon" :size="16" />{{ task.label }}
            <span class="count-pill">{{ task.count }}</span>
          </RouterLink>
        </li>
      </ul>
    </details>
  </div>
</template>

<style scoped>
.review-reminder {
  position: relative;
  margin-inline-end: auto;
  flex: none;
}
.review-trigger {
  min-height: 40px;
  padding: 6px 10px;
  gap: 6px;
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}
.review-trigger::-webkit-details-marker {
  display: none;
}
.review-trigger .count-pill,
.review-links .count-pill {
  margin: 0;
  min-width: 21px;
  text-align: center;
}
.review-links {
  position: absolute;
  z-index: 10;
  inset: calc(100% + 6px) auto auto 0;
  min-width: 196px;
  list-style: none;
  padding: 5px;
  margin: 0;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface);
  box-shadow: var(--shadow);
}
.review-links a {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 44px;
  padding: 6px 8px;
  border-radius: 6px;
  white-space: nowrap;
}
.review-links a:hover {
  background: var(--surface-raised);
}
.review-links .count-pill {
  margin-inline-start: auto;
}
@media (max-width: 760px) {
  .review-trigger {
    min-height: 44px;
  }
}
</style>
