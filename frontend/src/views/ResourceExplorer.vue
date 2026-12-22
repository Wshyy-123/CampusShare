<script setup lang="ts">
import { computed, nextTick, ref, watch } from "vue";
import { useRoute, useRouter, RouterLink } from "vue-router";
import BookingTimeline from "../components/BookingTimeline.vue";
import AppIcon from "../components/common/AppIcon.vue";
import PlaceCodeDialog from "../components/PlaceCodeDialog.vue";
import SpaceScene from "../components/visual/SpaceScene.vue";
import {
  kindLabels,
  localDate,
  formatHour,
} from "../utils/presentation";
import { useFavorites } from "../composables/useFavorites";
import { useCampus } from "../composables/useCampus";

import { useCurrentTime } from "../composables/useCurrentTime";
import { hasStarted, isBookingDay } from "../utils/bookingTime";
import { authState } from "../stores/auth";
import type { Space, SpaceKind } from "../types/campus";

import LibrarySpaces from "../components/LibrarySpaces.vue";
import LibrarySeatMap from "../components/LibrarySeatMap.vue";

const router = useRouter();
const { ids: favorites, toggle: favorite, pending: saving } = useFavorites();
const route = useRoute();
const {
  state,
  isDemo,
  slots: campusSlots,
  blocks,
  seatClosingText,
  freeMinutes,
  reserve,
  isPeriodAvailable,
  loadAvailability,
} = useCampus();
const now = useCurrentTime();
const tomorrow = computed(() => localDate(new Date(now.value + 86_400_000)));
const today = computed(() => localDate(new Date(now.value)));

function slots(resourceId: string, day: string) {
  return campusSlots(resourceId, day).map((slot) =>
    !isBookingDay(day, now.value)
      ? { ...slot, available: false, reason: "仅可预约今天或明天" }
      : hasStarted(day, slot.start, now.value)
        ? { ...slot, available: false, reason: "已过期" }
        : slot,
  );
}
const spaces = computed(() => state.resources);
const submitting = ref(false);
const selectedKind = ref<SpaceKind>("LIBRARY_SEAT");
const keyword = ref("");
const date = ref(localDate());
watch(today, (value) => {
  date.value = value;
});
const onlyAvailable = ref(false);
const buildingFilter = ref("");
const areaFilter = ref("");
const sportFilter = ref("");
const isAdmin = computed(() => authState.user?.role === "RESOURCE_ADMIN");
const sportLabels: Record<string, string> = {
  BADMINTON: "羽毛球",
  TABLE_TENNIS: "乒乓球",
  TENNIS: "网球",
};
function unique(values: (string | undefined)[]) {
  return [...new Set(values.filter((value): value is string => !!value))].sort(
    (a, b) => a.localeCompare(b, "zh-Hans-CN"),
  );
}
const categorySpaces = computed(() =>
  spaces.value.filter(space => space.kind === selectedKind.value),
);
const buildingOptions = computed(() =>
  selectedKind.value === "CLASSROOM"
    ? unique(categorySpaces.value.map((space) => space.building))
    : [],
);
const areaOptions = computed(() =>
  selectedKind.value === "CLASSROOM"
    ? unique(categorySpaces.value.map((space) => space.area))
    : [],
);
const sportOptions = computed(() =>
  selectedKind.value === "SPORTS"
    ? unique(
        categorySpaces.value
          .map((space) => space.resourceType)
          .filter((type): type is string => !!type && !!sportLabels[type]),
      )
    : [],
);
const hasSubFilters = computed(
  () =>
    !!buildingFilter.value ||
    !!areaFilter.value ||
    !!sportFilter.value,
);
function clearSubFilters() {
  buildingFilter.value = "";
  areaFilter.value = "";
  sportFilter.value = "";
}
const multi=computed(()=>selectedKind.value==="DISCUSSION_ROOM");
const library=computed(()=>multi.value || selectedKind.value==="LIBRARY_SEAT");
const showSeatMap = computed(() => selectedKind.value === "LIBRARY_SEAT");
watch(selectedKind, () => {
  clearSubFilters();
  keyword.value = "";
  onlyAvailable.value = false;
});
const initialSeat = computed(() =>
  typeof route.query.seat === "string" ? route.query.seat : undefined,
);
watch(() => [route.query.kind, initialSeat.value] as const, ([kind, seat]) => {
  selectedKind.value = !seat && (kind === "CLASSROOM" || kind === "SPORTS" || kind === "DISCUSSION_ROOM")
    ? kind : "LIBRARY_SEAT";
}, { immediate: true });

function selectCategory(kind: SpaceKind) {
  if (selectedKind.value === kind) return;
  void router.replace({ path: "/resources", query: kind === "LIBRARY_SEAT" ? {} : {kind} });
}
const selectedSpace = ref<Space | null>(null);
const chosenHour = ref<number | null>(null);
const selectedSeatRange = ref<{ date: string; start: number; end: number } | null>(null);
const detailLoading = ref(false);
const detailError = ref("");
const reservationError = ref("");
const applicationReason = ref("");
const needsApplicationReason = computed(() => selectedSpace.value?.kind === "CLASSROOM");
const applicationReasonLength = computed(() => Array.from(applicationReason.value.trim()).length);
const validApplicationReason = computed(() => !needsApplicationReason.value ||
  (applicationReasonLength.value > 0 && applicationReasonLength.value <= 100));
const reservationFeedback = ref<HTMLDialogElement | null>(null);
let detailRequest = 0;
const placeCode = ref<InstanceType<typeof PlaceCodeDialog> | null>(null);
const detailDialog = ref<HTMLDialogElement | null>(null);
const categories: { id: SpaceKind; label: string; icon: string }[] = [
  { id: "LIBRARY_SEAT", label: "图书馆", icon: "book" },
  { id: "CLASSROOM", label: "教室", icon: "classroom" },
  { id: "SPORTS", label: "体育场所", icon: "sport" },
];
const availableCount = computed(
  () =>
    filtered.value.filter((space) =>
      slots(space.id, date.value).some((s) => s.available),
    ).length,
);
const filtered = computed(() => {
  const matched = categorySpaces.value.filter(
    (space) =>
      `${space.name} ${space.location} ${space.area ?? ""} ${space.tags.join(" ")}`
        .toLowerCase()
        .includes(keyword.value.trim().toLowerCase()) &&
      (!onlyAvailable.value || slots(space.id, date.value).some((s) => s.available)) &&
      (!buildingFilter.value || space.building === buildingFilter.value) &&
      (!areaFilter.value || space.area === areaFilter.value) &&
      (!sportFilter.value || space.resourceType === sportFilter.value),
  );
  if (
    selectedKind.value === "CLASSROOM" ||
    selectedKind.value === "LIBRARY_SEAT"
  ) {
    return [...matched].sort(
      (a, b) =>
        (a.floor ?? 9999) - (b.floor ?? 9999) ||
        a.name.localeCompare(b.name, "zh-Hans-CN"),
    );
  }
  return matched;
});
const selectedSlots = computed(() =>
  selectedSpace.value ? slots(selectedSpace.value.id, date.value) : [],
);
const chosenSlotAvailable = computed(() =>
  selectedSeatRange.value && selectedSpace.value
    ? now.value < Date.parse(selectedSeatRange.value.date+"T00:00:00+08:00")+86400000
      && isPeriodAvailable(selectedSpace.value.id, selectedSeatRange.value.date, selectedSeatRange.value.start, selectedSeatRange.value.end)
    : selectedSlots.value.some(
    (slot) => slot.start === chosenHour.value && slot.available,
  ),
);
const quickSlots = computed(() => selectedSlots.value.filter(slot => slot.available));
const detailBlocks = computed(() =>
  selectedSpace.value ? blocks(selectedSpace.value.id, date.value) : [],
);
const timelineAvailability = computed(() =>
  selectedSpace.value && !isDemo
    ? freeMinutes(selectedSpace.value.id, date.value).map(({from, to}) => ({start: from / 60, end: to / 60}))
    : availableRanges.value,
);
const quickSelection = computed(() =>
  chosenHour.value !== null && chosenSlotAvailable.value
    ? { start: chosenHour.value, end: chosenHour.value + 1 }
    : null,
);
const availableRanges = computed(() => {
  const ranges: { start: number; end: number }[] = [];
  for (const slot of selectedSlots.value.filter((s) => s.available)) {
    const last = ranges.at(-1);
    if (last?.end === slot.start) last.end = slot.end;
    else ranges.push({ start: slot.start, end: slot.end });
  }
  return ranges;
});
watch([date, () => state.resources], async () => {
  chosenHour.value = null;
  if (selectedSeatRange.value) detailDialog.value?.close();
  selectedSeatRange.value = null;
  await Promise.all(
    state.resources.map((space) => loadAvailability(space.id, date.value)),
  );
});
async function loadDetail() {
  if (!selectedSpace.value) return;
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = "";
  const ok = await loadAvailability(selectedSpace.value.id, selectedSeatRange.value?.date ?? date.value);
  if (request !== detailRequest) return;
  if (!ok) detailError.value = "场地时段加载失败，请重试。";
  detailLoading.value = false;
}
function openDetail(space: Space, range?: { date: string; start: number; end: number }) {
  reservationError.value = "";
  applicationReason.value = "";
  selectedSpace.value = space;
  selectedSeatRange.value = range ?? null;
  chosenHour.value = null;
  detailDialog.value?.showModal();
  void loadDetail();
}
async function makeReservation() {
  if (submitting.value || isAdmin.value || !selectedSpace.value || !chosenSlotAvailable.value || detailLoading.value || detailError.value)
    return;
  if (selectedSpace.value.kind === "CLASSROOM" && !validApplicationReason.value) {
    reservationError.value = applicationReasonLength.value
      ? "申请理由最多 100 字。"
      : "教室预约需要填写申请理由。";
    return;
  }
  submitting.value = true;
  reservationError.value = "";
  const request = detailRequest;
  let failureMessage = "";
  try {
    const selection = selectedSeatRange.value;
    const completed = await reserve(selectedSpace.value.id, selection?.date ?? date.value,
      selection?.start ?? chosenHour.value!, selection?.end, (message) => {
        failureMessage = message;
      }, selectedSpace.value.kind === "CLASSROOM" ? applicationReason.value.trim() : undefined);
    if (completed) {
      detailDialog.value?.close();
      await router.push("/bookings");
    } else if (request === detailRequest && detailDialog.value?.open) {
      reservationError.value = failureMessage || "预约提交未完成，请重试。";
      await nextTick();
      const feedback = reservationFeedback.value;
      if (detailDialog.value?.open && feedback && !feedback.open) feedback.showModal();
    }
  } finally {
    submitting.value = false;
  }
}
function freeLabel(space: Space) {
  if (space.disabled) return "维护中";
  const free = slots(space.id, date.value).filter((s) => s.available).length;
  return free ? `${free} 个可约时段` : "当日暂无可约时段";
}
</script>

<template>
  <section class="explore-section">
    <div class="section-heading">
      <h1 class="space-heading">选择空间</h1>
      <span v-if="showSeatMap" class="map-date">
        <AppIcon name="clock" :size="16" />每日 07:00 开放
      </span>
      <label v-else-if="!multi" class="date-filter"
        ><span class="sr-only"
          >查看日期</span
        ><input
          v-model="date"
          type="date"
          :min="today"
          :max="tomorrow"
          aria-label="查看日期"
      /></label>
    </div>
    <div class="explore-toolbar">
      <div class="category-tabs" aria-label="资源分类">
        <button
          v-for="category in categories"
          :key="category.id"
          :class="{ active: category.id==='LIBRARY_SEAT' ? library : selectedKind === category.id }"
          :aria-pressed="category.id==='LIBRARY_SEAT' ? library : selectedKind === category.id"
          @click="selectCategory(category.id)"
        >
          <AppIcon :name="category.icon" :size="16" />{{ category.label
          }}<span>{{
            spaces.filter(s=>s.kind===category.id || (category.id==="LIBRARY_SEAT" && s.kind==="DISCUSSION_ROOM")).length
          }}</span>
        </button>
      </div>
      <label class="search-field"
        ><AppIcon name="search" :size="18" /><span class="sr-only"
          >搜索场地</span
        ><input
          v-model="keyword"
          type="search"
          :placeholder="showSeatMap ? '搜索座号或阅览区' : '搜索名称或地点'"
          aria-label="搜索场地"
      /></label>
    </div>
    <div v-if="library" class="simple-tabs" aria-label="图书馆预约分类">
      <button :class="{active:showSeatMap}" :aria-pressed="showSeatMap" @click="selectCategory('LIBRARY_SEAT')">座位预约</button>
      <button :class="{active:multi}" :aria-pressed="multi" @click="selectCategory('DISCUSSION_ROOM')">多元空间预约</button>
    </div>
    <div v-if="!library" class="result-meta">
      <span
        >共找到 <strong>{{ filtered.length }}</strong> 项资源
        <span v-if="filtered.length && !onlyAvailable">，{{ availableCount }} 处有空闲</span></span
      ><label class="available-filter"
        ><input v-model="onlyAvailable" type="checkbox" />只看有空闲</label
      >
    </div>
    <div
      v-if="
        buildingOptions.length ||
        areaOptions.length ||
        sportOptions.length ||
        hasSubFilters
      "
      class="sub-filters panel"
    >
      <label v-if="buildingOptions.length"
        >教学楼<select v-model="buildingFilter" class="input">
          <option value="">全部教学楼</option>
          <option v-for="item in buildingOptions" :key="item" :value="item">
            {{ item }}
          </option>
        </select></label
      >
      <label v-if="areaOptions.length"
        >区域<select v-model="areaFilter" class="input">
          <option value="">全部区域</option>
          <option v-for="item in areaOptions" :key="item" :value="item">
            {{ item }}
          </option>
        </select></label
      >
      <label v-if="sportOptions.length"
        >运动类型<select v-model="sportFilter" class="input">
          <option value="">全部类型</option>
          <option v-for="item in sportOptions" :key="item" :value="item">
            {{ sportLabels[item] ?? item }}
          </option>
        </select></label
      >
      <button class="button secondary" @click="clearSubFilters">
        清除细筛
      </button>
    </div>
    <div
      v-if="state.loading"
      class="resource-grid skeleton-grid"
      role="status"
      aria-label="正在加载场地"
    >
      <div v-for="n in 4" :key="n" class="resource-skeleton">
        <div />
        <span /><span />
      </div>
    </div>

    <LibrarySpaces v-else-if="multi" :rooms="categorySpaces" :keyword="keyword" :admin="isAdmin" />
    <LibrarySeatMap
      v-else-if="showSeatMap"
      :seats="categorySpaces"
      :date="date"
      :keyword="keyword"
      :initial-seat="initialSeat"
      :admin="isAdmin"
      v-model:only-available="onlyAvailable"
      @clear-search="keyword = ''"
      @review="openDetail"
    />

    <div v-else-if="filtered.length" class="resource-grid">
      <article
        v-for="space in filtered"
        :key="space.id"
        class="resource-card"
        :class="{ 'disabled-card': space.disabled }"
      >
        <button
          class="scene-button"
          :aria-label="`查看${space.name}详情`"
          @click="openDetail(space)"
        >
          <SpaceScene
            :kind="space.kind"
            :variant="space.variant"
            :code="space.code"
            :area="space.area"
            :resource-type="space.resourceType"
          /><span class="scene-category"
            ><AppIcon
              :name="
                space.kind === 'LIBRARY_SEAT' ||
                space.kind === 'DISCUSSION_ROOM'
                  ? 'book'
                  : space.kind === 'CLASSROOM'
                    ? 'classroom'
                    : 'sport'
              "
              :size="13"
            />{{ kindLabels[space.kind] }}</span
          ><span class="scene-code">{{ space.code }}</span>
        </button>
        <div class="resource-body">
          <div class="resource-title">
            <h3>
              <button @click="openDetail(space)">{{ space.name }}</button>
            </h3>
            <span class="status-dot" :class="{ amber: space.disabled }" />
          </div>
          <p class="resource-location">
            <AppIcon name="location" :size="14" />{{ space.location
            }}<span class="unit-label">编号 {{ space.code }}</span>
          </p>
          <div class="resource-tags">
            <span v-for="tag in space.tags" :key="tag">{{ tag }}</span>
          </div>
          <div class="resource-bottom">
            <span :class="space.disabled ? 'text-amber' : 'text-mint'"
              ><AppIcon
                :name="space.disabled ? 'wrench' : 'clock'"
                :size="14"
              />{{ freeLabel(space) }}</span>
            <div class="resource-card-actions">
              <button
                v-if="!isDemo && !isAdmin"
                type="button"
                class="resource-favorite"
                :aria-label="`收藏 ${space.name}`"
                :aria-pressed="favorites.includes(space.id)"
                :disabled="saving"
                @click="favorite(space.id)"
              >
                <AppIcon name="star" :size="15" :filled="favorites.includes(space.id)" />
                {{ favorites.includes(space.id) ? "已收藏" : "收藏" }}
              </button>
              <button type="button" @click="openDetail(space)">
                查看时段<AppIcon name="arrow" :size="16" />
              </button>
            </div>
          </div>
        </div>
      </article>
    </div>
    <div v-else class="empty-state">
      <AppIcon name="search" :size="32" />
      <h3>还没有找到合适的空间</h3>
      <p>换个关键词，或试试其他分类。</p>
      <button
        class="button secondary"
        @click="
          keyword = '';
          clearSubFilters();
          onlyAvailable = false;
        "
      >
        清除筛选
      </button>
    </div>
  </section>
  <dialog
    ref="detailDialog"
    class="modal detail-modal"
    aria-labelledby="detail-title"
    @click="
      (event) => {
        if (event.target === detailDialog) detailDialog?.close();
      }
    "
  >
    <div v-if="selectedSpace" class="modal-heading space-detail-heading">
      <div class="space-detail-title">
        <h2 id="detail-title">{{ selectedSpace.name }}</h2>
        <p v-if="selectedSpace.location || selectedSpace.code" class="muted">
          {{ [selectedSpace.location, selectedSpace.code].filter(Boolean).join(" · ") }}
        </p>
      </div>
      <div class="space-detail-tools">
        <button v-if="!isDemo && !isAdmin" type="button" class="button secondary"
          :disabled="saving" :aria-pressed="favorites.includes(selectedSpace.id)" aria-label="收藏场地"
          @click="favorite(selectedSpace.id)">
          <AppIcon name="star" :size="16" :filled="favorites.includes(selectedSpace.id)" />
          {{ favorites.includes(selectedSpace.id) ? "已收藏" : "收藏" }}
        </button>
        <button type="button" class="icon-button" aria-label="关闭详情" @click="detailDialog?.close()">
          <AppIcon name="close" />
        </button>
      </div>
    </div>
    <p v-if="detailLoading" class="empty-state" role="status">正在读取场地时段…</p>
    <div v-else-if="detailError" class="empty-state" role="alert">
      <p>{{ detailError }}</p>
      <button class="button secondary" @click="loadDetail">重新加载</button>
    </div>
    <template v-else-if="selectedSpace">
      <template v-if="selectedSeatRange">
        <div class="inline-note seat-confirm">
          <strong>{{ selectedSpace.area || selectedSpace.location }} · {{ selectedSpace.code }}</strong>
          <span>{{ selectedSeatRange.date }}　按日预约 · {{ seatClosingText(selectedSpace.id, selectedSeatRange.date) }}</span>
        </div>
        <p>{{ selectedSeatRange.date===today ? "馆内自动签到，馆外请在 08:00 前或预约成功后 30 分钟内入馆，以较晚者为准。" : "明天 08:00 前刷卡入馆，今天的入馆记录不计入明天。" }}签到截止前未签到可取消，闭馆后不再保留。</p>
        <p v-if="!chosenSlotAvailable" class="error-message" role="alert">
          该时段已过期或座位已不可约，请返回座位图重新选择。
        </p>
      </template>
      <template v-else>
        <section class="space-detail-section" aria-labelledby="space-detail-timeline">
          <div class="space-detail-row">
            <h3 id="space-detail-timeline">{{ date === today ? "今日时段" : "明日时段" }}</h3>
            <time class="muted" :datetime="date">{{ date }}</time>
          </div>
          <BookingTimeline :date="date" :now="now" :available="timelineAvailability"
            :blocks="detailBlocks" :selected="quickSelection" :disabled="selectedSpace.disabled" />
        </section>

        <div v-if="isAdmin && !isDemo && (selectedSpace.kind === 'SPORTS' || selectedSpace.kind === 'CLASSROOM')"
          class="space-detail-admin-action">
          <button type="button" class="button secondary"
            @click="detailDialog?.close(); placeCode?.open(selectedSpace.id, selectedSpace.name, selectedSpace.location)">
            <AppIcon name="qr" :size="17" />生成现场签到码
          </button>
        </div>

        <section v-if="!isAdmin" class="space-detail-section space-detail-quick" aria-labelledby="space-detail-quick">
          <div class="space-detail-row">
            <h3 id="space-detail-quick">快捷预约 <small class="muted">1 小时</small></h3>
            <RouterLink v-if="!isDemo && !selectedSpace.disabled" class="button secondary"
              :to="`/resources/${selectedSpace.id}/reserve?date=${date}`" @click="detailDialog?.close()">
              自选时段 <AppIcon name="arrow" :size="16" />
            </RouterLink>
          </div>
          <p v-if="selectedSpace.kind === 'SPORTS'" class="muted">单次最多 90 分钟，同场地预约间隔至少 10 分钟。</p>
          <label v-if="needsApplicationReason" class="application-reason">
            教室申请理由 <span class="muted">必填，最多 100 字</span>
            <textarea v-model="applicationReason" rows="3" maxlength="200" required
              :disabled="submitting" placeholder="说明预约教室的用途" />
            <small class="muted">{{ Array.from(applicationReason).length }} / 100</small>
          </label>
          <div v-if="quickSlots.length" class="slot-grid">
            <button v-for="slot in quickSlots" :key="slot.start" type="button"
              :disabled="submitting" :aria-pressed="quickSelection?.start === slot.start"
              :class="{ chosen: quickSelection?.start === slot.start }" @click="chosenHour = slot.start">
              <strong>{{ formatHour(slot.start) }}—{{ formatHour(slot.end) }}</strong>
            </button>
          </div>
          <p v-else class="muted">所选日期暂无可约的整点时段。</p>
        </section>
      </template>
      <div v-if="!isAdmin" class="modal-actions">
        <button
          class="button primary"
          :disabled="!chosenSlotAvailable || submitting || !state.ready || !validApplicationReason"
          @click="makeReservation"
        >
          {{ submitting ? "提交中…" : isDemo ? "模拟预约" : selectedSpace.kind === "CLASSROOM" ? "提交审批" : "提交预约" }}
          <AppIcon name="arrow" :size="16" />
        </button>
      </div>
    </template>
  </dialog>
  <dialog ref="reservationFeedback" class="modal reservation-feedback" role="alertdialog"
    aria-labelledby="reservation-feedback-title" aria-describedby="reservation-feedback-message"
    @close="reservationError = ''"
  >
    <h2 id="reservation-feedback-title">预约提交提示</h2>
    <p id="reservation-feedback-message">{{ reservationError }}</p>
    <div class="modal-actions">
      <button type="button" class="button primary" autofocus @click="reservationFeedback?.close()">
        知道了
      </button>
    </div>
  </dialog>
  <PlaceCodeDialog v-if="isAdmin && !isDemo" ref="placeCode" />
</template>

<style scoped>
.reservation-feedback {
  width: min(440px, calc(100% - 32px));
}
.reservation-feedback h2 {
  margin: 0;
  font-size: 22px;
}
.reservation-feedback p {
  margin: 12px 0;
  overflow-wrap: anywhere;
}
.space-detail-heading h2 {
  margin: 0;
  overflow-wrap: anywhere;
}
.space-detail-title {
  flex: 1;
  min-width: 0;
}
.space-detail-title p {
  margin: 5px 0 0;
  overflow-wrap: anywhere;
}
.space-detail-tools {
  display: flex;
  align-items: center;
  gap: 8px;
}
.space-detail-section {
  display: grid;
  gap: 10px;
}
.space-detail-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 8px 16px;
}
.space-detail-row h3,
.space-detail-section > p {
  margin: 0;
}
.space-detail-row small {
  margin-inline-start: 6px;
  font-weight: normal;
}
.space-detail-quick,
.space-detail-admin-action {
  margin-top: 20px;
}
.space-detail-quick .slot-grid {
  margin: 0;
}
.space-detail-quick .slot-grid button {
  min-height: 44px;
  padding: 8px;
}
.application-reason {
  display: grid;
  gap: 6px;
  color: var(--text);
}
.application-reason textarea {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface-raised);
  color: inherit;
  font: inherit;
  resize: vertical;
}
@media (max-width: 520px) {
  .space-detail-heading {
    flex-wrap: wrap;
  }
  .space-detail-title {
    flex-basis: 100%;
  }
  .space-detail-tools {
    margin-inline-start: auto;
  }
}
.resource-bottom, .resource-card-actions {
  flex-wrap: wrap;
}
.resource-card-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-inline-start: auto;
}
.resource-card-actions button {
  color: var(--text);
  white-space: nowrap;
}
.resource-card-actions button:hover,
.resource-card-actions .resource-favorite[aria-pressed="true"] {
  color: var(--accent);
}
.space-heading { margin: 0; font-size: clamp(22px, 2.4vw, 28px); line-height: 1.3; font-weight: 600; }

.sub-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem;
  align-items: end;
  padding: 0.9rem 1rem;
  margin-bottom: 1rem;
}
.sub-filters label {
  display: grid;
  gap: 0.3rem;
  font-size: 0.78rem;
  color: var(--muted, #667085);
}
.sub-filters .input {
  min-width: 9rem;
}
.unit-label {
  margin-left: 0.6rem;
  color: var(--muted, #667085);
  font-size: 0.78rem;
}
.seat-confirm {
  display: grid;
  gap: 6px;
  font-size: 15px;
  color: var(--text);
}
.seat-confirm strong { color: var(--accent); }
.map-date { display: inline-flex; align-items: center; gap: 7px; font-size: 13px; color: var(--muted); }
@media (max-width: 600px) {
  .category-tabs { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); }
  .category-tabs > button { padding-inline: 2px; justify-content: center; }
  .category-tabs > button > svg { display: none; }
}
</style>
