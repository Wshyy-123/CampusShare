<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute, useRouter, RouterLink } from "vue-router";
import AppIcon from "../components/common/AppIcon.vue";
import PlaceCodeDialog from "../components/PlaceCodeDialog.vue";
import SpaceScene from "../components/visual/SpaceScene.vue";
import {
  kindLabels,
  localDate,
  formatHour,
  rules,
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
const {ids: favorites,toggle: favorite,pending: saving}=useFavorites();
const route = useRoute();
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
  selectedSpace.value = space;
  selectedSeatRange.value = range ?? null;
  chosenHour.value = null;
  detailDialog.value?.showModal();
  void loadDetail();
}
async function makeReservation() {
  if (submitting.value || isAdmin.value || !selectedSpace.value || !chosenSlotAvailable.value || detailLoading.value || detailError.value)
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
  <section class="explore-section">
    <div class="section-heading">
      <h1 class="space-heading">选择空间</h1>
      <span v-if="showSeatMap" class="map-date">
        <AppIcon name="calendar" :size="16" />每日 07:00 开放
      </span>
      <label v-else-if="!multi" class="date-filter"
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
    <template v-if="selectedSpace"
      ><div class="modal-heading">
        <div>
          <span class="eyebrow">{{
            isDemo ? "SPACE DETAILS · 演示场地" : "SPACE DETAILS · 场地详情"
          }}</span>
          <h2 id="detail-title">{{ selectedSpace.name }}</h2>
          <button v-if="!isDemo && !isAdmin" class="button secondary" :disabled="saving"
            :aria-pressed="favorites.includes(selectedSpace.id)" @click="favorite(selectedSpace.id)">
            {{favorites.includes(selectedSpace.id)?"取消收藏":"收藏场地"}}
          </button>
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
      <template v-if="selectedSeatRange">
        <div class="inline-note seat-confirm">
          <strong>{{ selectedSpace.area || selectedSpace.location }} · {{ selectedSpace.code }}</strong>
          <span>{{ selectedSeatRange.date }}　按日预约 · 开放至 {{ formatHour(selectedSpace.close) }}</span>
        </div>
        <p>{{ selectedSeatRange.date===today ? "馆内自动签到，馆外请在 08:00 前或预约成功后 30 分钟内入馆，以较晚者为准。" : "明天 08:00 前刷卡入馆，今天的入馆记录不计入明天。" }}签到截止前未签到可取消，闭馆后不再保留。</p>
        <p v-if="!chosenSlotAvailable" class="error-message" role="alert">
          该时段已过期或座位已不可约，请返回座位图重新选择。
        </p>
      </template>
      <template v-else>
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
