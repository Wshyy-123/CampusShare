<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRouter, RouterLink } from "vue-router";
import AppIcon from "../components/common/AppIcon.vue";
import PlaceCodeDialog from "../components/PlaceCodeDialog.vue";
import SpaceScene from "../components/visual/SpaceScene.vue";
import {
  kindLabels,
  localDate,
  formatHour,
  rules,
  formatDateTime,
} from "../utils/presentation";
import { useCampus } from "../composables/useCampus";
import { timeToHour, validBookingRange } from "../utils/bookingRange";
import { useCurrentTime } from "../composables/useCurrentTime";
import { hasStarted, isBookingDay } from "../utils/bookingTime";
import { authState } from "../stores/auth";
import type { Space, SpaceKind } from "../types/campus";

const router = useRouter();
const {
  state,
  isDemo,
  slots: campusSlots,
  blocks,
  reserve,
  isPeriodAvailable,
  loadAvailability,
} = useCampus();
const now = useCurrentTime();
const today = computed(() => localDate(new Date(now.value)));

const targetStartTime = ref("09:00");
const targetEndTime = ref("10:00");
const seatStart = computed(() => timeToHour(targetStartTime.value));
const seatEnd = computed(() => timeToHour(targetEndTime.value));
const seatRangeIssue = computed(() => {
  if (!Number.isFinite(seatStart.value) || !Number.isFinite(seatEnd.value) || seatStart.value >= seatEnd.value)
    return "请选择有效的开始和结束时间，结束时间必须晚于开始时间。";
  return validBookingRange(date.value, seatStart.value, seatEnd.value, now.value)
    ? "" : "请选择今天尚未开始的时段。";
});

function isSeatAvailable(seatId: string) {
  return !seatRangeIssue.value && isPeriodAvailable(seatId, date.value, seatStart.value, seatEnd.value);
}

function slots(resourceId: string, day: string) {
  return campusSlots(resourceId, day).map((slot) =>
    !isBookingDay(day, now.value)
      ? { ...slot, available: false, reason: "仅限当天预约" }
      : hasStarted(day, slot.start, now.value)
        ? { ...slot, available: false, reason: "已过期" }
        : slot,
  );
}
const spaces = computed(() => state.resources);
const submitting = ref(false);
const selectedKind = ref<SpaceKind | "ALL">("ALL");
const keyword = ref("");
const date = ref(localDate());
watch(today, (value) => {
  date.value = value;
});
const onlyAvailable = ref(false);
const buildingFilter = ref("");
const areaFilter = ref("");
const floorFilter = ref("");
const sportFilter = ref("");
const viewMode = ref<"list" | "seatmap">("list");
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
  spaces.value.filter(
    (space) =>
      selectedKind.value === "ALL" ||
      space.kind === selectedKind.value ||
      (selectedKind.value === "LIBRARY_SEAT" &&
        space.kind === "DISCUSSION_ROOM"),
  ),
);
const buildingOptions = computed(() =>
  selectedKind.value === "CLASSROOM"
    ? unique(categorySpaces.value.map((space) => space.building))
    : [],
);
const areaOptions = computed(() =>
  selectedKind.value === "CLASSROOM" ||
  selectedKind.value === "LIBRARY_SEAT"
    ? unique(categorySpaces.value.map((space) => space.area))
    : [],
);
const floorOptions = computed(() =>
  selectedKind.value === "LIBRARY_SEAT"
    ? [...new Set(categorySpaces.value.map((space) => space.floor))]
        .filter((floor): floor is number => typeof floor === "number")
        .sort((a, b) => a - b)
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
    !!floorFilter.value ||
    !!sportFilter.value,
);
function clearSubFilters() {
  buildingFilter.value = "";
  areaFilter.value = "";
  floorFilter.value = "";
  sportFilter.value = "";
}
watch(selectedKind, () => {
  clearSubFilters();
  viewMode.value = "list";
});
const showSeatMap = computed(
  () => selectedKind.value === "LIBRARY_SEAT" && viewMode.value === "seatmap",
);
const seatMapGroups = computed(() => {
  const groups = new Map<string, Space[]>();
  for (const seat of filtered.value) {
    if (seat.kind !== "LIBRARY_SEAT") continue;
    const label = `${seat.floor ?? "未标注"} 层 · ${seat.area ?? "未分区"}`;
    const current = groups.get(label) ?? [];
    current.push(seat);
    groups.set(label, current);
  }
  return [...groups.entries()].map(([label, seats]) => ({ label, seats }));
});
const selectedSpace = ref<Space | null>(null);
const chosenHour = ref<number | null>(null);
const selectedSeatRange = ref<{ date: string; start: number; end: number } | null>(null);
const detailLoading = ref(false);
const detailError = ref("");
let detailRequest = 0;
const placeCode = ref<InstanceType<typeof PlaceCodeDialog> | null>(null);
const detailDialog = ref<HTMLDialogElement | null>(null);
const grid = ref<HTMLElement | null>(null);
const categories: { id: SpaceKind | "ALL"; label: string; icon: string }[] = [
  { id: "ALL", label: "全部空间", icon: "grid" },
  { id: "LIBRARY_SEAT", label: "图书馆", icon: "book" },
  { id: "CLASSROOM", label: "教室", icon: "classroom" },
  { id: "SPORTS", label: "体育场所", icon: "sport" },
];
const pendingBooking = computed(
  () =>
    state.bookings
      .filter(
        (b) =>
          ["RESERVED", "CHECKED_IN"].includes(b.state) &&
          (!b.endTime || Date.parse(b.endTime) > Date.now()),
      )
      .sort((a, b) => (a.startTime ?? "").localeCompare(b.startTime ?? ""))[0],
);
const pendingSpace = computed(() =>
  spaces.value.find((s) => s.id === pendingBooking.value?.resourceId),
);
const overviewDate = computed(() => {
  if (
    !/^\d{4}-\d{2}-\d{2}$/.test(date.value) ||
    !Number.isFinite(Date.parse(date.value))
  )
    return "请选择日期";
  return new Intl.DateTimeFormat("zh-CN", {
    month: "long",
    day: "numeric",
    weekday: "long",
    timeZone: "Asia/Shanghai",
  }).format(new Date(`${date.value}T12:00:00+08:00`));
});
const availableCount = computed(
  () =>
    spaces.value.filter((space) =>
      slots(space.id, date.value).some((s) => s.available),
    ).length,
);
const filtered = computed(() => {
  const matched = spaces.value.filter(
    (space) =>
      (selectedKind.value === "ALL" ||
        space.kind === selectedKind.value ||
        (selectedKind.value === "LIBRARY_SEAT" &&
          space.kind === "DISCUSSION_ROOM")) &&
      `${space.name} ${space.location} ${space.tags.join(" ")}`
        .toLowerCase()
        .includes(keyword.value.trim().toLowerCase()) &&
      (!onlyAvailable.value ||
        (showSeatMap.value ? isSeatAvailable(space.id) : slots(space.id, date.value).some((s) => s.available))) &&
      (!buildingFilter.value || space.building === buildingFilter.value) &&
      (!areaFilter.value || space.area === areaFilter.value) &&
      (!floorFilter.value || String(space.floor) === floorFilter.value) &&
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
    ? validBookingRange(selectedSeatRange.value.date, selectedSeatRange.value.start, selectedSeatRange.value.end, now.value)
      && isPeriodAvailable(selectedSpace.value.id, selectedSeatRange.value.date, selectedSeatRange.value.start, selectedSeatRange.value.end)
    : selectedSlots.value.some(
    (slot) => slot.start === chosenHour.value && slot.available,
  ),
);
const detailBlocks = computed(() =>
  selectedSpace.value ? blocks(selectedSpace.value.id, date.value) : [],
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
  selectedSeatRange.value = null;
  await Promise.all(
    state.resources.map((space) => loadAvailability(space.id, date.value)),
  );
});
function scrollToSpaces() {
  grid.value?.scrollIntoView({
    behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches
      ? "auto"
      : "smooth",
    block: "start",
  });
}
async function loadDetail() {
  if (!selectedSpace.value) return;
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = "";
  const ok = await loadAvailability(selectedSpace.value.id, date.value);
  if (request !== detailRequest) return;
  if (!ok) detailError.value = "场地时段加载失败，请重试。";
  detailLoading.value = false;
}
function openDetail(space: Space, fromSeatMap = false) {
  selectedSpace.value = space;
  selectedSeatRange.value = fromSeatMap ? { date: date.value, start: seatStart.value, end: seatEnd.value } : null;
  chosenHour.value = null;
  detailDialog.value?.showModal();
  void loadDetail();
}
async function makeReservation() {
  if (isAdmin.value || !selectedSpace.value || !chosenSlotAvailable.value || detailLoading.value || detailError.value)
    return;
  submitting.value = true;
  try {
    const selection = selectedSeatRange.value;
    if (await reserve(selectedSpace.value.id, selection?.date ?? date.value,
      selection?.start ?? chosenHour.value!, selection?.end)) {
      detailDialog.value?.close();
      await router.push("/bookings");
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
  <section class="discovery-hero" aria-label="校园空间预约">
    <div class="discovery-copy">
      <span class="eyebrow"
        ><span class="tiny-line" /> CAMPUS SPACES / 校园空间</span
      >
      <h1>
        <span class="hero-title-main">发现校园空间</span
        ><span class="hero-title-sub">按你的节奏，安排下一站。</span>
      </h1>
      <p>
        安静自习、一起讨论，或是去运动。<br
          class="desktop-break"
        />给接下来的时间，找个合适的地方。
      </p>
      <div class="hero-actions">
        <button class="button primary" @click="scrollToSpaces()">
          浏览可约空间 <AppIcon name="arrow" :size="17" /></button
        ><RouterLink class="text-link" to="/bookings"
          >我的预约 <AppIcon name="chevron" :size="14"
        /></RouterLink>
      </div>
    </div>
    <aside class="reservation-preview" aria-label="预约提醒">
      <div class="preview-heading">
        <span>我的校园日程</span><AppIcon name="calendar" :size="20" />
      </div>
      <template v-if="pendingBooking">
        <span class="preview-kicker">{{
          pendingBooking.state === "CHECKED_IN" ? "正在使用" : "记得按时到场"
        }}</span>
        <h2>{{ pendingSpace?.name ?? "你有一项待办预约" }}</h2>
        <p>
          {{
            pendingBooking.startTime
              ? formatDateTime(pendingBooking.startTime)
              : pendingBooking.date
          }}<template v-if="pendingBooking.endTime">
            至 {{ formatDateTime(pendingBooking.endTime).slice(-5) }}</template
          >
        </p>
        <RouterLink
          :to="isDemo ? '/bookings' : `/bookings/${pendingBooking.id}`"
          class="preview-link"
          >查看预约 <AppIcon name="arrow" :size="18"
        /></RouterLink>
      </template>
      <template v-else>
        <span class="preview-kicker">给自己留一段好时间</span>
        <h2>下一段校园时光，<br />由你安排。</h2>
        <p>选择一个空间，开始今天的计划。</p>
        <button class="preview-link" @click="scrollToSpaces()">
          寻找空间 <AppIcon name="arrow" :size="18" />
        </button>
      </template>
      <span class="preview-number" aria-hidden="true">C.</span>
    </aside>
  </section>
  <div class="workspace-facts" aria-label="资源概况">
    <span
      ><strong>{{ spaces.length.toString().padStart(2, "0") }}</strong>
      处校园空间</span
    ><span
      ><span class="fact-dot" /><strong>{{
        availableCount.toString().padStart(2, "0")
      }}</strong>
      处当日有空闲</span
    ><span class="facts-date"
      ><AppIcon name="calendar" :size="15" />{{ overviewDate }}</span
    >
  </div>
  <section ref="grid" class="explore-section">
    <div class="section-heading">
      <div>
        <span class="eyebrow">EXPLORE / 选择空间</span>
        <h2>选一个空间，开始你的计划</h2>
      </div>
      <label class="date-filter"
        ><AppIcon name="calendar" :size="17" /><span class="sr-only"
          >查看日期</span
        ><input
          v-model="date"
          type="date"
          :min="today"
          :max="today"
          aria-label="查看日期"
      /></label>
    </div>
    <div class="explore-toolbar">
      <div class="category-tabs" aria-label="资源分类">
        <button
          v-for="category in categories"
          :key="category.id"
          :class="{ active: selectedKind === category.id }"
          :aria-pressed="selectedKind === category.id"
          @click="selectedKind = category.id"
        >
          <AppIcon :name="category.icon" :size="16" />{{ category.label
          }}<span>{{
            category.id === "ALL"
              ? spaces.length
              : spaces.filter(
                  (s) =>
                    s.kind === category.id ||
                    (category.id === "LIBRARY_SEAT" &&
                      s.kind === "DISCUSSION_ROOM"),
                ).length
          }}</span>
        </button>
      </div>
      <label class="search-field"
        ><AppIcon name="search" :size="18" /><span class="sr-only"
          >搜索场地</span
        ><input
          v-model="keyword"
          type="search"
          placeholder="搜索名称或地点"
          aria-label="搜索场地"
      /></label>
    </div>
    <div class="result-meta">
      <span
        >共找到 <strong>{{ filtered.length }}</strong> 处空间
        <span class="meta-divider">/</span>
        <span>所选日期 {{ date }}</span></span
      ><label class="available-filter"
        ><input v-model="onlyAvailable" type="checkbox" />只看有空闲</label
      >
    </div>
    <div
      v-if="
        selectedKind === 'LIBRARY_SEAT' ||
        buildingOptions.length ||
        areaOptions.length ||
        floorOptions.length ||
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
      <label v-if="floorOptions.length"
        >楼层<select v-model="floorFilter" class="input">
          <option value="">全部楼层</option>
          <option
            v-for="item in floorOptions"
            :key="item"
            :value="String(item)"
          >
            {{ item }} 层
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
      <div v-if="selectedKind === 'LIBRARY_SEAT'" class="view-switch">
        <button
          :class="{ active: viewMode === 'list' }"
          :aria-pressed="viewMode === 'list'"
          @click="viewMode = 'list'"
        >
          列表
        </button>
        <button
          :class="{ active: viewMode === 'seatmap' }"
          :aria-pressed="viewMode === 'seatmap'"
          @click="viewMode = 'seatmap'"
        >
          座位图
        </button>
      </div>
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

    <div v-else-if="showSeatMap" class="seat-map panel">

      <!-- 仿真提示与时间选择器 -->
      <div class="seat-map-toolbar">
        <div class="simulation-warning">
          <AppIcon name="info" :size="16" />
          <span>仿真示意图，非实际物理分布</span>
        </div>
        <div class="time-picker-group">
          <label>选座时段：
            <input type="time" v-model="targetStartTime" class="input" step="60" />
            <span>—</span>
            <input type="time" v-model="targetEndTime" class="input" step="60" />
          </label>
        </div>
      </div>

      <p v-if="seatRangeIssue" class="error-message" role="alert">{{ seatRangeIssue }}</p>
      <!-- 图例 Legend -->
      <div class="seat-legend">
        <span><i class="dot available"></i> 可预约</span>
        <span><i class="dot unavailable"></i> 已被占用/不可约</span>
      </div>

      <section
        v-for="group in seatMapGroups"
        :key="group.label"
        class="seat-map-group"
      >
        <h3>{{ group.label }}（{{ group.seats.length }} 座）</h3>
        <div class="seat-grid">
          <button
            v-for="seat in group.seats"
            :key="seat.id"
            class="seat-chip"
            :disabled="seat.disabled || !isSeatAvailable(seat.id) || !state.ready"
            :aria-label="`${seat.code} ${targetStartTime}至${targetEndTime} ${seat.disabled ? '维护中' : isSeatAvailable(seat.id) ? '可预约' : '不可预约'}`"
            :class="{
              'is-unavailable': seat.disabled || !isSeatAvailable(seat.id),
              'is-available': !seat.disabled && isSeatAvailable(seat.id)
            }"
            @click="openDetail(seat, true)"
          >
            <strong>{{ seat.code }}</strong>
            <span>{{ seat.name }}</span>
            <span>{{ seat.disabled ? "维护中" : isSeatAvailable(seat.id) ? "可预约" : "不可预约" }}</span>
          </button>
        </div>
      </section>
      <div v-if="!seatMapGroups.length" class="empty-state">
        <h3>当前筛选没有座位</h3>
        <p>调整楼层或区域后重试。</p>
      </div>
    </div>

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
                :name="space.disabled ? 'settings' : 'clock'"
                :size="14"
              />{{ freeLabel(space) }}</span
            ><button @click="openDetail(space)">
              查看时段<AppIcon name="arrow" :size="16" />
            </button>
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
          selectedKind = 'ALL';
          onlyAvailable = false;
        "
      >
        清除筛选
      </button>
    </div>
  </section>
  <div class="bottom-tip">
    <AppIcon name="info" :size="16" />
    <p>
      当前仅支持当天预约，请选择今天尚未开始的空闲时段。<span>
        {{
          isDemo
            ? "当前资源与占用均为演示样例。"
            : "请在使用前核对地点和签到规则。"
        }}</span
      >
    </p>
  </div>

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
    <template v-if="selectedSpace"
      ><div class="modal-heading">
        <div>
          <span class="eyebrow">{{
            isDemo ? "SPACE DETAILS · 演示场地" : "SPACE DETAILS · 场地详情"
          }}</span>
          <h2 id="detail-title">{{ selectedSpace.name }}</h2>
          <p class="muted">
            {{ selectedSpace.location }} ·
            {{
              selectedSpace.capacity
                ? `${selectedSpace.capacity} 人`
                : selectedSpace.code
            }}
            {{
              selectedSpace.kind === "LIBRARY_SEAT" ? "独立座位" : "使用空间"
            }}
          </p>
        </div>
        <button
          class="icon-button"
          aria-label="关闭详情"
          @click="detailDialog?.close()"
        >
          <AppIcon name="close" />
        </button>
      </div>
    </template>
    <p v-if="detailLoading" class="empty-state" role="status">正在读取场地时段…</p>
    <div v-else-if="detailError" class="empty-state" role="alert">
      <p>{{ detailError }}</p>
      <button class="button secondary" @click="loadDetail">重新加载</button>
    </div>
    <template v-else-if="selectedSpace">
      <div class="detail-date">
        <label for="detail-date">查看日期</label
        ><input
          id="detail-date"
          v-model="date"
          class="input"
          type="date"
          :min="today"
          :max="today"
        /><span class="muted"
          >{{
            selectedSpace.close > selectedSpace.open ? "开放" : "当日未开放"
          }}
          {{
            selectedSpace.close > selectedSpace.open
              ? formatHour(selectedSpace.open)
              : ""
          }}
          {{ selectedSpace.close > selectedSpace.open ? "—" : "" }}{{
            selectedSpace.close > selectedSpace.open
              ? formatHour(selectedSpace.close)
              : ""
          }}</span
        >
      </div>
      <div class="timeline-heading">
        <h3>当日占用一览</h3>
        <span class="muted">{{ date }}</span>
      </div>
      <div class="timeline-track" aria-label="0时至24时时段占用">
        <div
          v-for="block in detailBlocks"
          :key="`${block.style}-${block.id}`"
          class="time-segment"
          :class="block.style"
          :style="{
            left: `${(block.start / 24) * 100}%`,
            width: `${((block.end - block.start) / 24) * 100}%`,
          }"
          :title="`${block.label} ${formatHour(block.start)}—${formatHour(block.end)}`"
        >
          <span>{{ block.label }}</span>
        </div>
        <div v-if="selectedSpace.disabled" class="maintenance all-day-block">
          全天维护中
        </div>
      </div>
      <div class="timeline-ticks">
        <span v-for="hour in [0, 4, 8, 12, 16, 20, 24]" :key="hour">{{
          formatHour(hour)
        }}</span>
      </div>
      <div class="timeline-legend">
        <span><i class="legend-dot free" />空闲</span
        ><span><i class="legend-dot teaching" />教学</span
        ><span><i class="legend-dot reserved" />系统预约</span
        ><span><i class="legend-dot external" />外部占用</span
        ><span><i class="legend-dot maintenance" />停用维护</span>
      </div>
      <p v-if="availableRanges.length" class="available-ranges">
        可约区间：{{
          availableRanges
            .map((r) => `${formatHour(r.start)}—${formatHour(r.end)}`)
            .join("、")
        }}
      </p>
      <p v-else class="inline-note">该资源当天暂无可约时段。</p>
      <RouterLink
        v-if="!isDemo && !selectedSpace.disabled && !isAdmin"
        class="button secondary"
        :to="`/resources/${selectedSpace.id}/reserve`"
        @click="detailDialog?.close()"
        >自选预约时段<AppIcon name="arrow" :size="16"
      /></RouterLink>
      <button
        v-if="
          !isAdmin &&
          (selectedSpace.kind === 'SPORTS' ||
            selectedSpace.kind === 'CLASSROOM')
        "
        class="button secondary"
        :disabled="isDemo"
        @click="
          detailDialog?.close();
          placeCode?.open(
            selectedSpace.id,
            selectedSpace.name,
            selectedSpace.location,
          );
        "
      >
        查看地点二维码
      </button>
      <p v-if="isAdmin" class="inline-note">
        管理员账号仅可维护资源与课表，不能创建预约。
      </p>
      <p v-if="!isAdmin && selectedSeatRange" class="inline-note">
        已选座位时段：{{ selectedSeatRange.date }} {{ formatHour(selectedSeatRange.start) }}—{{ formatHour(selectedSeatRange.end) }}
      </p>
      <template v-if="!isAdmin && !selectedSeatRange">
        <h3 class="slot-heading">
          选择一个快捷时段
          <small>{{
            isDemo
              ? "按 1 小时展示，仅用于交互演示"
              : "快捷预约 1 小时；也可使用完整预约表单"
          }}</small>
        </h3>
        <div class="slot-grid">
          <button
            v-for="slot in selectedSlots"
            :key="slot.start"
            :disabled="!slot.available"
            :aria-pressed="chosenHour === slot.start"
            :class="{ chosen: chosenHour === slot.start }"
            @click="chosenHour = slot.start"
          >
            <strong
              >{{ formatHour(slot.start) }}—{{ formatHour(slot.end) }}</strong
            ><span>{{ slot.reason }}</span>
          </button>
        </div>
      </template>
      <div class="rule-box">
        <AppIcon name="shield" :size="18" />
        <div>
          <strong>使用规则</strong>
          <p v-for="rule in rules[selectedSpace.kind]" :key="rule">
            {{ rule }}
          </p>
        </div>
      </div>
      <div v-if="!isAdmin" class="modal-actions">
        <span class="muted">{{
          isDemo
            ? "仅创建本地演示记录，不向后端提交。"
            : "提交后由后端再次校验身份、开放与预约冲突。"
        }}</span
        ><button
          class="button primary"
          :disabled="!chosenSlotAvailable || submitting || !state.ready"
          @click="makeReservation"
        >
          {{ submitting ? "提交中…" : isDemo ? "模拟预约" : "提交预约" }}
          <AppIcon name="arrow" :size="16" />
        </button>
      </div>
    </template>
  </dialog>
  <PlaceCodeDialog ref="placeCode" />
</template>

<style scoped>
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
.view-switch {
  display: inline-flex;
  border: 1px solid var(--border);
  border-radius: 999px;
  overflow: hidden;
  margin-left: auto;
}
.view-switch button {
  border: 0;
  background: transparent;
  padding: 0.4rem 0.9rem;
  cursor: pointer;
}
.view-switch button.active {
  background: var(--accent);
  color: #1a281b;
}
.unit-label {
  margin-left: 0.6rem;
  color: var(--muted, #667085);
  font-size: 0.78rem;
}
.seat-map {
  display: grid;
  gap: 1rem;
  padding: 1rem;
}
.seat-map-group h3 {
  margin: 0 0 0.6rem;
  font-size: 0.95rem;
}

/* 👇【新增功能 XIA-20/22 样式】 */
.seat-map-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 1rem;
  padding-bottom: 1rem;
  border-bottom: 1px solid var(--border);
  margin-bottom: 1rem;
}
.simulation-warning {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  color: var(--muted);
  font-weight: bold;
  font-size: 0.85rem;
}
.time-picker-group label {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  font-size: 0.9rem;
  font-weight: 500;
}
.time-picker-group input {
  width: 6rem;
}
.seat-legend {
  display: flex;
  gap: 1.5rem;
  font-size: 0.85rem;
  margin-bottom: 1rem;
  color: var(--muted);
}
.seat-legend .dot {
  display: inline-block;
  width: 12px;
  height: 12px;
  border-radius: 4px;
  margin-right: 0.4rem;
  vertical-align: middle;
}
.seat-legend .dot.available { background: var(--accent); border: 1px solid var(--accent); }
.seat-legend .dot.unavailable { background: var(--surface-raised); border: 1px solid var(--border); }

.seat-grid {
  display: grid;
  /* 手机端自适应，每个座位最小宽度 5.5rem，排不下会自动换行 */
  grid-template-columns: repeat(auto-fill, minmax(5.5rem, 1fr));
  gap: 0.6rem;
}
.seat-chip {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 0.8rem 0.5rem;
  border-radius: 0.6rem;
  transition: all 0.2s ease;
  text-align: center;
  cursor: pointer;
  border: 1px solid transparent;
}
.seat-chip strong { font-size: 1rem; margin-bottom: 0.2rem; }
.seat-chip span { font-size: 0.75rem; line-height: 1.2; }

.seat-chip.is-available {
  background: var(--surface-raised);
  border-color: var(--accent);
  color: var(--text);
}
.seat-chip.is-available:hover {
  background: var(--surface);
  transform: translateY(-2px);
  box-shadow: 0 4px 12px rgba(24, 144, 255, 0.2);
}
.seat-chip.is-unavailable {
  background: var(--surface);
  border-color: var(--border);
  color: var(--muted);
  cursor: not-allowed;
}
</style>
