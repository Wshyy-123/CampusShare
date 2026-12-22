<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage, HttpError } from "../api/http";
import { reservationsApi } from "../api/reservations";
import { resourcesApi } from "../api/resources";
import type { Availability, Reservation } from "../types/api";
import { blockLabel } from "../utils/scheduleLabels";
import BookingTimeline from "../components/BookingTimeline.vue";
import AppIcon from "../components/common/AppIcon.vue";
import type { TimelineRange } from "../utils/bookingTimeline";
import { timeToHour } from "../utils/bookingRange";
import { isBookingDay, slotStart } from "../utils/bookingTime";
import StatusBadge from "../components/StatusBadge.vue";
import { localDate, formatDateTime, formatHour } from "../utils/presentation";
import { useCurrentTime } from "../composables/useCurrentTime";
import { useCampus, notify } from "../composables/useCampus";
import { authState } from "../stores/auth";
const campus = useCampus();
const router = useRouter();
let loadSequence = 0;
onBeforeUnmount(() => {
  loadSequence++;
});

const route = useRoute();
const resourceId = String(route.params.id);
const availability = ref<Availability | null>(null);
const loading = ref(true);
const loadError = ref("");
const date = ref(typeof route.query.date === "string" && isBookingDay(route.query.date) ? route.query.date : localDate());
const startTime = ref("");
const endTime = ref("");
const applicationReason = ref("");
const submitting = ref(false);
const submitError = ref("");
const created = ref<Reservation | null>(null);
const reminder = ref<HTMLDialogElement | null>(null);
watch(created, (booking) => {
  const dialog = reminder.value;
  if (booking && dialog && !dialog.open) dialog.showModal();
  if (!booking && dialog?.open) dialog.close();
}, { flush: "post" });
const now = useCurrentTime();
const tomorrow = computed(() => localDate(new Date(now.value + 86_400_000)));
const today = computed(() => localDate(new Date(now.value)));
watch(today, (value) => {
  date.value = value;
  onDateChange();
});
const dayStart = computed(() => slotStart(date.value, 0));
const minimumStart = computed(() => {
  const minutes = Math.ceil((now.value - dayStart.value) / 60_000);
  return minutes >= 0 && minutes < 1440 ? formatHour(minutes / 60) : undefined;
});

let lastRequestKey = "";
let clientRequestId = "";

const resource = computed(() => availability.value?.resource ?? null);
const isSports = computed(() => ["BADMINTON", "TABLE_TENNIS", "TENNIS"].includes(resource.value?.resourceType ?? ""));
const startHour = computed(() => timeToHour(startTime.value));
const endHour = computed(() => endTime.value === "00:00" ? 24 : timeToHour(endTime.value));
const formRange = computed<TimelineRange | null>(() =>
  startHour.value < endHour.value ? { start: startHour.value, end: endHour.value } : null,
);
const selectedStart = computed(() => `${date.value}T${startTime.value}:00+08:00`);
const selectedEnd = computed(() =>
  endHour.value === 24 ? new Date(slotStart(date.value, 24)).toISOString() : `${date.value}T${endTime.value}:00+08:00`,
);
function hourOf(iso: string) {
  return (Date.parse(iso) - dayStart.value) / 3_600_000;
}
const timelineAvailability = computed(() =>
  (availability.value?.availablePeriods ?? []).map((period) => ({
    start: hourOf(period.startTime),
    end: hourOf(period.endTime),
  })),
);
const timelineBlocks = computed(() => [
  ...(availability.value?.blocks ?? []).map((block) => ({
    start: hourOf(block.startTime),
    end: hourOf(block.endTime),
  })),
  ...(availability.value?.reservations ?? []).map((booking) => ({
    start: hourOf(booking.startTime),
    end: hourOf(booking.endTime),
  })),
]);

const timeIssue = computed(() => {
  if (!availability.value) return "";
  if (!startTime.value && !endTime.value) return "";
  if (!date.value || !startTime.value || !endTime.value)
    return "请选择日期和完整的起止时间";
  if (!isBookingDay(date.value, now.value)) return "请选择今天或明天";
  if (!availability.value.resource.enabled) return "资源已停用";
  if (Date.parse(selectedStart.value) < now.value)
    return "不能预约已经开始的时段";
  if (!formRange.value) return "结束时间必须晚于开始时间";
  if (isSports.value && Math.round((endHour.value - startHour.value) * 60) > 90)
    return "体育场地单次预约最多 90 分钟";
  const block = availability.value.blocks.find((item) =>
    overlaps(
      selectedStart.value,
      selectedEnd.value,
      item.startTime,
      item.endTime,
    ),
  );
  if (block) {
    return `该时段存在${blockLabel(block.blockType)}：${block.reason}`;
  }
  const conflict = availability.value.reservations.find((item) =>
    overlaps(
      selectedStart.value,
      selectedEnd.value,
      item.startTime,
      item.endTime,
    ),
  );
  if (conflict) return "该时段已有预约，请选择其他时间";
  if (
    !availability.value.availablePeriods?.some(
      (slot) =>
        Date.parse(slot.startTime) <= Date.parse(selectedStart.value) &&
        Date.parse(slot.endTime) >= Date.parse(selectedEnd.value),
    )
  )
    return "所选时段当前不可约，请换一个时间";
  return "";
});

const localIssue = computed(() => {
  if (timeIssue.value || !formRange.value) return timeIssue.value;
  if (resource.value?.resourceType === "CLASSROOM") {
    const reasonLength = Array.from(applicationReason.value.trim()).length;
    if (!reasonLength) return "教室预约需要填写申请理由";
    if (reasonLength > 100) return "申请理由最多 100 字";
  }
  return "";
});

const highlightedRange = computed(() =>
  availability.value && !timeIssue.value ? formRange.value : null,
);

function selectRange(range: TimelineRange) {
  startTime.value = formatHour(range.start);
  endTime.value = range.end === 24 ? "00:00" : formatHour(range.end);
}
watch([startTime, endTime, applicationReason], () => { submitError.value = ""; });

async function loadAvailability() {
  const sequence = ++loadSequence;
  availability.value = null;
  loading.value = true;
  loadError.value = "";
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date.value)) {
    loadError.value = "请选择有效日期";
    loading.value = false;
    return;
  }
  try {
    const value = await resourcesApi.availability(resourceId, date.value);
    if(sequence===loadSequence && campus.state.resources.find(s=>s.id===resourceId)?.kind==="DISCUSSION_ROOM"){
      await router.replace({path:"/resources",query:{kind:"DISCUSSION_ROOM",room:resourceId}});
      return;
    }
    if (sequence === loadSequence && value.resource.resourceType === "LIBRARY_SEAT") {
      await router.replace({path:"/resources",query:{seat:resourceId}});
      return;
    }
    if (sequence === loadSequence) availability.value = value;
  } catch (exception) {
    if (sequence === loadSequence) loadError.value = errorMessage(exception);
  } finally {
    if (sequence === loadSequence) loading.value = false;
  }
}

function onDateChange() {
  created.value = null;
  startTime.value = "";
  endTime.value = "";
  lastRequestKey = "";
  void loadAvailability();
}

function ensureRequestId(): string {
  const key = `${resourceId}|${date.value}|${startTime.value}|${endTime.value}`;
  if (key !== lastRequestKey) {
    lastRequestKey = key;
    clientRequestId = crypto.randomUUID();
  }
  return clientRequestId;
}

async function submit() {
  if (submitting.value) return;
  if (!availability.value || loading.value) {
    submitError.value = "请先加载可用时段";
    return;
  }
  if (!isBookingDay(date.value)) {
    submitError.value = "请选择今天或明天";
    return;
  }
  if (Date.parse(selectedStart.value) < Date.now()) {
    submitError.value = "不能预约已经开始的时段，请重新选择时间";
    return;
  }
  if (!startTime.value || !endTime.value) {
    submitError.value = "请选择开始和结束时间";
    return;
  }
  if (localIssue.value) {
    submitError.value = localIssue.value;
    return;
  }
  submitting.value = true;
  submitError.value = "";
  try {
    created.value = await reservationsApi.create({
      resourceId,
      startTime: selectedStart.value,
      endTime: selectedEnd.value,
      applicationReason: resource.value?.resourceType === "CLASSROOM"
        ? applicationReason.value.trim()
        : undefined,
      clientRequestId: ensureRequestId(),
    });
    lastRequestKey = "";
    clientRequestId = "";
    await campus.initialize(true);
    await loadAvailability();
    window.scrollTo({ top: 0, behavior: "smooth" });
  } catch (exception) {
    submitError.value = errorMessage(exception);
    if (
      exception instanceof HttpError &&
      exception.code === "RESERVATION_CONFLICT"
    ) {
      await loadAvailability();
    }
  } finally {
    submitting.value = false;
  }
}

function overlaps(
  aStart: string,
  aEnd: string,
  bStart: string,
  bEnd: string,
): boolean {
  return (
    Date.parse(aStart) < Date.parse(bEnd) &&
    Date.parse(aEnd) > Date.parse(bStart)
  );
}

function typeLabel(type: string): string {
  const labels: Record<string, string> = {
    LIBRARY_SEAT: "图书馆座位",
    BADMINTON: "羽毛球场",
    TABLE_TENNIS: "乒乓球台",
    TENNIS: "网球场",
    DISCUSSION_ROOM: "讨论室",
    CLASSROOM: "教室",
  };
  return labels[type] ?? type;
}

onMounted(() => {
  if (authState.user?.role === "RESOURCE_ADMIN") {
    notify("管理员账号不能创建预约。");
    void router.replace("/resources");
    return;
  }
  void loadAvailability();
});
</script>

<template>
  <section>
    <div class="page-head">
      <div>
        <p class="small">
          <RouterLink to="/resources" class="back-link"
            ><AppIcon name="back" :size="16" />返回资源列表</RouterLink
          >
        </p>
        <h1>预约资源</h1>
        <p v-if="resource">{{ resource.name }} · {{ resource.location }}</p>
      </div>
      <RouterLink class="btn btn-ghost" to="/bookings">我的预约</RouterLink>
    </div>

    <div v-if="created" class="alert alert-success stack booking-confirmation">
      <div class="success-line">
        <strong>{{
          created.status === "PENDING_APPROVAL" ? "申请已提交，等待审批" :
            created.status === "RESERVED" ? "预约已确认" : "已找回预约记录"
        }}</strong>
        <StatusBadge
          :status="created.status"
          :resource-type="created.resourceType"
        />
      </div>
      <p class="confirmation-summary">
        {{ created.resourceName }} · {{ formatDateTime(created.startTime) }}–{{ formatDateTime(created.endTime) }}
      </p>
      <div class="inline-actions">
        <RouterLink
          class="btn btn-primary"
          :to="`/bookings/${created.reservationId}`"
          >查看预约详情</RouterLink
        >
        <RouterLink class="btn btn-ghost" to="/bookings">我的预约</RouterLink>
      </div>
    </div>

    <dialog ref="reminder" class="modal booking-reminder"
      aria-labelledby="booking-reminder-title" aria-describedby="booking-reminder-text">
      <div v-if="created" class="stack">
        <h2 id="booking-reminder-title">预约提醒</h2>
        <p id="booking-reminder-text">
          预约号 {{ created.reservationId }}。
          <template v-if="created.status === 'PENDING_APPROVAL'">请在「我的预约」查看审批结果，通过后方可到场扫码签到。</template>
          <template v-else-if="created.status === 'RESERVED'">请在预约开始前 5 分钟至开始后 15 分钟到场扫码签到。</template>
        </p>
        <div class="modal-actions">
          <button type="button" class="button primary" autofocus @click="reminder?.close()">
            知道了
          </button>
        </div>
      </div>
    </dialog>

    <div class="panel date-controlbar">
      <label class="field"
        >查看日期<input
          v-model="date"
          class="input"
          type="date"
          :min="today"
          :max="tomorrow"
          @change="onDateChange" /></label
      ><button
        class="button secondary"
        :disabled="loading"
        @click="loadAvailability"
      >
        重新加载
      </button>
    </div>
    <div v-if="loadError" class="alert alert-error">{{ loadError }}</div>
    <div v-else-if="loading" class="card empty">正在加载可约信息…</div>

    <div v-else-if="resource" class="two-column">
      <div class="stack">
        <form class="card panel stack" @submit.prevent="submit">
          <div>
            <h2>选择预约时段</h2>
            <p class="small">
              点击可预约的区间，或填写开始和结束时间。
            </p>
          </div>

          <BookingTimeline :date="date" :now="now"
            :available="timelineAvailability" :blocks="timelineBlocks"
            :selected="highlightedRange" :disabled="!resource.enabled"
            :interactive="!submitting" @select="selectRange" />

          <div class="form-grid">
            <label class="field">
              <span>开始时间</span>
              <input
                v-model="startTime"
                class="input"
                type="time"
                :min="minimumStart"
                :disabled="submitting"
                step="60"
              />
            </label>
            <label class="field">
              <span>结束时间</span>
              <input v-model="endTime" class="input" type="time" step="60" :disabled="submitting" />
            </label>
          </div>

          <label v-if="resource.resourceType === 'CLASSROOM'" class="field application-reason">
            <span>教室申请理由 <small>必填，最多 100 字</small></span>
            <textarea v-model="applicationReason" class="input" rows="3" maxlength="200"
              required :disabled="submitting" placeholder="说明预约教室的用途" />
            <small>{{ Array.from(applicationReason).length }} / 100</small>
          </label>

          <p v-if="endTime === '00:00'" class="small">结束时间为次日 00:00。</p>
          <div v-if="localIssue" class="alert alert-warning">
            {{ localIssue }}
          </div>

          <button
            class="btn btn-primary"
            type="submit"
            :disabled="submitting || !highlightedRange || !!localIssue || !resource.enabled"
          >
            {{ submitting ? "提交中…" : "提交预约" }}
          </button>

          <div v-if="submitError" class="alert alert-error">
            {{ submitError }}
          </div>
          <p class="small">
            提交前请核对日期、地点与使用规则，预约成功后可在“我的预约”查看。
          </p>
        </form>

      </div>

      <aside class="stack">
        <div class="card panel resource-summary">
          <span class="pill">{{ typeLabel(resource.resourceType) }}</span>
          <h2>{{ resource.name }}</h2>
          <p class="small">
            {{ resource.location }} · {{ resource.unitLabel }}
          </p>
          <p v-if="resource.enabled" class="pill pill-success">开放中</p>
          <p v-else class="pill pill-danger">已停用</p>
        </div>
        <div class="card panel">
          <h2>预约规则</h2>
          <ul class="rule-list">
            <li>同一资源的重叠时段只能存在一个有效预约。</li>
            <li>教学占用、停用安排和开放时段外均不可预约。</li>
            <li v-if="resource.resourceType === 'CLASSROOM'">教室预约通过管理员审批后方可签到。</li>
            <li v-if="isSports">每次最多 90 分钟，与同场地占用时段至少间隔 10 分钟。</li>
            <li>
              教室和体育场地可预约今天或明天，开始前可取消。
            </li>
            <li>
              教室和体育场地开始后 15
              分钟内签到。
            </li>
            <li>
              图书馆座位可在预约详情模拟刷卡入场、离场；教室和体育到场后扫描对应地点码签到，预约结束后自动释放。
            </li>
          </ul>
        </div>
      </aside>
    </div>

    <div v-else class="card empty">资源不存在或暂不可用。</div>
  </section>
</template>

<style scoped>
.booking-confirmation {
  margin-bottom: 18px;
}
.booking-confirmation .success-line strong {
  font-size: clamp(23px, 2.5vw, 28px);
}
.booking-confirmation .confirmation-summary {
  font-size: clamp(17px, 1.8vw, 21px);
  line-height: 1.5;
}
.booking-confirmation .inline-actions a {
  font-size: 15px;
}
.booking-reminder {
  width: min(440px, calc(100% - 32px));
}
.booking-reminder h2 {
  margin: 0;
  font-size: 22px;
}
</style>
