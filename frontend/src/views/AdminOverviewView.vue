<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import AppIcon from "../components/common/AppIcon.vue";
import StatusBadge from "../components/StatusBadge.vue";
import { reservationsApi } from "../api/reservations";
import { useCampus } from "../composables/useCampus";
import { refreshReviewTasks, useReviewTasks } from "../composables/useReviewTasks";
import type { AdminReservation } from "../types/api";
import { formatDateTime } from "../utils/presentation";

const { isDemo } = useCampus();
const { overview, tasks } = useReviewTasks();
const recent = ref<AdminReservation[] | null>();
const loading = ref(false);
const incomplete = computed(() => recent.value !== undefined && !loading.value &&
  (recent.value === null || tasks.value.some((task) => task.count === undefined)));

async function load() {
  if (isDemo || loading.value) return;
  loading.value = true;
  const [, reservations] = await Promise.allSettled([
    refreshReviewTasks(),
    reservationsApi.adminList({ page: 1, size: 6 }),
  ]);
  recent.value = reservations.status === "fulfilled" ? reservations.value.items : null;
  loading.value = false;
}

onMounted(load);
</script>

<template>
  <div class="overview-workspace">
    <header class="overview-heading">
      <h1 class="admin-page-title">管理首页</h1>
      <button v-if="!isDemo" type="button" class="button secondary" :disabled="loading" @click="load">
        <AppIcon name="refresh" :size="16" />{{ loading ? "刷新中…" : "刷新" }}
      </button>
    </header>
    <p v-if="incomplete" class="error-message" role="alert">部分数据加载失败，请刷新重试。</p>

    <div class="overview-stats" aria-label="使用概况">
      <div class="panel overview-stat">
        <span>今日预约（未取消）</span><strong>{{ overview?.today ?? "—" }}</strong>
      </div>
      <div class="panel overview-stat">
        <span>正在使用</span><strong>{{ overview?.inUse ?? "—" }}</strong>
      </div>
      <RouterLink class="panel overview-stat" to="/admin/resources">
        <span>启用资源 <AppIcon name="chevron" :size="16" /></span><strong>{{ overview?.enabled ?? "—" }}</strong>
      </RouterLink>
    </div>

    <div class="overview-details">
      <section class="panel overview-panel" aria-labelledby="admin-tasks-title">
        <h2 id="admin-tasks-title">待办审核</h2>
        <RouterLink v-for="task in tasks" :key="task.label" :to="task.to" class="overview-task">
          <AppIcon :name="task.icon" :size="17" class="overview-task-icon" />
          <span class="overview-task-label">{{ task.label }}</span>
          <span class="count-pill">{{ task.count ?? "—" }}{{ task.count === undefined ? "" : " 项" }}</span>
          <AppIcon name="chevron" :size="16" />
        </RouterLink>
      </section>

      <section class="panel overview-panel" aria-labelledby="recent-reservations-title">
        <header class="overview-heading">
          <h2 id="recent-reservations-title">近期预约</h2>
          <RouterLink class="button secondary" to="/admin/reservations">预约查询 <AppIcon name="chevron" :size="16" /></RouterLink>
        </header>
        <p v-if="isDemo" class="muted overview-empty">请在 API 模式登录查看预约。</p>
        <p v-else-if="recent === undefined" class="muted overview-empty" role="status">正在读取预约…</p>
        <p v-else-if="!recent" class="muted overview-empty">暂时无法读取预约。</p>
        <p v-else-if="!recent.length" class="muted overview-empty">暂无预约记录。</p>
        <ul v-else class="overview-recent">
          <li v-for="record in recent" :key="record.reservationId" class="overview-booking">
            <div>
              <strong>{{ record.resourceName }}</strong>
              <small>{{ record.userDisplayName || record.userAccount }} · {{ formatDateTime(record.startTime) }}</small>
            </div>
            <StatusBadge :status="record.status" :resource-type="record.resourceType" :cancel-reason="record.cancelReason" />
          </li>
        </ul>
      </section>
    </div>
  </div>
</template>

<style scoped>
.overview-workspace {
  display: grid;
  gap: 24px;
  min-width: 0;
}
.overview-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.overview-heading h1,
.overview-heading h2 {
  margin: 0;
}
.overview-stats,
.overview-details {
  display: grid;
  gap: 16px;
}
.overview-stats {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}
.overview-details {
  grid-template-columns: minmax(230px, 1fr) minmax(0, 2fr);
  align-items: start;
}
.overview-stat,
.overview-panel {
  min-width: 0;
  padding: clamp(16px, 2vw, 24px);
  overflow-wrap: anywhere;
}
.overview-stat span {
  display: flex;
  align-items: center;
  gap: 6px;
}
.overview-stat strong {
  display: block;
  margin-top: 9px;
  font-size: clamp(26px, 3vw, 36px);
  color: var(--accent);
}
.overview-panel h2 {
  margin: 0;
  font-size: 20px;
}
.overview-task,
.overview-booking {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 0;
  border-bottom: 1px solid var(--border);
}
.overview-task:last-child,
.overview-booking:last-child {
  border-bottom: 0;
  padding-bottom: 0;
}
.overview-task-label,
.overview-booking > div {
  flex: 1;
  min-width: 0;
}
.overview-task:hover {
  color: var(--accent);
}
.overview-task-icon {
  color: var(--accent);
}
.overview-recent {
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
}
.overview-booking small {
  display: block;
  margin-top: 3px;
  color: var(--muted);
}
.overview-booking .badge {
  max-width: 45%;
  white-space: normal;
}
.overview-empty {
  margin: 14px 0 0;
}
@media (max-width: 780px) {
  .overview-details {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 430px) {
  .overview-stats {
    gap: 8px;
  }
  .overview-stat {
    padding: 12px;
  }
}
</style>
