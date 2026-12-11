<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { reservationsApi } from "../api/reservations";
import { exportsApi } from "../api/exports";
import { errorMessage } from "../api/http";
import { useCampus } from "../composables/useCampus";
import { authState } from "../stores/auth";
import { formatDateTime } from "../utils/presentation";
import { cancelReasonLabel } from "../utils/presentation";
import { checkInDeadline } from "../utils/attendancePresentation";
import StatusBadge from "../components/StatusBadge.vue";
import type { AdminReservation } from "../types/api";

const { state, isDemo } = useCampus();
const location = ref("");
const date = ref("");
const status = ref("");
const page = ref(1);
const pageSize = 10;
const total = ref(0);
const loading = ref(false);
const loadError = ref("");
const rows = ref<AdminReservation[]>([]);
const exporting = ref(false);
const exportError = ref("");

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
      location: location.value,
      date: date.value,
      status: status.value,
    });
  } catch (exception) {
    exportError.value = errorMessage(exception);
  } finally {
    exporting.value = false;
  }
}

const statusOptions = [
  { value: "", label: "全部状态" },
  { value: "RESERVED", label: "已预约" },
  { value: "CHECKED_IN", label: "使用中" },
  { value: "COMPLETED", label: "已完成" },
  { value: "CANCELLED", label: "已取消" },
];
const totalPages = computed(() =>
  Math.max(1, Math.ceil(total.value / pageSize)),
);

function demoRows(): AdminReservation[] {
  return state.bookings
    .filter((booking) => {
      const space = state.resources.find(
        (item) => item.id === booking.resourceId,
      );
      return (
        (!location.value || space?.location.includes(location.value)) &&
        (!date.value || booking.date.startsWith(date.value)) &&
        (!status.value || booking.state === status.value)
      );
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
      location: location.value || undefined,
      date: date.value || undefined,
      status: status.value || undefined,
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
  if (page.value === 1) void refresh();
  else page.value = 1;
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

watch(page, refresh);
onMounted(refresh);
</script>

<template>
  <section class="page-intro">
    <span class="eyebrow">ADMIN / 预约查询</span>
    <h1>预约总览<span class="heading-note">管理员历史与实时预约。</span></h1>
    <p>按地点、日期与状态筛选全校预约，用于核对与统计。</p>
  </section>

  <div class="panel">
    <div class="form-columns">
      <label class="form-field"
        >地点<input
          v-model="location"
          class="input"
          placeholder="例如：图书馆 / 体育馆"
          @keyup.enter="applyFilters"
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
      <button class="button" :disabled="loading" @click="applyFilters">
        查询
      </button>
      <button class="button secondary" :disabled="loading" @click="resetFilters">
        重置
      </button>
      <button
        class="button secondary"
        :disabled="exporting || loading"
        @click="exportRows('xlsx')"
      >
        {{ exporting ? "导出中…" : "导出 Excel" }}
      </button>
      <button
        class="button secondary"
        :disabled="exporting || loading"
        @click="exportRows('csv')"
      >
        导出 CSV
      </button>
      <span v-if="exportError" class="error-message" role="alert">{{
        exportError
      }}</span>
      <span v-if="!loading && !loadError" class="count-pill">{{ total }} 条记录</span>
    </div>
  </div>

  <div v-if="loading" class="panel empty-state" role="status">正在读取预约记录…</div>
  <p v-else-if="loadError" class="error-message" role="alert">{{ loadError }}</p>
  <p v-else-if="!rows.length" class="panel empty-state">当前筛选没有预约记录。</p>
  <div v-else class="table-wrap" role="region" aria-label="管理预约列表" tabindex="0">
    <table class="table">
      <thead>
        <tr>
          <th>预约编号</th>
          <th>资源 / 地点</th>
          <th>使用人</th>
          <th>时段</th>
          <th>状态</th>

          <th>说明 / 截止时间</th>

          <th>创建时间</th>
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
            <span v-if="row.status === 'CANCELLED'" class="text-sm text-muted">
              <!-- 因为徽章已经展示了原因，这里就不重复展示了，如果有更长的说明可以在这里加 -->
              {{ cancelReasonLabel(row.cancelReason) ?? row.cancelReason ?? "未记录" }}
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
</template>
