<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { RouterLink } from "vue-router";
import AppIcon from "./common/AppIcon.vue";
import { useFavorites } from "../composables/useFavorites";
import { useCampus, notify } from "../composables/useCampus";
import { useCurrentTime } from "../composables/useCurrentTime";
import { authState } from "../stores/auth";
import { request } from "../api/http";
import { slotStart } from "../utils/bookingTime";
import { localDate, formatDateTime } from "../utils/presentation";
import { readingScene, sceneUrl } from "../utils/spacePhotos";
import type { Space } from "../types/campus";

const props = defineProps<{
  seats: Space[];
  date: string;
  keyword: string;
  initialSeat?: string;
  admin: boolean;
}>();
const emit = defineEmits<{
  review: [seat: Space, range: { date: string; start: number; end: number }];
  clearSearch: [];
}>();
const onlyAvailable = defineModel<boolean>("onlyAvailable", { required: true });
const { state, seatClosingText, loadAvailability, blocks, isPeriodAvailable, recentSeatIds, isDemo } = useCampus();
const now = useCurrentTime();
const today = computed(() => localDate(new Date(now.value)));
const tomorrow = computed(() => localDate(new Date(now.value + 86400000)));
const date = ref(props.date || today.value);
const inside = ref(false);
const gateBusy = ref(false);
const seatRangeIssue = computed(() => now.value < slotStart(today.value,7) ? "每日 07:00 开放预约" : "");
const arrival = computed(() => date.value !== today.value ? "明天 08:00 前刷卡到馆" :
  inside.value ? "已在馆内，预约成功自动签到" :
  "请在 " + formatDateTime(new Date(Math.max(now.value+1800000,slotStart(today.value,8))).toISOString()).slice(11) + " 前入馆，最迟不超过闭馆时间");
function isSeatAvailable(seatId:string) {
  return !seatRangeIssue.value && isPeriodAvailable(seatId,date.value,0,24);
}
watch(today, day=>{date.value=day;inside.value=false;});
async function gate(action?:string) {
  if(props.admin || isDemo || gateBusy.value) return;
  gateBusy.value=true;
  try {
    inside.value=await request<boolean>("/library/reservations/gate"+(action?"/"+action:""),action?{method:"POST"}:{});
  } catch(e) { notify(e instanceof Error ? e.message : "门禁状态读取失败"); }
  finally { gateBusy.value=false; }
}
onMounted(()=>gate());
const floor = ref("");
const zoneKey = ref("");
const selectedId = ref("");
const refreshing = ref(false);
const enlarged = ref(false);
const roomPhoto = ref<HTMLDialogElement | null>(null);
const historyIds = ref<string[]>([]);
const historyError = ref(false);
const localFavorites = ref<string[]>([]);
const saved = useFavorites();
const favorites = computed(()=>isDemo ? localFavorites.value : saved.ids.value);
const ownerKey = computed(() => isDemo ? "demo" : authState.user?.id);
const favoriteKey = computed(() => `campusshare:seats:${ownerKey.value}`);

watch(ownerKey, () => {
  localFavorites.value = [];
  historyIds.value = [];
  selectedId.value = "";
  if (!ownerKey.value) return;
  try {
    const saved = JSON.parse(localStorage.getItem(favoriteKey.value) ?? "[]");
    if (Array.isArray(saved)) localFavorites.value = saved.filter(id => typeof id === "string");
  } catch { /* Private browsing can disable storage. */ }
}, { immediate: true });
onMounted(async () => {
  if (props.admin) return;
  const owner = ownerKey.value;
  try {
    const ids = await recentSeatIds();
    if (ownerKey.value === owner) historyIds.value = ids;
  } catch {
    if (ownerKey.value === owner) historyError.value = true;
  }
});
function toggleFavorite(seat: Space) {
  if (!ownerKey.value) return;
  if (!isDemo) { void saved.toggle(seat.id); return; }
  localFavorites.value = favorites.value.includes(seat.id)
    ? favorites.value.filter(id => id !== seat.id) : [seat.id, ...favorites.value];
  try {
    localStorage.setItem(favoriteKey.value, JSON.stringify(favorites.value));
  } catch { notify("浏览器无法保存收藏，本次选座期间仍可使用。"); }
}
const byId = computed(() => new Map(props.seats.map(s => [s.id, s])));
const repeatedCodes = computed(() => {
  const seen = new Set<string>();
  const repeated = new Set<string>();
  for (const s of props.seats) {
    if (seen.has(s.code)) repeated.add(s.code);
    seen.add(s.code);
  }
  return repeated;
});
function seatLabel(s: Space) {
  return repeatedCodes.value.has(s.code) ? s.code + " · #" + s.id : s.code;
}
const starred = computed(() => favorites.value.map(id => byId.value.get(id)).filter((s): s is Space => !!s));
const frequent = computed(() => {
  const counts = new Map<string, number>();
  for (const id of historyIds.value) counts.set(id, (counts.get(id) ?? 0) + 1);
  return [...counts].sort((a,b) => b[1] - a[1]).map(([id]) => byId.value.get(id))
    .filter((s): s is Space => !!s).slice(0, 4);
});
const floors = computed(() => [...new Set(props.seats.map(s => s.floor)
  .filter((n): n is number => typeof n === "number"))].sort((a,b) => a-b));
function keyFor(s: Space) {
  return JSON.stringify([s.building || "图书馆", s.floor, s.area || s.location]);
}
function seatState(s: Space) {
  if (s.disabled) return "维护中";
  if (!state.ready || refreshing.value) return "更新中";
  if (seatRangeIssue.value) return "未开放预约";
  if (isSeatAvailable(s.id)) return "可预约";
  const block = blocks(s.id, date.value).find(b => b.start < 24 && b.end > 0);
  if (block?.style === "reserved") return "已预约";
  if (block) return block.label;
  return "未开放";
}
const statuses = computed(() => new Map(props.seats.map(s => [s.id, seatState(s)])));
const matches = computed(() => {
  const key = props.keyword.trim().toLowerCase();
  return new Set(props.seats.filter(s =>
    (!floor.value || String(s.floor) === floor.value) &&
    [s.code,s.name,s.location,s.area,s.building,...s.tags].join(" ").toLowerCase().includes(key) &&
    (!onlyAvailable.value || refreshing.value || statuses.value.get(s.id) === "可预约")
  ).map(s => s.id));
});
// Filtering highlights seats without moving them away from their assigned desk.
const zones = computed(() => {
  const groups = new Map<string, Space[]>();
  for (const s of props.seats) {
    const key = keyFor(s);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key)!.push(s);
  }
  return [...groups].map(([key, seats]) => {
    seats.sort((a,b) => a.code.localeCompare(b.code,"zh-CN",{numeric:true}) ||
      a.id.localeCompare(b.id,"en",{numeric:true}));
    const first = seats[0]!;
    return { key, seats, floor: first.floor, building: first.building || "图书馆",
      title: first.area || first.location || "未分区",
      free: seats.filter(s => statuses.value.get(s.id) === "可预约").length,
      visible: seats.some(s => matches.value.has(s.id)) };
  }).sort((a,b) => (a.floor ?? 9999) - (b.floor ?? 9999) || a.title.localeCompare(b.title,"zh-CN"));
});
const visibleZones = computed(() => zones.value.filter(z => z.visible));
const active = computed(() => visibleZones.value.find(z => z.key === zoneKey.value) ??
  visibleZones.value.find(z => z.free > 0) ?? visibleZones.value[0]);
const mobileZone = computed({
  get: () => active.value?.key ?? "",
  set: (key: string) => changeZone(key),
});
const selected = computed(() => active.value?.seats.find(s =>
  s.id === selectedId.value && matches.value.has(s.id)));
const canBook = computed(() => !!selected.value && !props.admin &&
  statuses.value.get(selected.value.id) === "可预约");
const desks = computed(() => {
  const seats = active.value?.seats ?? [];
  const result: Space[][] = [];
  for (let i=0; i<seats.length; i+=4) result.push(seats.slice(i,i+4));
  return result;
});
function changeZone(key: string) {
  zoneKey.value = key;
  selectedId.value = "";
}
function resetFilters() {
  floor.value = "";
  onlyAvailable.value = false;
  emit("clearSearch");
}
function locate(s: Space) {
  resetFilters();
  zoneKey.value = keyFor(s);
  selectedId.value = s.id;
}
watch(() => props.initialSeat, id => {
  if (!id) return;
  const seat = byId.value.get(id);
  if (seat) locate(seat);
  else notify("该座位已不在当前图书馆中，请重新选座。");
}, { immediate: true });
watch([floor, () => props.keyword, onlyAvailable], () => {
  if (!matches.value.has(selectedId.value)) selectedId.value = "";
});
watch(date, () => { selectedId.value = ""; void refresh(); });
function choose(seat: Space) {
  if (!matches.value.has(seat.id)) return;
  zoneKey.value = keyFor(seat);
  selectedId.value = selectedId.value === seat.id ? "" : seat.id;
}
function review() {
  const seat = selected.value;
  if (!canBook.value || !seat) return;
  emit("review",seat,{ date: date.value, start: 0, end: 24 });
}
async function refresh() {
  if (refreshing.value) return;
  refreshing.value = true;
  try {
    const data = await Promise.all(props.seats.map(s => loadAvailability(s.id,date.value)));
    if (data.some(ok => !ok)) notify("部分座位刷新失败，请稍后重试。");
  } finally { refreshing.value = false; }
}
function floorLabel(value?: number) {
  return value == null ? "未标楼层" : `${value} 层`;
}
</script>

<template>
  <section class="library-map" aria-label="图书馆座位图">
    <div class="time-bar">
      <div class="time-title"><h3><AppIcon name="calendar" :size="18" />预约日期</h3></div>
      <div class="durations">
        <button v-for="d in [today,tomorrow]" :key="d" :aria-pressed="date===d" :disabled="refreshing" @click="date=d">
          {{ d===today?'今天':'明天' }} · {{ d.slice(5) }}
        </button>
      </div>
      <button v-if="!admin && !isDemo" class="refresh" :disabled="gateBusy" @click="gate(inside?'leave':'enter')">
        {{inside?'已在馆内 · 模拟出馆':'馆外 · 模拟已刷卡入馆'}}
      </button>
    </div>
    <p class="small">{{arrival}}。按日选座，签到前可在截止时间前取消，暂离保留 60 分钟。</p>
    <p v-if="seatRangeIssue" id="seat-time-error" role="alert" class="error-message">{{ seatRangeIssue }}</p>
    <div class="library-layout">
      <aside class="zones panel" aria-label="阅览区域">
        <div class="zones-head">
          <strong>阅览区域</strong>
          <select v-model="floor" aria-label="楼层">
            <option value="">全部楼层</option>
            <option v-for="f in floors" :key="f" :value="String(f)">{{ floorLabel(f) }}</option>
          </select>
        </div>
        <div class="zone-choices">
          <button v-for="zone in visibleZones" :key="zone.key" :aria-pressed="active?.key === zone.key"
            @click="changeZone(zone.key)">
            <img class="zone-photo" :src="sceneUrl(readingScene(zone.title), true)"
              alt="" loading="lazy" decoding="async" width="54" height="46" />
            <span class="zone-name">{{ zone.title }}<small>{{ zone.building }} · {{ floorLabel(zone.floor) }}</small></span>
            <span class="quantity"><b>{{ refreshing ? '…' : zone.free }}</b> / {{ zone.seats.length }}<small>可约 / 总座</small></span>
          </button>
        </div>
        <select v-if="visibleZones.length" class="mobile-zone" v-model="mobileZone" aria-label="阅览区域">
          <option v-for="z in visibleZones" :key="z.key" :value="z.key">
            {{ floorLabel(z.floor) }} · {{ z.title }}　{{ z.free }}/{{ z.seats.length }} 可约
          </option>
        </select>
        <label class="available-filter"><input v-model="onlyAvailable" type="checkbox" />只看有空闲</label>
        <div v-if="!admin" class="shortcuts">
          <div class="shortcut-title"><AppIcon name="star" :size="15" />我的收藏</div>
          <div v-if="starred.length" class="shortcuts-list">
            <button v-for="s in starred" :key="s.id" :title="s.location" @click="locate(s)">{{ seatLabel(s) }}</button>
          </div>
          <p v-else>选中座位后，点击「收藏座位」。</p>
          <div class="shortcut-title" title="按最近 100 条预约中未取消的选座次数排序"><AppIcon name="clock" :size="15" />常用座位</div>
          <div v-if="frequent.length" class="shortcuts-list">
            <button v-for="s in frequent" :key="s.id" :title="s.location" @click="locate(s)">{{ seatLabel(s) }}</button>
          </div>
          <p v-else>{{ historyError ? '未能读取预约记录' : '暂无常用座位' }}</p>
        </div>
      </aside>
      <div v-if="active" class="floor-plan panel">
        <div class="plan-head">
          <div>
            <h3>{{ active.title }}</h3>
            <p>{{ active.building }} · {{ floorLabel(active.floor) }} · 座位分布示意</p>
          </div>
          <div class="room-tools">
            <button class="refresh" type="button" @click="roomPhoto?.showModal()">
              <AppIcon name="photo" :size="15" />环境示意
            </button>
            <button class="refresh" type="button" :disabled="refreshing" @click="refresh">
              <AppIcon name="refresh" :size="15" />{{ refreshing ? '更新中' : '刷新余座' }}
            </button>
          </div>
        </div>
        <dialog ref="roomPhoto" class="modal room-photo" aria-labelledby="room-photo-title" @click.self="roomPhoto?.close()">
          <div class="room-photo-body">
            <div class="modal-heading">
              <div>
                <h3 id="room-photo-title">{{ active.title }}</h3>
                <p class="muted">AI 生成的环境示意图，座位状态以座位图为准。</p>
              </div>
              <button class="icon-button" type="button" aria-label="关闭环境示意图" @click="roomPhoto?.close()">
                <AppIcon name="close" />
              </button>
            </div>
            <img :src="sceneUrl(readingScene(active.title))" :alt="active.title + '环境示意图'" loading="lazy" />
          </div>
        </dialog>
        <div class="plan-legend">
          <span><i class="free" />可约 {{ active.free }}</span>
          <span><i class="picked" />已选</span>
          <span><i />不可约</span>
          <button :aria-pressed="enlarged" @click="enlarged = !enlarged">{{ enlarged ? '还原' : '放大' }}</button>
        </div>
        <div class="plan-scroll" tabindex="0" aria-label="阅览区平面图，可滚动查看">
          <div class="room" :class="{ enlarged }">
            <div class="windows" aria-hidden="true"><span />窗 边<span /></div>
            <div class="desks">
              <div v-for="(desk,index) in desks" :key="desk[0]!.id" class="desk">
                <div class="desk-surface" aria-hidden="true">{{ String(index+1).padStart(2,'0') }} 号桌</div>
                <button v-for="seat in desk" :key="seat.id"
                  :class="{free: statuses.get(seat.id)==='可预约',picked: selected?.id===seat.id}"
                  :disabled="!matches.has(seat.id)"
                  class="chair" :aria-pressed="selected?.id===seat.id"
                  :aria-label="`${seatLabel(seat)}，${statuses.get(seat.id)}，${seat.name}`"
                  @click="choose(seat)">
                  <span>{{ seatLabel(seat) }}</span>
                  <small>{{ selected?.id===seat.id ? '已选' : statuses.get(seat.id) }}</small>
                  <AppIcon v-if="favorites.includes(seat.id)" name="star" :size="12" filled />
                </button>
              </div>
            </div>
            <div class="entrance" aria-hidden="true"><span />入 口<span /></div>
          </div>
        </div>
        <div class="pick-bar" aria-live="polite">
          <div class="pick-summary">
            <strong>{{ selected ? seatLabel(selected) + ' · ' + active.title : '请在图中选择座位' }}</strong>
            <p v-if="selected">{{ date }} · {{ seatClosingText(selected.id, date) }} · {{ statuses.get(selected.id) }}</p>
            <p v-else>{{ admin ? '管理员可查看座位状态' : '请选择预约日期和座位' }}</p>
          </div>
          <button v-if="selected && !admin" type="button" class="button secondary save-seat"
            :aria-pressed="favorites.includes(selected.id)" aria-label="收藏座位"
            :disabled="!isDemo && saved.pending.value" @click="toggleFavorite(selected)">
            <AppIcon name="star" :size="16" :filled="favorites.includes(selected.id)" />
            {{ favorites.includes(selected.id) ? "已收藏" : "收藏座位" }}
          </button>
          <RouterLink v-if="admin" class="button secondary"
            :to="{ name: 'resource-management', query: { view: 'schedules', resourceId: selectedId } }">
            查看时段
          </RouterLink>
          <button v-else class="button primary" :disabled="!canBook" @click="review">立即预约</button>
        </div>
      </div>
      <div v-else class="panel empty-state">
        <h3>{{ seats.length ? '当前条件下没有匹配的座位' : '暂未添加图书馆座位' }}</h3>
        <p v-if="seats.length">请调整日期、楼层或搜索条件。</p>
        <button v-if="seats.length" class="button secondary" @click="resetFilters">清除筛选</button>
        <button v-if="seats.length" class="button secondary" :disabled="refreshing" @click="refresh">刷新余座</button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.library-map {
  container-type: inline-size;
  display: grid;
  grid-template-columns: minmax(0,1fr);
  gap: 16px;
}
.time-bar, .time-title, .time-title h3, .durations, .zones-head,
.zone-choices button, .shortcut-title, .plan-head, .plan-legend, .refresh, .pick-bar {
  display: flex;
  align-items: center;
  gap: 10px;
}
.time-bar {
  flex-wrap: wrap;
  padding: 17px 20px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 12px;
  gap: 18px;
}
.time-title { margin-right: auto; }
.time-title h3, .zones-head strong { font-size: 15px; font-weight: 550; }
.time-title svg, .shortcut-title svg { color: var(--accent); }
.time-title span, .shortcuts-list button {
  background: #283527;
  color: var(--accent);
  padding: 4px 9px;
  border-radius: 6px;
  font-size: 12px;
}
.seat-time-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: end;
  gap: 12px;
  width: 366px;
  max-width: 100%;
}
.seat-time-fields label {
  min-width: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 6px;
  color: var(--muted);
  font-size: 12px;
  cursor: pointer;
}
.seat-time-fields input {
  width: 100%;
  min-width: 0;
  height: 46px;
  padding: 0 12px;
  border: 1px solid #475448;
  border-radius: 9px;
  color: var(--text);
  background: #121813;
  color-scheme: dark;
  font-size: 16px;
  font-weight: 550;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
}
.seat-time-fields input:hover,
.seat-time-fields input:focus {
  border-color: var(--accent);
}
.seat-time-fields input::-webkit-calendar-picker-indicator {
  cursor: pointer;
  margin: 0;
  padding: 4px;
}
.seat-time-arrow {
  display: none;
  height: 46px;
  align-items: center;
  color: var(--muted);
}
@container (min-width: 360px) {
  .seat-time-fields {
    grid-template-columns: minmax(0, 1fr) 17px minmax(0, 1fr);
  }
  .seat-time-arrow { display: flex; }
}
@container (max-width: 600px) {

  .seat-time-fields { width: 100%; }

  .seat-time-fields input { padding: 0 8px; }
}
@container (max-width: 300px) {
  .seat-time-fields { grid-template-columns: minmax(0, 1fr); }
}
.durations { gap: 4px; align-self: flex-end; }
.durations button, .refresh, .plan-legend button {
  font-size: 12px;
  border-radius: 7px;
  min-height: 40px;
  padding: 0 12px;
  color: #c4cec4;
  white-space: nowrap;
}
.durations button:hover, .refresh:hover, .plan-legend button:hover,
.durations button[aria-pressed=true], .plan-legend button[aria-pressed=true] {
  color: var(--accent); background: #2a382b;
}
.library-layout { display: grid; grid-template-columns: 294px minmax(0,1fr); gap: 16px; align-items: start; }
.zones { padding: 14px; min-width: 0; }
.zones-head, .plan-head { justify-content: space-between; }
.zones-head { padding: 0 4px 12px; }
.mobile-zone { display: none; }
.zones-head select, .mobile-zone {
  padding: 9px;
  border: 1px solid #3c493e;
  background: #121813;
  border-radius: 7px;
  color: #c9d6c7;
  font-size: 12px;
}
.zone-choices { display: grid; gap: 6px; }
.zone-choices button {
  width: 100%;
  padding: 12px 10px;
  border-radius: 9px;
  border: 1px solid transparent;
  text-align: left;
}
.zone-choices button:hover, .shortcuts-list button:hover { background: #242e26; }
.zone-choices button[aria-pressed=true] {
  color: #e2f1d3;
  background: #283728;
  border-color: #4c6741;
}
.zone-photo { flex: none; object-fit: cover; border-radius: 6px; }
.room-tools { display: flex; gap: 8px; }
.room-photo { width: min(880px, calc(100% - 28px)); padding: 0; }
.room-photo-body { padding: 18px; }
.room-photo-body .modal-heading { margin-bottom: 14px; }
.room-photo-body img { display: block; width: 100%; max-height: 68dvh; object-fit: contain; border-radius: 8px; }
.zone-name { font-size: 13px; overflow-wrap: anywhere; }
.zone-choices small { color: #a4b2a5; display: block; margin-top: 2px; font-size: 10px; }
.quantity { text-align: right; margin-left: auto; font-size: 11px; color: var(--muted); white-space: nowrap; }
.quantity b { font-size: 15px; color: var(--accent); font-variant-numeric: tabular-nums; }
.zones .available-filter { margin: 10px 6px 0; }
.shortcuts { margin-top: 12px; border-top: 1px solid var(--border); padding: 0 6px 6px; }
.shortcut-title { margin: 15px 0 8px; font-size: 13px; gap: 7px; }
.shortcuts-list { display: flex; flex-wrap: wrap; gap: 6px; }
.shortcuts-list button { min-height: 34px; max-width: 100%; overflow-wrap: anywhere; }
.shortcuts p,.plan-head p,.pick-bar p { font-size: 12px; color: var(--muted); }
.floor-plan { padding: 20px; min-width: 0; container-type: inline-size; }
.plan-head h3 { font-size: 20px; font-weight: 550; overflow-wrap: anywhere; }
.plan-head p { margin-top: 4px; }
.refresh { border: 1px solid #414d42; gap: 7px; }
.plan-legend { margin: 10px 0; gap: 18px; font-size: 12px; color: #bfcabe; }
.plan-legend span { display: inline-flex; align-items: center; gap: 6px; }
.plan-legend i { width: 11px; height: 11px; border-radius: 3px; background: #3a413d; }
.plan-legend .free { background: #36553e; border: 1px solid #91bd7a; }
.plan-legend .picked { background: var(--accent); }
.plan-legend button { margin-left: auto; padding: 0 8px; }
.plan-scroll {
  overflow: auto;
  max-height: min(59dvh, 650px);
  border: 1px solid #354338;
  background-color: #111713;
  background-image: radial-gradient(#273328 0.75px,transparent 0.75px);
  background-size: 14px 14px;
  border-radius: 10px;
  scrollbar-color: #52634e transparent;
}
.room { padding: 12px clamp(12px,3cqi,28px); }
.room.enlarged { min-width: max(125%, 620px); }
.windows, .entrance {
  display: flex; align-items: center; justify-content: center; gap: 16px;
  color: #849989; font-size: 10px; letter-spacing: 2px;
}
.windows span, .entrance span { flex: 1; border-top: 1px solid #3c4b40; }
.windows span { height: 5px; border-block: 1px solid #44564c; background: #263c31; }
.entrance { color: #a8bc9a; }
.desks {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 170px), 1fr));
  gap: 32px clamp(18px,4cqi,50px);
  padding: 26px 0;
}
.desk {
  display: grid;
  grid-template-columns: repeat(2, minmax(0,1fr));
  grid-template-rows: auto 34px auto;
  gap: 8px;
  align-content: center;
  max-width: 250px;
  width: 100%;
  margin: 0 auto;
}
.desk-surface {
  grid-area: 2/1/3/-1;
  border: 1px solid #70654b;
  background: repeating-linear-gradient(0deg,#534b38 0px,#514936 4px,#534b38 6px);
  color: #e3d4ae;
  border-radius: 6px;
  font-size: 11px;
  letter-spacing: 1px;
  display: grid;
  place-items: center;
}
.chair {
  position: relative;
  min-width: 0;
  min-height: 56px;
  padding: 7px 2px;
  background: #242b27;
  border: 1px solid #3a463e;
  border-radius: 12px 12px 6px 6px;
  color: #a5afa7;
  cursor: pointer;
  font-size: 13px;
  font-weight: 550;
  line-height: 1.35;
  overflow-wrap: anywhere;
  font-variant-numeric: tabular-nums;
}
.chair::before {
  content: "";
  position: absolute;
  top: -5px;
  width: 60%;
  height: 3px;
  left: 20%;
  border-radius: 4px;
  background: currentColor;
  opacity: .55;
}
.chair:nth-of-type(n+3) { border-radius: 6px 6px 12px 12px; }
.chair:nth-of-type(n+3)::before { bottom: -5px; top: auto; }
.chair small { display: block; font-size: 10px; margin-top: 3px; font-weight: 400; }
.chair.free { background: #213c2c; border-color: #517e56; color: #ccebb7; }
.chair:not(:disabled):hover { border-color: var(--accent); }
.chair.picked { color: #182612; background: var(--accent); border-color: #e0f8c8; }
.chair.picked::before { background: var(--accent); opacity: 1; }
.chair:disabled { opacity: .25; }
.chair svg { position: absolute; right: 4px; top: 4px; fill: currentColor; }
.pick-bar {
  padding: 16px 0 0;
  background: var(--surface);
  flex-wrap: wrap;
}
.pick-summary { flex: 1; min-width: 125px; overflow-wrap: anywhere; }
.pick-summary strong { font-size: 14px; font-weight: 550; }
.pick-bar p { margin-top: 3px; }
.save-seat { min-width: 44px; min-height: 44px; color: var(--accent); }
@container (max-width: 880px) {
  .time-bar { gap: 12px; }
  .time-title { width: 100%; }
  .seat-time-fields { flex: 1; min-width: min(100%,325px); }
  .library-layout { grid-template-columns: minmax(0,1fr); }
  .zones { display: grid; grid-template-columns: minmax(0,1fr) auto; align-items: center; }
  .zone-choices { display: none; }
  .mobile-zone { display: block; grid-column: 1/-1; grid-row: 2; width: 100%; min-width: 0; min-height: 44px; margin-top: 10px; font-size: 14px; }
  .zones-head { justify-content: flex-start; padding: 0; }
  .zones .available-filter { margin: 0; }
  .shortcuts { grid-column: 1/-1; display: flex; flex-wrap: wrap; align-items: center; gap: 6px 12px; padding: 10px 0 0; }
  .shortcuts p { display: none; }
  .shortcut-title { margin: 0; }
  .shortcut-title:has(+ p) { display: none; }
  .shortcuts:not(:has(button)) { display: none; }
}
@container (max-width: 610px) {
  .seat-time-fields { flex: none; width: 100%; min-width: 0; }
  .time-bar,.zones,.floor-plan { padding: 12px; }
  .durations { width: 100%; }
  .durations button { flex: 1; min-height: 36px; background: #202922; }
  .plan-head h3 { font-size: 17px; }
  .zones-head strong { font-size: 13px; }
  .pick-bar { padding-bottom: 10px; }
}
@container (max-width: 440px) {
  .plan-head { flex-wrap: wrap; }
  .room-tools { width: 100%; }
  .room-tools button { flex: 1; justify-content: center; }
  .desks { grid-template-columns: repeat(2, minmax(0,1fr)); column-gap: 18px; }
  .plan-legend { gap: 9px; font-size: 11px; }
  .plan-legend span { gap: 4px; }
  .chair { font-size: 12px; }
  .pick-summary { flex-basis: calc(100% - 60px); }
  .pick-bar .button { width: 100%; }
}
@container (max-width: 315px) {
  .zones-head strong { display: none; }
  .desks { grid-template-columns: minmax(0,1fr); }
  .plan-legend { flex-wrap: wrap; }
}
</style>
