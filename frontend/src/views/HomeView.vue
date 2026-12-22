<script setup lang="ts">
const reasons: Record<string,string> = {MULTI_NO_SHOW:"多元空间签到人数不足",NO_SHOW:"未按时到馆",SPORTS_NO_SHOW:"体育未签到",TEMP_NO_EXIT:"暂离未刷卡",TEMP_TIMEOUT:"暂离超时",NO_EXIT:"闭馆未签离"};
import { computed, onMounted, onUnmounted, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { request } from "../api/http";
import { useCampus, notify } from "../composables/useCampus";
import { useCurrentTime } from "../composables/useCurrentTime";
import { checkInDeadline } from "../utils/attendancePresentation";
import { localDate, formatDateTime, formatHour, kindLabels, stateLabels, cancelReasonLabel } from "../utils/presentation";
import { slotStart } from "../utils/bookingTime";
import type { Reservation } from "../types/api";
import type { Space, SpaceKind } from "../types/campus";
import SpaceScene from "../components/visual/SpaceScene.vue";
import AppIcon from "../components/common/AppIcon.vue";

type Summary = { recent: Reservation[]; today: Reservation[]; completed: number;
  incidents: {reservationId:string; name:string; occurredAt:string; reason:string}[] };
import { useFavorites } from "../composables/useFavorites";
import { timeToHour } from "../utils/bookingRange";
const {ids:favorites}=useFavorites();
const campus = useCampus();
const credit=ref<{score:number;grade:string}>();
const router = useRouter();
const route = useRoute();
const now = useCurrentTime();
const nextDay = ref(false);
const day = computed(() => localDate(new Date(now.value + (nextDay.value ? 86400000 : 0))));
const summary = ref<Summary>();
const error = ref("");
const busy = ref(false);
import { roomRules,multiLink } from "../utils/librarySpaces";
const categories:SpaceKind[]=["LIBRARY_SEAT","CLASSROOM","SPORTS"];
const recent = computed(() => summary.value?.recent.slice(0,3) ?? []);
const deadline = (r:Reservation) => r.status === "RESERVED" ? checkInDeadline(r) : null;
const priority = (r:Reservation) => Date.parse(deadline(r) ?? r.startTime);
const today = computed(() => [...summary.value?.today ?? []].sort((a,b)=>priority(a)-priority(b)));
const time = (v:string) => formatDateTime(v).slice(11);
let timer: ReturnType<typeof setInterval>;
let loading = false;
async function refresh() {
  if (loading || campus.isDemo) return;
  loading = true;
  try {
    summary.value = await request<Summary>("/reservations/dashboard");
    error.value = "";
    credit.value=await request<{score:number;grade:string}>("/credit").catch(()=>undefined);
  } catch { error.value = "个人日程暂时无法读取，请重试。"; }
  finally { loading = false; }
}
onMounted(async () => {
  if (campus.isDemo) return;
  timer = setInterval(refresh, 30000);
  await refresh();
  const row = summary.value?.recent.find(r=>r.reservationId===route.query.again && r.status==="COMPLETED");
  if (row) await prepare(row);
  else if (typeof route.query.again==="string") {
    try {
      const prior=await request<Reservation>("/reservations/"+encodeURIComponent(route.query.again));
      if(prior.status==="COMPLETED") await prepare(prior);
    } catch { error.value="暂时无法读取该预约"; }
  }
});
onUnmounted(()=>clearInterval(timer));

const quick = ref(false);
const quickTypes = computed(()=>Array.from(new Set(campus.state.resources.filter(s=>!s.disabled && s.kind!=="DISCUSSION_ROOM").map(s=>s.resourceType))).filter(Boolean) as string[]);
const typeLabels:Record<string,string> = {...kindLabels,BADMINTON:"羽毛球",TABLE_TENNIS:"乒乓球",TENNIS:"网球"};
const selectedType = ref("LIBRARY_SEAT");
async function recommend() {
  const pool = campus.state.resources.filter(s=>!s.disabled && s.resourceType===selectedType.value);
  pool.sort((a,b)=>(usage.value.get(b.id)??0)-(usage.value.get(a.id)??0) || a.code.localeCompare(b.code,"zh",{numeric:true}));
  if (pool[0]) await prepare(undefined,pool[0]);
}
const source = ref<Space>();
const minutes = ref(60);
const duration = ref(60);
const preferredMinute = ref(-1);
const exactTime=computed({
  get:()=>start.value<0?"":formatHour(start.value/60),
  set:(value:string)=>{
    const m=Math.round(timeToHour(value)*60);
    start.value=Number.isFinite(m)?m:-1;
    problem.value="";
  }
});
const start = ref(-1);
const dialog = ref<HTMLDialogElement>();
const problem = ref("");
const applicationReason = ref("");
const needsApplicationReason = computed(() => source.value?.kind === "CLASSROOM");
const applicationReasonLength = computed(() => Array.from(applicationReason.value.trim()).length);
const validApplicationReason = computed(() => !needsApplicationReason.value ||
  (applicationReasonLength.value > 0 && applicationReasonLength.value <= 100));
const startHour = computed(()=>start.value/60);
const customEnd = ref<number|null>(null);
const endMinute = computed(()=>customEnd.value ?? start.value+minutes.value);
const finish = computed(()=>endMinute.value/60);
const exactEnd = computed({
  get:()=>endMinute.value<0 || endMinute.value>1440 || (start.value<0 && customEnd.value===null)
    ? "" : formatHour(finish.value%24),
  set:(value:string)=>{
    const m=Math.round(timeToHour(value)*60);
    customEnd.value=Number.isFinite(m)?m || 1440:-1;
    problem.value="";
  }
});
const rangeIssue = computed(()=>{
  if(start.value<0) return "请选择开始时间。";
  if(endMinute.value<0 || endMinute.value>1440) return "请选择结束时间，最晚可选当天午夜。";
  if(endMinute.value<=start.value) return "结束时间须晚于开始时间。";
  if(source.value?.kind==="SPORTS" && endMinute.value-start.value>90) return "体育场所单次最多预约 90 分钟。";
  return "";
});
const usage = computed(()=>{
  const count = new Map<string,number>();
  for (const r of summary.value?.recent ?? []) if (r.status==="COMPLETED")
    count.set(r.resourceId,(count.get(r.resourceId)??0)+1);
  return count;
});
function commonStart(type?:string) {
  const counts=new Map<number,number>();
  for(const r of summary.value?.recent??[]){
    if(r.resourceType!==type || r.status!=="COMPLETED") continue;
    const m=Math.round(timeToHour(time(r.startTime))*60);
    counts.set(m,(counts.get(m)??0)+1);
  }
  return [...counts].sort((a,b)=>b[1]-a[1])[0]?.[0]??-1;
}
function zone(s:Space) { return s.area || s.building || s.location; }
function available(s:Space, minute:number, end=minute+minutes.value) {
  return minute>=0 && !s.disabled && campus.isPeriodAvailable(s.id,day.value,minute/60,end/60);
}
const choices = computed(()=>{
  const original = source.value;
  if (!original || rangeIssue.value || slotStart(day.value,startHour.value)<now.value) return [];
  const same = (s:Space)=>zone(s)===zone(original);
  const score = (s:Space)=>usage.value.get(s.id)??0;
  const starred=(s:Space)=>favorites.value.includes(s.id);
  const repeat=(s:Space)=>!quick.value && s.id===original.id;
  return campus.state.resources.filter(s=>s.resourceType===original.resourceType &&
    s.kind===original.kind && available(s,start.value,endMinute.value)).sort((a,b)=>
      Number(repeat(b))-Number(repeat(a)) || score(b)-score(a) ||
      Number(starred(b))-Number(starred(a)) || Number(same(b))-Number(same(a)) ||
      a.code.localeCompare(b.code,"zh",{numeric:true})).slice(0,3).map(s=>({s,
    reason:repeat(s)?"上次使用":score(s)?"曾经使用":starred(s)?"已收藏":!quick.value && same(s)?"同一区域":"同类可约"}));
});
async function prepare(row?:Reservation, seed?:Space) {
  nextDay.value=false;
  if(row && roomRules[row.resourceType]){await router.push(multiLink(row.resourceId)); return;}
  if (row?.resourceType==="LIBRARY_SEAT" || seed?.resourceType==="LIBRARY_SEAT") {
    if(busy.value) return;
    busy.value=true;
    const seats=campus.state.resources.filter(s=>s.kind==="LIBRARY_SEAT" && !s.disabled);
    try { await Promise.all(seats.map(s=>campus.loadAvailability(s.id,day.value))); }
    finally { busy.value=false; }
    const prior=seats.find(s=>s.id===row?.resourceId);
    const preferred=seats.filter(s=>campus.isPeriodAvailable(s.id,day.value,0,24))
      .sort((a,b)=>Number(b.id===prior?.id)-Number(a.id===prior?.id) ||
        (usage.value.get(b.id)??0)-(usage.value.get(a.id)??0) ||
        Number(favorites.value.includes(b.id))-Number(favorites.value.includes(a.id)) ||
        Number(b.area===prior?.area)-Number(a.area===prior?.area) ||
        a.code.localeCompare(b.code,"zh",{numeric:true}))[0]?.id;
    if(!preferred) notify("今天暂无可推荐的座位，请查看明天的开放情况。");
    else if(row && preferred!==row.resourceId) notify("原座位今天不可约，已定位到其他空闲座位。");
    await router.push({path:"/resources",query:{seat:preferred,kind:"LIBRARY_SEAT"}});
    return;
  }
  quick.value = !row;
  applicationReason.value = "";
  let original = -1;
  if (row) {
  const item = campus.state.resources.find(s=>s.id===row.resourceId);
  const kind = row.resourceType==="CLASSROOM" || row.resourceType==="DISCUSSION_ROOM" || row.resourceType==="LIBRARY_SEAT" ? row.resourceType : "SPORTS";
  source.value = item ?? {id:row.resourceId,name:row.resourceName,location:row.location,resourceType:row.resourceType,
    code:row.unitLabel,kind,disabled:true,variant:0,open:0,close:0,tags:[]};
  minutes.value = Math.round((Date.parse(row.endTime)-Date.parse(row.startTime))/60000);
  original = Math.round((Date.parse(row.startTime)-slotStart(localDate(new Date(row.startTime)),0))/60000);
  } else {
    source.value=seed;
    minutes.value=duration.value;
  }
  if (!source.value) return;

  await refreshTimes(original);
}
let originalMinute = -1;
async function refreshTimes(original: number) {
  if (!source.value || busy.value) return;
  originalMinute = original;
  customEnd.value=null;
  start.value=-1;
  problem.value="";
  busy.value=true;
  if (!dialog.value?.open) dialog.value?.showModal();
  try {
    const peers = campus.state.resources.filter(s=>s.resourceType===source.value?.resourceType && !s.disabled);
    const ready = await Promise.all(peers.map(s=>campus.loadAvailability(s.id,day.value)));
    const valid = peers.filter((_,i)=>ready[i]);
    if (!valid.length && peers.length) {
      problem.value="未能刷新场地，请关闭后重试。";
      return;
    }
    const first=Math.ceil((Date.now()-slotStart(day.value,0))/60000);
    const common=commonStart(source.value.resourceType);
    const times=new Set<number>();
    for(const s of valid) for(const span of campus.freeMinutes(s.id,day.value)){
      const from=Math.max(first,span.from), last=Math.min(1440,span.to)-minutes.value;
      if(from>last) continue;
      times.add(from);
      times.add(last);
      for(const candidate of [original,common]) if(candidate>=from && candidate<=last) times.add(candidate);
      for(let m=Math.ceil(from/15)*15;m<=last;m+=15) times.add(m);
    }
    const candidates=[...times].sort((a,b)=>a-b);
    preferredMinute.value=times.has(common)?common:-1;
    if(quick.value && candidates.length) start.value=times.has(common)?common:
      candidates.find(m=>m>=first+2 && m%15===0) ?? candidates[0]!;
    else if(!quick.value && times.has(original) && available(source.value,original)) start.value=original;
    else {
      const block=campus.blocks(source.value.id,day.value).find(b=>b.start*60<original+minutes.value && b.end*60>original);
      const reason=quick.value?"":source.value.disabled?"原场地已停用或下架。":original<first?"原时段已过。":
        block?"原时段已有"+block.label+"。":"原场地在该时段未开放。";
      problem.value=reason+(candidates.length?"请重新选择时间。":"所选日期没有符合时长的空档，请缩短时长或换场地。");
    }
    if(valid.length!==peers.length)problem.value+=" 部分场地加载失败，结果仅含已核实场地。";
  } finally { busy.value=false; }
}
async function submit(s:Space) {
  if(busy.value || !choices.value.some(v=>v.s.id===s.id)) return;
  if (s.kind === "CLASSROOM" && !validApplicationReason.value) {
    problem.value = applicationReasonLength.value
      ? "申请理由最多 100 字。"
      : "教室预约需要填写申请理由。";
    return;
  }
  busy.value=true;
  try {
    if(await campus.reserve(s.id,day.value,startHour.value,finish.value,undefined,
      s.kind === "CLASSROOM" ? applicationReason.value.trim() : undefined)) {
      dialog.value?.close();
      await refresh();
      await router.push("/bookings");
    } else {
      problem.value=campus.state.error || "请重新选择时间。";
    }
  } finally { busy.value=false; }
}
</script>

<template>
<section class="personal">
  <header><h2>今天的安排</h2>
    <RouterLink class="home-link" to="/bookings">我的预约 <AppIcon name="chevron" :size="15" /></RouterLink></header>
  <div v-if="campus.isDemo" class="sheet">演示模式 · <RouterLink to="/bookings">查看演示预约</RouterLink></div>
  <div v-else-if="error" class="sheet">{{error}} <button class="button secondary" @click="refresh">重试</button></div>
  <div v-else class="sheet agenda">
    <p v-if="!summary">正在读取日程…</p>
    <div v-else-if="!today.length" class="line"><strong>今天还没有待使用的场地</strong><RouterLink class="button primary" to="/resources">发现空间 <AppIcon name="arrow" :size="16" /></RouterLink></div>
    <RouterLink v-for="r in today" :key="r.reservationId" class="line" :to="'/bookings/'+r.reservationId">
      <strong>{{time(r.startTime)}} – {{time(r.endTime)}}　{{r.resourceName}}</strong>
      <span v-if="roomRules[r.resourceType] && r.status==='RESERVED'">查看审核及签到</span>
      <span v-else-if="deadline(r)">{{priority(r)<=now?'已过截止时间，等待系统更新':'最晚 '+time(deadline(r)!) + (r.resourceType==='LIBRARY_SEAT'?' 到馆':' 签到')}}</span>
      <span v-else>{{r.status==='CHECKED_IN'?'使用中':'无需签到'}}</span>
    </RouterLink>
  </div>
  <h2>预约场地</h2>
  <div class="tiles">
    <RouterLink v-for="kind in categories" :key="kind" :to="{path:'/resources',query:{kind}}">
      <SpaceScene :kind="kind" :variant="1"/><strong>{{kind==="LIBRARY_SEAT"?"图书馆":kindLabels[kind]}} <AppIcon name="arrow" :size="16" /></strong>
    </RouterLink>
  </div>
  <div class="line finder" v-if="!campus.isDemo && quickTypes.length">
    <h2>{{ selectedType==="LIBRARY_SEAT" ? "按日期推荐图书馆座位" : "按时长寻找空闲场地" }}</h2>
    <select v-if="selectedType!=='LIBRARY_SEAT'" v-model="duration" aria-label="连续使用时长">
      <option v-for="m in [30,60,90,120,180]" :key="m" :value="m">{{m}} 分钟</option>
    </select>
    <div><select v-model="selectedType" aria-label="推荐场地类型"><option v-for="t in quickTypes" :key="t" :value="t">{{typeLabels[t] || t}}</option></select>
    <button class="button secondary" :disabled="busy || !quickTypes.includes(selectedType)" @click="recommend"><AppIcon name="search" :size="16" />为我推荐</button></div>
  </div>
  <div v-if="summary && !error" class="lower">
    <section class="sheet"><header><h2>最近预约</h2><RouterLink class="home-link" to="/bookings">全部 <AppIcon name="chevron" :size="15" /></RouterLink></header>
      <p v-if="!recent.length">还没有预约记录，选一处场地开始吧。</p>
      <article class="line" v-for="r in recent" :key="r.reservationId">
        <RouterLink :to="'/bookings/'+r.reservationId"><strong>{{r.resourceName}}</strong>
          <small>{{formatDateTime(r.startTime)}} – {{time(r.endTime)}} · {{cancelReasonLabel(r.cancelReason) || stateLabels[r.status]}}</small></RouterLink>
        <button v-if="r.status==='COMPLETED'" class="button secondary" @click="prepare(r)">再约一次</button>
        <RouterLink v-else :to="'/bookings/'+r.reservationId">详情</RouterLink>
      </article>
    </section>
    <section class="sheet"><header><h2>预约信用</h2><RouterLink class="home-link" to="/profile">个人中心 <AppIcon name="chevron" :size="15" /></RouterLink></header>
      <p v-if="credit"><b>{{credit.score}}</b> 分 · {{credit.grade}}</p><small>近 30 天 · 按实际履约记录统计</small>
      <div class="line"><span>已完成 <b>{{summary.completed}}</b></span><span>违规 <b>{{summary.incidents.length}}</b></span></div>
      <details v-if="summary.incidents.length"><summary>查看违规明细</summary>
        <RouterLink v-for="i in summary.incidents" :key="i.reservationId+i.reason" :to="'/bookings/'+i.reservationId">
          <small>{{i.occurredAt.replace('T',' ').slice(0,16)}} · {{i.name}} · {{reasons[i.reason] || i.reason}}</small>
        </RouterLink>
      </details><p v-else>近期没有违规记录。</p>
    </section>
  </div>
  <dialog ref="dialog" aria-label="再约一次" @cancel="busy && $event.preventDefault()">
    <header><h2>{{quick?"为你推荐":"再约一次"}}</h2><button class="button secondary" :disabled="busy" @click="dialog?.close()">关闭</button></header>
    <p>{{quick?typeLabels[selectedType]:source?.name}}<span v-if="!rangeIssue"> · {{endMinute-start}} 分钟</span></p>
    <label v-if="source?.kind==='CLASSROOM' || source?.kind==='SPORTS'">预约日期
      <select v-model="nextDay" :disabled="busy" @change="refreshTimes(originalMinute)">
        <option :value="false">今天</option><option :value="true">明天</option>
      </select>
    </label>
    <p v-if="busy">正在处理…</p><p role="status">{{problem}}</p>
    <div class="time-fields">
      <label>开始时间<input v-model="exactTime" type="time" step="60" :disabled="busy"></label>
      <label>结束时间<input v-model="exactEnd" type="time" step="60" :disabled="busy"></label>
    </div>
    <p v-if="!busy && !problem && rangeIssue" role="status">{{rangeIssue}}</p>
    <p v-if="endMinute===1440">结束时间为次日 00:00。</p>
    <label v-if="needsApplicationReason" class="application-reason">
      教室申请理由 <span>必填，最多 100 字</span>
      <textarea v-model="applicationReason" rows="3" maxlength="200" required
        :disabled="busy" placeholder="说明预约教室的用途" />
      <small>{{ Array.from(applicationReason).length }} / 100</small>
    </label>
    <p v-if="start>=0 && start===preferredMinute">这个开始时间曾用于你已完成的同类预约。</p>
    <h3 v-if="!rangeIssue && !busy">本时段可约场地</h3>
    <p v-if="!rangeIssue && !busy && !choices.length">该时段无法连续使用，请换一个时间。</p>
    <div class="line" v-for="{s,reason} in choices" :key="s.id"><div>{{s.name}}<small>{{reason}} · {{s.location}}</small></div>
      <button class="button primary" :disabled="busy || !validApplicationReason" @click="submit(s)">确认预约</button></div>
    <RouterLink v-if="!busy" class="home-link" :to="{path:'/resources',query:{kind:source?.kind}}">查看同类场地 <AppIcon name="chevron" :size="15" /></RouterLink>
  </dialog>
</section>
</template>

<style scoped>
.time-fields{display:grid;grid-template-columns:repeat(auto-fit,minmax(125px,1fr));gap:14px;margin-block:6px 14px}
.time-fields label{display:grid;gap:6px;min-width:0}
.time-fields input{width:100%;min-width:0}
.application-reason{display:block;margin-top:14px}
.personal{display:grid;gap:20px;min-width:0;color:var(--text)}
h2,h3,p{margin:0}h2{font-size:21px}
header,.line{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.line{padding:15px 0}.line+.line{border-top:1px solid var(--border)}
.sheet,dialog,.tiles a{background:var(--surface);border:1px solid var(--border);border-radius:17px;color:var(--text);min-width:0}
.sheet,dialog{padding:clamp(16px,2vw,26px)}.agenda{background:linear-gradient(115deg,color-mix(in srgb,var(--accent) 12%,var(--surface)),var(--surface));padding-block:10px}
.tiles,.lower{display:grid;gap:16px;grid-template-columns:repeat(3,minmax(0,1fr))}
.tiles a{overflow:hidden;position:relative;display:block}.tiles :deep(.space-scene){position:relative;inset:auto;height:clamp(95px,10vw,160px);width:100%}
.tiles strong{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:13px}.tiles a:hover{border-color:var(--accent)}
.home-link{display:inline-flex;align-items:center;gap:5px}
.lower{grid-template-columns:1.8fr 1fr}small,p{display:block;color:var(--muted);font-size:14px;margin:6px 0}
b{color:var(--accent);font-size:26px;margin-left:6px}summary,header a,dialog>a{color:var(--accent);cursor:pointer}
dialog{width:min(94vw,560px);margin:auto;max-height:88dvh;overflow:auto}
.finder div{display:flex;align-items:center;gap:10px;flex-wrap:wrap}.finder select{width:auto;margin:0}.finder{padding:0}
dialog input,dialog textarea{color:inherit;background:var(--bg);padding:10px;border:1px solid var(--border);border-radius:10px}dialog textarea{display:block;width:100%;resize:vertical;margin-top:6px}dialog h3{margin-top:16px}dialog::backdrop{background:#0009}select{width:100%;padding:12px;margin:12px 0;background:var(--surface-raised);color:inherit;border:1px solid var(--border);border-radius:10px}
@media(max-width:820px){.tiles{grid-template-columns:1fr 1fr;gap:10px}.lower{grid-template-columns:1fr}.personal{gap:14px}}
</style>
