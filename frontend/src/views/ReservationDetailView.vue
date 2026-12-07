没问题！为了让你看得更清楚，我把所有改动过的地方都用醒目的注释标出来了。你可以直接对比原代码，或者直接把这段覆盖进去。

修改点主要集中在**最晚确认时间的展示**、**二维码按钮的动态状态**以及**多出来的 CSS 样式**。

### 完整代码（含修改区域注释）：

```vue
<script setup lang="ts">
import { computed, ref, watch, onBeforeUnmount } from "vue";
import { useRoute } from "vue-router";
import { errorMessage } from "../api/http";
import { reservationsApi } from "../api/reservations";
import type { Reservation } from "../types/api";
import { useCampus } from "../composables/useCampus";
import { useCurrentTime } from "../composables/useCurrentTime";
import LibraryCardPanel from "../components/LibraryCardPanel.vue";
import { authState } from "../stores/auth";
import PlaceCodeDialog from "../components/PlaceCodeDialog.vue";
import { cancelReasonLabel, resourceTypeLabel, stateLabels } from "../utils/presentation";
import StatusBadge from "../components/StatusBadge.vue";

const SPORTS_TYPES = ["BADMINTON", "TABLE_TENNIS", "TENNIS"];

const route = useRoute();
const campus = useCampus();
const now = useCurrentTime();
const placeCode = ref<InstanceType<typeof PlaceCodeDialog> | null>(null);
const reservation = ref<Reservation | null>(null);
const loading = ref(true);
const error = ref("");
const actionLoading = ref(false);
const actionMessage = ref("");
const actionError = ref("");

const isSports = computed(
  () =>
    reservation.value !== null &&
    SPORTS_TYPES.includes(reservation.value.resourceType),
);

// ==========================================
// 【修改点 1】：新增判断是否为讨论室的计算属性
// ==========================================
const isDiscussionRoom = computed(() => reservation.value?.resourceType === "DISCUSSION_ROOM");

// 取消规则保持不变：座位不能主动取消，仅未开始的体育/教室/讨论室可取消
const canCancel = computed(() => {
  const current = reservation.value;
  if (
    !current ||
    (!isSports.value &&
      !["CLASSROOM", "DISCUSSION_ROOM"].includes(current.resourceType))
  )
    return false;
  return (
    current.status === "RESERVED" && Date.parse(current.startTime) > now.value
  );
});

// ==========================================
// 【修改点 2】：新增计算属性，统一控制扫码按钮的状态与文案
// ==========================================
const scanActionState = computed(() => {
  const current = reservation.value;
  if (!current || isDiscussionRoom.value) return { disabled: true, text: "查看地点二维码" };
  if (current.status === "CANCELLED") return { disabled: true, text: "预约已取消" };
  if (current.status === "COMPLETED" && current.checkOutAt) return { disabled: true, text: "已完成签退" };
  
  if (current.status === "RESERVED") {
    // 没到开始时间
    if (now.value < Date.parse(current.startTime)) {
      return { disabled: true, text: "未到开始时间" };
    }
    // 超过开始后15分钟
    if (now.value >= Date.parse(current.startTime) + 15 * 60 * 1000) {
      return { disabled: true, text: "已超过签到时间" };
    }
  }
  // 体育场地已签到，但还没到结束时间
  if (current.status === "CHECKED_IN" && isSports.value && now.value < Date.parse(current.endTime)) {
    return { disabled: true, text: "未到签退时间" };
  }

  return { disabled: false, text: "查看地点二维码" };
});

// 注：原代码里未使用的 canCheckIn 和 canCheckOut 已删除，解决 TS 警告。

let generation = 0;
async function load() {
  const version = ++generation;
  reservation.value = null;
  actionMessage.value = "";
  actionError.value = "";
  loading.value = true;
  error.value = "";
  try {
    const result = await reservationsApi.detail(String(route.params.id));
    if (version === generation) reservation.value = result;
  } catch (exception) {
    if (version === generation) error.value = errorMessage(exception);
  } finally {
    if (version === generation) loading.value = false;
  }
}

async function cancel() {
  const current = reservation.value;
  if (!current || actionLoading.value) return;
  const version = generation;
  actionLoading.value = true;
  actionMessage.value = "";
  actionError.value = "";
  try {
    const result = await campus.cancelReservation(current.reservationId);
    if (version !== generation) return;
    if (result) {
      reservation.value = result;
      actionMessage.value = "已取消，场地已释放";
    } else actionError.value = campus.state.error || "取消未成功";
  } finally {
    actionLoading.value = false;
  }
}

function formatDateTime(iso: string | null): string {
  if (!iso) return "—";
  return `${iso.slice(0, 10)} ${iso.slice(11, 16)}`;
}

watch(
  () => [route.params.id, authState.user?.id],
  () => {
    void load();
  },
  { immediate: true },
);
onBeforeUnmount(() => {
  generation++;
});
</script>

<template>
  <section>
    <div class="page-head">
      <div>
        <p class="small">
          <RouterLink to="/bookings" class="back-link"
            >← 返回我的预约</RouterLink
          >
        </p>
        <h1>预约详情</h1>
        <p v-if="reservation">{{ reservation.resourceName }}</p>
      </div>
    </div>

    <div v-if="loading" class="card empty">正在加载预约详情…</div>
    <div v-else-if="error" class="card empty">
      <strong>无法查看这条预约</strong>
      <p class="small">{{ error }}</p>
      <RouterLink class="btn btn-primary" to="/bookings"
        >返回我的预约</RouterLink
      >
    </div>

    <div v-else-if="reservation" class="stack">
      <div class="card panel detail-head">
        <div>
          <span class="pill">{{
            resourceTypeLabel(reservation.resourceType)
          }}</span>
          <h2>{{ reservation.resourceName }}</h2>
          <p class="small">
            {{ reservation.location }} · {{ reservation.unitLabel }}
          </p>
        </div>
        <StatusBadge
          :status="reservation.status"
          :cancel-reason="reservation.cancelReason"
          :resource-type="reservation.resourceType"
        />
      </div>

      <div class="card panel">
        <h2>预约信息</h2>
        <dl class="detail-grid">
          <div class="detail-item">
            <dt>预约号</dt>
            <dd class="mono">#{{ reservation.reservationId }}</dd>
          </div>
          <div class="detail-item">
            <dt>资源编号</dt>
            <dd class="mono">#{{ reservation.resourceId }}</dd>
          </div>
          <div class="detail-item">
            <dt>使用时段</dt>
            <dd>
              {{ formatDateTime(reservation.startTime) }} –
              {{ formatDateTime(reservation.endTime) }}
            </dd>
          </div>
          <div class="detail-item">
            <dt>当前状态</dt>
            <dd>{{ stateLabels[reservation.status] }}</dd>
          </div>
          <div class="detail-item">
            <dt>预约成功时间</dt>
            <dd>{{ formatDateTime(reservation.acceptedAt) }}</dd>
          </div>
          
          <!-- ========================================== -->
          <!-- 【修改点 3】：最晚确认时间的展示逻辑 -->
          <!-- 1. 判断是否讨论室，显示"无需签到" -->
          <!-- 2. 如果已超时未签到，文字变红 -->
          <!-- ========================================== -->
          <div class="detail-item">
            <dt>最晚确认时间</dt>
            <dd :class="{ 'text-red': reservation.status === 'RESERVED' && reservation.arrivalDeadline && now > Date.parse(reservation.arrivalDeadline) }">
              <template v-if="isDiscussionRoom">无需签到</template>
              <template v-else>{{ formatDateTime(reservation.arrivalDeadline) }}</template>
            </dd>
          </div>
          
          <div class="detail-item">
            <dt>确认到馆时间</dt>
            <dd>{{ formatDateTime(reservation.checkInAt) }}</dd>
          </div>
          <div class="detail-item">
            <dt>签退时间</dt>
            <dd>{{ formatDateTime(reservation.checkOutAt) }}</dd>
          </div>
          <div v-if="reservation.status === 'CANCELLED'" class="detail-item">
            <dt>取消原因</dt>
            <dd>{{ cancelReasonLabel(reservation.cancelReason) ?? reservation.cancelReason ?? "—" }}</dd>
          </div>
          <div class="detail-item">
            <dt>创建时间</dt>
            <dd>{{ formatDateTime(reservation.createdAt) }}</dd>
          </div>
        </dl>
      </div>

      <section v-if="reservation.courseConflict" class="card panel" aria-label="课程冲突取消依据">
        <h2>课程冲突取消依据</h2>
        <dl class="detail-grid">
          <div class="detail-item">
            <dt>当时的资源</dt>
            <dd>{{ reservation.courseConflict.resourceName }} · #{{ reservation.courseConflict.resourceId }}</dd>
          </div>
          <div class="detail-item">
            <dt>原预约时段</dt>
            <dd>{{ formatDateTime(reservation.courseConflict.reservationStartAt) }} – {{ formatDateTime(reservation.courseConflict.reservationEndAt) }}</dd>
          </div>
          <div class="detail-item">
            <dt>课程时段</dt>
            <dd>{{ formatDateTime(reservation.courseConflict.courseStartAt) }} – {{ formatDateTime(reservation.courseConflict.courseEndAt) }}</dd>
          </div>
          <div class="detail-item">
            <dt>导入来源</dt>
            <dd class="course-source">
              {{ reservation.courseConflict.fileName }} · 第 {{ reservation.courseConflict.rowNumber }} 行 · 批次 #{{ reservation.courseConflict.batchId }}
              <span v-if="reservation.courseConflict.expandedFrom"> · {{ reservation.courseConflict.expandedFrom }}</span>
            </dd>
          </div>
          <div v-if="reservation.courseConflict.courseNote" class="detail-item">
            <dt>课程说明</dt>
            <dd class="course-source">{{ reservation.courseConflict.courseNote }}</dd>
          </div>
        </dl>
      </section>

      <LibraryCardPanel
        v-if="reservation.resourceType === 'LIBRARY_SEAT'"
        :reservation="reservation"
        @updated="reservation = $event"
      />
      
      <div
        v-if="
          isSports ||
          ['CLASSROOM', 'DISCUSSION_ROOM'].includes(reservation.resourceType)
        "
        class="card panel"
      >
        <h2>
          {{
            isSports
              ? "体育场地操作"
              : reservation.resourceType === "DISCUSSION_ROOM"
                ? "讨论室操作"
                : "教室操作"
          }}
        </h2>
        <p v-if="isDiscussionRoom" class="small">
          预约开始前可取消，取消后立即释放时段并保留记录。开始后不可主动取消。
        </p>
        <p v-else class="small">
          使用前可取消；开始后 15 分钟内签到；体育预约已到结束时间后可扫码签退。
        </p>
        <div style="display: flex; gap: 12px; flex-wrap: wrap; margin: 12px 0">
          <button
            v-if="canCancel"
            class="btn"
            :disabled="actionLoading"
            @click="cancel"
          >
            使用前取消
          </button>
          
          <!-- ========================================== -->
          <!-- 【修改点 4】：扫码按钮增加 :disabled 属性 -->
          <!-- 按钮文字使用 scanActionState.text 动态展示 -->
          <!-- ========================================== -->
          <button
            v-if="!isDiscussionRoom"
            class="button secondary"
            :disabled="scanActionState.disabled"
            @click="placeCode?.open(reservation.resourceId, reservation.resourceName, reservation.location)"
          >
            {{ scanActionState.text }}
          </button>
          
          <!-- ========================================== -->
          <!-- 【修改点 5】：按钮下的提示文案，根据状态动态显示 -->
          <!-- 只有处于可操作状态（未 disabled）时才展示提示 -->
          <!-- ========================================== -->
          <p v-if="!isDiscussionRoom && !scanActionState.disabled" class="small">
            {{ reservation.status === 'RESERVED' ? '请在规定时间内扫描现场二维码签到。' : '体育场地已结束，请扫描现场二维码进行签退。' }}
          </p>
        </div>
        <p v-if="actionMessage" class="alert alert-success">
          {{ actionMessage }}
        </p>
        <p v-if="actionError" class="alert alert-warning">{{ actionError }}</p>
      </div>

      <div
        v-if="isSports || reservation.resourceType === 'CLASSROOM'"
        class="alert alert-warning"
      >
        教室和体育到期由后台自动释放；体育签退单独记录，不依赖签退才能释放。
      </div>
    </div>
    <PlaceCodeDialog ref="placeCode" />
  </section>
</template>

<style scoped>
.course-source {
  overflow-wrap: anywhere;
}

/* ========================================== */
/* 【修改点 6】：新增超时警告的红色文本样式 */
/* ========================================== */
.text-red {
  color: #f56c6c;
  font-weight: bold;
}
</style>
```