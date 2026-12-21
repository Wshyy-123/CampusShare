<script setup lang="ts">
import { computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import ResourceManage from "./ResourceManage.vue";
import ScheduleManage from "./ScheduleManage.vue";

const route = useRoute();
const router = useRouter();
const showSchedules = computed(() => route.query.view === "schedules");
const resourceId = computed({
  get() {
    const value = route.query.resourceId;
    return typeof value === "string" && /^[1-9][0-9]*$/.test(value) ? value : "";
  },
  set(value: string) {
    void router.replace({
      name: "resource-management",
      query: { view: "schedules", resourceId: value || undefined },
    });
  },
});

function selectView(schedules: boolean) {
  if (schedules === showSchedules.value) return;
  void router.push({
    name: "resource-management",
    query: schedules ? { view: "schedules" } : {},
  });
}
</script>

<template>
  <h1 class="admin-page-title">资源管理</h1>
  <div class="category-tabs management-tabs" role="group" aria-label="资源管理视图">
    <button type="button" :class="{ active: !showSchedules }" :aria-pressed="!showSchedules"
      @click="selectView(false)">资源列表</button>
    <button type="button" :class="{ active: showSchedules }" :aria-pressed="showSchedules"
      @click="selectView(true)">时段安排</button>
  </div>
  <KeepAlive>
    <ResourceManage v-if="!showSchedules" />
  </KeepAlive>
  <ScheduleManage v-if="showSchedules" v-model:resource-id="resourceId" />
</template>

<style scoped>
.management-tabs {
  margin-bottom: 18px;
}
</style>
