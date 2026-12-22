<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { reservationsApi } from "../api/reservations";
import { exportsApi } from "../api/exports";
import { errorMessage } from "../api/http";
import { useCampus } from "../composables/useCampus";
import { refreshReviewTasks } from "../composables/useReviewTasks";
import { authState } from "../stores/auth";
import { formatDateTime } from "../utils/presentation";
import { cancelReasonLabel } from "../utils/presentation";
import { checkInDeadline } from "../utils/attendancePresentation";
import StatusBadge from "../components/StatusBadge.vue";
import AppIcon from "../components/common/AppIcon.vue";
import CareerRoomReviews from "../components/CareerRoomReviews.vue";
import MemberView from "./MemberView.vue";
import type { AdminReservation, ReservationCategory } from "../types/api";

const { state, isDemo } = useCampus();
const route = useRoute();
const router = useRouter();
const sections = [
  { value: "records", label: "预约记录" },
  { value: "career", label: "职达空间审核" },
  { value: "credit", label: "申诉审核" },
] as const;
const section = computed(() => {
  const value = route.query.section;
  return value === "career" || value === "credit" ? value : "records";
});
const categories: { value: ReservationCategory; label: string }[] = [
  { value: "LIBRARY", label: "图书馆" },
  { value: "CLASSROOM", label: "教室" },
  { value: "SPORTS", label: "体育场所" },
];
const pendingClassroom = computed(() => section.value === "records" &&
  route.query.category === "CLASSROOM" && route.query.status === "PENDING_APPROVAL");
const category = ref<ReservationCategory>(pendingClassroom.value ? "CLASSROOM" : "LIBRARY");
const location = ref("");
const date = ref("");
const status = ref(pendingClassroom.value ? "PENDING_APPROVAL" : "");
const activeFilters = ref({ location: "", date: "", status: status.value });
const classroom = computed(() => category.value === "CLASSROOM");
const page = ref(1);
const pageSize = 10;
const total = ref(0);
const loading = ref(false);
const loadError = ref("");
const rows = ref<AdminReservation[]>([]);
const exporting = ref(false);
const exportError = ref("");
const reviewDialog = ref<HTMLDialogElement | null>(null);
const reviewRow = ref<AdminReservation | null>(null);
const approving = ref(false);
const reason = ref("");
const reviewing = ref(false);
const reviewError = ref("");
const reviewMessage = ref("");

function openReview(row: AdminReservation, approved: boolean) {
  reviewRow.value = row;
  approving.value = approved;
  reason.value = "";
  reviewError.value = "";
  reviewMessage.value = "";
  reviewDialog.value?.showModal();
}

async function submitReview() {
  const row = reviewRow.value;
  if (!row || reviewing.value) return;
  const explanation = reason.value.trim();
  if (!approving.value && !explanation) {
    reviewError.value = "请输入驳回理由。";
    return;
  }
  reviewing.value = true;
  reviewError.value = "";
  try {
    await reservationsApi.review(row.reservationId, approving.value, explanation || undefined);
    void refreshReviewTasks(true);
    reviewDialog.value?.close();
    reviewMessage.value = approving.value ? "已通过教室预约。" : "已驳回预约，申请人可查看理由。";
    await refresh();
    if (page.value > totalPages.value) page.value = totalPages.value;
  } catch (error) {
    reviewError.value = errorMessage(error);
  } finally {
    reviewing.value = false;
  }
}

async function exportRows(format: "xlsx" | "csv") {
  if (isDemo) {
    exportError.value = "演示模式不提供导出，请使用真实数据模式";
    return;
  }
  if (total.value === 0) {
    exportError.value = "当前筛选没有可导出的记录，请调整地点、日期或状态后重试";
    return;
  }
  exporting.value = true;
  exportError.value = "";
  try {
    await exportsApi.reservations(format, {
      category: category.value,
      ...activeFilters.value,
    });
  } catch (exception) {
    exportError.value = errorMessage(exception);
  } finally {
    exporting.value = false;
  }
}

const statusOptions = computed(() => [
  { value: "", label: "全部状态" },
  ...(classroom.value ? [{ value: "PENDING_APPROVAL", label: "待审批" }] : []),
  { value: "RESERVED", label: "已预约" },
  { value: "CHECKED_IN", label: "使用中" },
  { value: "COMPLETED", label: "已完成" },
  { value: "CANCELLED", label: "已取消" },
]);
const totalPages = computed(() =>
  Math.max(1, Math.ceil(total.value / pageSize)),
);

function demoRows(): AdminReservation[] {
  return state.bookings
    .filter((booking) => {
      const space = state.resources.find(
        (item) => item.id === booking.resourceId,
      );
      if (!space) return false;
      const spaceCategory = space.kind === "CLASSROOM" || space.kind === "SPORTS"
        ? space.kind : "LIBRARY";
      const filters = activeFilters.value;
      return spaceCategory === category.value &&
        (!filters.location || [space.location, space.code].some(value => value.toLowerCase().includes(filters.location.toLowerCase()))) &&
        (!filters.date || booking.date === filters.date) &&
        (!filters.status || booking.state === filters.status);
    })
    .map((booking) => {
      const space = state.resources.find(
        (item) => item.id === booking.resourceId,
      );
      return {
        reservationId: booking.id,
        resourceId: booking.resourceId,
        resourceName: space?.name ?? booking.resourceId,
        resourceType: space?.resourceType ?? "",
        location: space?.location ?? "",
        unitLabel: space?.code ?? "",
        userAccount: authState.user?.account ?? "",
        userDisplayName: authState.user?.displayName ?? "",
        startTime: booking.startTime ?? `${booking.date}T00:00:00+08:00`,
        endTime: booking.endTime ?? `${booking.date}T23:59:59+08:00`,
        status: booking.state as AdminReservation["status"],
        createdAt: booking.startTime ?? `${booking.date}T00:00:00+08:00`,
        arrivalDeadline: booking.arrivalDeadline ?? null,
        cancelReason: booking.cancelReason ?? null,
        applicationReason: booking.applicationReason ?? null,
        reviewReason: booking.reviewReason ?? null,
      };
    });
}

let sequence = 0;
async function refresh() {
  if (isDemo) {
    const all = demoRows();
    total.value = all.length;
    rows.value = all.slice((page.value - 1) * pageSize, page.value * pageSize);
    return;
  }
  const version = ++sequence;
  loading.value = true;
  loadError.value = "";
  try {
    const data = await reservationsApi.adminList({
      category: category.value,
      ...activeFilters.value,
      page: page.value,
      size: pageSize,
    });
    if (version !== sequence) return;
    rows.value = data.items;
    total.value = data.total;
  } catch (error) {
    if (version !== sequence) return;
    rows.value = [];
    total.value = 0;
    loadError.value = errorMessage(error);
  } finally {
    if (version === sequence) loading.value = false;
  }
}

function applyFilters() {
  activeFilters.value = { location: location.value.trim(), date: date.value, status: status.value };
  if (pendingClassroom.value &&
    (category.value !== "CLASSROOM" || status.value !== "PENDING_APPROVAL" || activeFilters.value.location || date.value)) {
    void router.replace({ name: "admin-reservations" });
  }
  exportError.value = "";
  if (page.value === 1) void refresh();
  else page.value = 1;
}
function selectCategory(next: ReservationCategory) {
  if (next === category.value) return;
  category.value = next;
  if (next !== "CLASSROOM" && status.value === "PENDING_APPROVAL") status.value = "";
  reviewMessage.value = "";
  applyFilters();
}
function resetFilters() {
  location.value = "";
  date.value = "";
  status.value = "";
  applyFilters();
}
function goPage(next: number) {
  page.value = Math.min(Math.max(1, next), totalPages.value);
}

watch([page, section, pendingClassroom], ([, currentSection, shortcut], [, previousSection, previousShortcut]) => {
  if (currentSection !== "records") return;
  if (shortcut && !previousShortcut) {
    category.value = "CLASSROOM";
    location.value = "";
    date.value = "";
    status.value = "PENDING_APPROVAL";
    applyFilters();
  } else if (shortcut === previousShortcut || currentSection !== previousSection) {
    void refresh();
  }
});
onMounted(() => {
  if (section.value === "records") void refresh();
});
</script>

<template>
  <h1 class="admin-page-title">预约总览</h1>
  <div class="category-tabs reservation-categories" role="group" aria-label="预约与审核">
    <button v-for="item in sections" :key="item.value" type="button"
      :class="{ active: section === item.value }" :aria-pressed="section === item.value"
      @click="router.push({ name: 'admin-reservations', query: item.value === 'records' ? {} : { section: item.value } })"
    >{{ item.label }}</button>
  </div>
  <CareerRoomReviews v-if="section === 'career'" />
  <MemberView v-else-if="section === 'credit'" review-only />
  <template v-else>
  <div class="category-tabs reservation-categories" role="group" aria-label="场地分类">
    <button v-for="item in categories" :key="item.value" type="button"
      :class="{ active: category === item.value }"
      :aria-pressed="category === item.value" @click="selectCategory(item.value)"
    >{{ item.label }}</button>
  </div>

  <form class="panel reservation-search" @submit.prevent="applyFilters">
    <div class="form-columns">
      <label class="form-field"
        >地点或编号标签<input
          v-model="location"
          class="input"
          placeholder="如图书馆、A-01"
      /></label>
      <label class="form-field"
        >日期<input v-model="date" class="input" type="date"
      /></label>
      <label class="form-field"
        >状态<select v-model="status" class="input">
          <option
            v-for="item in statusOptions"
            :key="item.value"
            :value="item.value"
          >
            {{ item.label }}
          </option>
        </select></label
      >
    </div>
    <div class="inline-actions">
      <button type="submit" class="button primary" :disabled="loading">
        <AppIcon name="search" :size="16" />查询
      </button>
      <button type="button" class="button secondary" :disabled="loading" @click="resetFilters">
        重置
      </button>
      <button
        type="button"
        class="button secondary"
        :disabled="exporting || loading"
        @click="exportRows('xlsx')"
      >
        <AppIcon name="download" :size="16" />{{ exporting ? "导出中…" : "导出 Excel" }}
      </button>
      <button
        type="button"
        class="button secondary"
        :disabled="exporting || loading"
        @click="exportRows('csv')"
      >
        <AppIcon name="download" :size="16" />导出 CSV
      </button>
      <span v-if="exportError" class="error-message" role="alert">{{
        exportError
      }}</span>
      <span v-if="!loading && !loadError" class="count-pill">{{ total }} 条记录</span>
    </div>
  </form>

  <p v-if="reviewMessage" class="muted" role="status">{{ reviewMessage }}</p>
  <div v-if="loading" class="panel empty-state" role="status">正在读取预约记录…</div>
  <p v-else-if="loadError" class="error-message" role="alert">{{ loadError }}</p>
  <p v-else-if="!rows.length" class="panel empty-state">当前筛选没有预约记录。</p>
  <div v-else class="table-wrap panel" role="region" aria-label="管理预约列表" tabindex="0">
    <table class="schedule-table">
      <thead>
        <tr>
          <th>预约编号</th>
          <th>资源 / 地点</th>
          <th>使用人</th>
          <th>时段</th>
          <th>状态</th>

          <th>说明 / 截止时间</th>

          <th>创建时间</th>
          <th v-if="!isDemo && classroom">审批操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.reservationId">
          <td>#{{ row.reservationId }}</td>
          <td>
            <strong>{{ row.resourceName }}</strong>
            <small>{{ row.location }} · {{ row.unitLabel }}</small>
          </td>
          <td>
            {{ row.userDisplayName || row.userAccount }}
            <small>{{ row.userAccount }}</small>
          </td>
          <td>
            {{ formatDateTime(row.startTime) }} —<br />
            {{ formatDateTime(row.endTime) }}
          </td>
          <td>

            <StatusBadge
              :status="row.status"
              :resource-type="row.resourceType"
              :cancel-reason="row.cancelReason"
            />

          </td>

          <td>
            <span v-if="row.resourceType === 'CLASSROOM' && row.status === 'PENDING_APPROVAL'" class="text-sm text-muted">
              申请理由：{{ row.applicationReason || "未记录" }}
            </span>
            <span v-else-if="row.status === 'CANCELLED'" class="text-sm text-muted">
              <!-- 因为徽章已经展示了原因，这里就不重复展示了，如果有更长的说明可以在这里加 -->
              {{ row.reviewReason ?? cancelReasonLabel(row.cancelReason) ?? row.cancelReason ?? "未记录" }}
            </span>
            <span v-else-if="row.status === 'RESERVED' && checkInDeadline(row)" class="text-sm text-muted">
              最晚: {{ formatDateTime(checkInDeadline(row)!) }}
            </span>
            <span v-else-if="row.resourceType === 'DISCUSSION_ROOM'" class="text-sm text-muted">
              无需签到
            </span>
            <span v-else class="text-sm text-muted">—</span>
          </td>

          <td>{{ formatDateTime(row.createdAt) }}</td>
          <td v-if="!isDemo && classroom">
            <div v-if="row.resourceType === 'CLASSROOM' && row.status === 'PENDING_APPROVAL'" class="inline-actions">
              <button class="button secondary" @click="openReview(row, true)">通过</button>
              <button class="button secondary" @click="openReview(row, false)">驳回</button>
            </div>
            <span v-else class="muted">—</span>
          </td>
        </tr>
      </tbody>
    </table>
  </div>

  <div v-if="!loadError && totalPages > 1" class="pagination">
    <button class="button secondary" :disabled="loading || page <= 1" @click="goPage(page - 1)">
      上一页
    </button>
    <span>第 {{ page }} / {{ totalPages }} 页</span>
    <button
      class="button secondary"
      :disabled="loading || page >= totalPages"
      @click="goPage(page + 1)"
    >
      下一页
    </button>
  </div>
  <dialog ref="reviewDialog" class="modal" aria-labelledby="review-title"
    @cancel="reviewing && $event.preventDefault()">
    <form @submit.prevent="submitReview">
      <h2 id="review-title">{{ approving ? "通过教室预约" : "驳回教室预约" }}</h2>
      <p v-if="reviewRow">{{ reviewRow.resourceName }} · #{{ reviewRow.reservationId }}</p>
      <label v-if="!approving" class="form-field">
        驳回理由
        <textarea v-model="reason" class="input" rows="4" maxlength="500" required />
      </label>
      <p v-if="reviewError" class="error-message" role="alert">{{ reviewError }}</p>
      <div class="modal-actions">
        <button type="button" class="button secondary" :disabled="reviewing" @click="reviewDialog?.close()">返回</button>
        <button type="submit" class="button primary" :disabled="reviewing">
          {{ reviewing ? "提交中…" : approving ? "确认通过" : "确认驳回" }}
        </button>
      </div>
    </form>
  </dialog>
  </template>
</template>

<style scoped>
.reservation-categories { margin-bottom: 18px; }
.reservation-search { padding: clamp(14px, 2vw, 24px); margin-bottom: 18px; }
.reservation-search .form-columns { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.reservation-search .inline-actions { flex-wrap: wrap; gap: 8px; }
.schedule-table td small { display: block; }
@media (max-width: 700px) {
  .reservation-search .form-columns { grid-template-columns: 1fr; }
}
</style>
