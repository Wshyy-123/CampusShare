<script setup lang="ts">
import { formatDateTime } from "../utils/presentation";
import type { ImportItem, ReservationStatus } from "../types/api";

defineProps<{ items: ImportItem[] }>();

const labels: Record<ImportItem["status"], string> = {
  READY: "可导入",
  SUCCESS: "成功",
  PENDING: "需处理",
  ERROR: "错误",
};
const reservationLabels: Record<ReservationStatus, string> = {
  PENDING_APPROVAL: "待审批",
  RESERVED: "待到场",
  CHECKED_IN: "已到场",
  CANCELLED: "已取消",
  COMPLETED: "已完成",
};
</script>

<template>
  <div class="table-wrap panel import-results-table" tabindex="0" role="region" aria-label="课表逐行结果">
    <table class="schedule-table">
      <thead>
        <tr>
          <th scope="col">文件行</th>
          <th scope="col">课程与资源</th>
          <th scope="col">处置结果</th>
          <th scope="col">受影响预约</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(item, index) in items" :key="index">
          <td class="tabular">第 {{ item.rowNumber }} 行<small v-if="item.expandedFrom">{{ item.expandedFrom }}</small></td>
          <td>
            <strong>{{ item.resourceName || "—" }}</strong>
            <small v-if="item.resourceId">#{{ item.resourceId }}</small>
            <small v-if="item.note">{{ item.note }}</small>
            <small v-if="item.startAt && item.endAt" class="tabular">
              {{ formatDateTime(item.startAt) }} – {{ formatDateTime(item.endAt) }}
            </small>
          </td>
          <td>
            <span class="result-status" :class="item.status.toLowerCase()">
              {{ item.code === "ALREADY_IMPORTED" ? "已存在" : labels[item.status] }}
            </span>
            <small v-if="item.reason">{{ item.reason }}</small>
            <small v-if="item.scheduleId">教学占用 #{{ item.scheduleId }}<template v-if="item.sourceBatchId"> · 批次 #{{ item.sourceBatchId }}</template></small>
          </td>
          <td>
            <ul v-if="item.affectedReservations.length" class="affected-bookings">
              <li v-for="booking in item.affectedReservations" :key="booking.reservationId">
                #{{ booking.reservationId }} · {{ reservationLabels[booking.status] }}
                <small class="tabular">{{ formatDateTime(booking.startAt) }} – {{ formatDateTime(booking.endAt) }}</small>
              </li>
            </ul>
            <span v-else>—</span>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<style scoped>
.import-results-table {
  margin-block: 12px;
  max-height: 360px;
  max-width: 100%;
  overflow: auto;
}
.import-results-table .schedule-table { min-width: 620px; }
.import-results-table th { position: sticky; top: 0; background: var(--panel, #191e1b); }
.import-results-table td { vertical-align: top; overflow-wrap: anywhere; }
.import-results-table small { display: block; margin-top: 4px; color: var(--muted); }
.result-status { font-weight: 600; }
.result-status.ready, .result-status.success { color: var(--accent); }
.result-status.error { color: #f5b5c2; }
.result-status.pending { color: #f1ce86; }
.affected-bookings { margin: 0; padding: 0; list-style: none; }
.affected-bookings li + li { margin-top: 8px; }
</style>
