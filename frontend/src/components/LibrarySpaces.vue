<script setup lang="ts">
import {computed,onMounted,ref,watch} from "vue";
import {useRoute,useRouter} from "vue-router";
import QRCode from "qrcode";
import type {Space} from "../types/campus";
import {useCampus,notify} from "../composables/useCampus";
import {useFavorites} from "../composables/useFavorites";
import {useCurrentTime} from "../composables/useCurrentTime";
import {roomRules} from "../utils/librarySpaces";
import {localDate,formatHour,stateLabels,formatDateTime} from "../utils/presentation";
import {slotStart} from "../utils/bookingTime";
import {request,errorMessage} from "../api/http";
import {reservationsApi} from "../api/reservations";
import {resourcesApi} from "../api/resources";

const props=defineProps<{rooms:Space[];keyword:string;admin:boolean}>();
type Entry={id:string;resourceId:string;name:string;type:string;begin:string;finish:string;
 state:keyof typeof stateLabels;review:string;note?:string;required:number;arrived:number;signed:boolean;owner:boolean};
const route=useRoute(),router=useRouter(),campus=useCampus();
const {ids,toggle,pending: savingFavorite}=useFavorites();
const now=useCurrentTime();
const today=computed(()=>localDate(new Date(now.value)));
const tomorrow=computed(()=>localDate(new Date(now.value+86400000)));
const items=ref<Entry[]>([]);
const until=ref("");
const error=ref("");
const busy=ref(false);
const modal=ref<HTMLDialogElement>();
const room=ref<Space>();
const rule=computed(()=>roomRules[room.value?.resourceType??""]);
const day=ref(today.value),start=ref(-1),duration=ref(60);
const people=ref(""),proof=ref(""),note=ref(""),image=ref("");
const reviewing=ref<Entry>();
const panel=ref("apply");
const codeUrl=ref("");
const periods=ref<{startTime:string;endTime:string}[]>([]);
const loading=ref(false);
const warning=ref("");
const filter=ref("研讨间");
const types=["研讨间","职达空间","静音舱"];
const typeOf=(s:Space)=>s.resourceType==="CAREER_ROOM"?"职达空间":s.resourceType?.endsWith("POD")?"静音舱":"研讨间";
const visible=computed(()=>props.rooms.filter(s=>typeOf(s)===filter.value &&
  (s.name+s.location+s.code).toLowerCase().includes(props.keyword.trim().toLowerCase())));
const allowed=computed(()=>{
 const r=rule.value;
 if(!r)return [];
 const result:number[]=[];
 for(let m=r.open;m+duration.value<=r.close;m+=5){
   const from=slotStart(day.value,m/60);
   if(from>=now.value && periods.value.some(p=>Date.parse(p.startTime)<=from && Date.parse(p.endTime)>=from+duration.value*60000)) result.push(m);
 }
 return result;
});
let version=0;
async function loadPeriods(){
 const seq=++version;
 start.value=-1; periods.value=[]; warning.value="";
 if(!room.value)return;
 loading.value=true;
 try {
   const result=await resourcesApi.availability(room.value.id,day.value);
   if(seq===version)periods.value=result.availablePeriods;
 }catch(e){if(seq===version)warning.value=errorMessage(e);}
 finally{if(seq===version)loading.value=false;}
}
watch(day,loadPeriods);
watch(duration,()=>start.value=-1);
async function refresh(){
 if(campus.isDemo)return;
 const result=await request<{items:Entry[];until:string}>("/library/spaces");
 items.value=result.items;
 until.value=result.until;
}
async function perform(fn:()=>Promise<void>){
 if(busy.value)return;
 busy.value=true; error.value=warning.value="";
 try{await fn();await refresh();}
 catch(e){if(modal.value?.open)warning.value=errorMessage(e);else error.value=errorMessage(e);}
 finally{busy.value=false;}
}
function open(s:Space){
 room.value=s;filter.value=typeOf(s);
 duration.value=rule.value?.durations[0]??60;
 day.value=today.value;people.value=proof.value=warning.value="";
 panel.value="apply";modal.value?.showModal();void loadPeriods();
}
async function upload(event:Event){
 const input=event.target as HTMLInputElement;
 proof.value="";warning.value="";
 const file=input.files?.[0];
 if(!file)return;
 if(file.size>1048576 || !["image/jpeg","image/png"].includes(file.type)){
   warning.value="请上传不超过 1 MB 的 JPG 或 PNG 图片";input.value="";return;
 }
 const reader=new FileReader();
 reader.onload=()=>{if(input.files?.[0]===file && modal.value?.open)proof.value=String(reader.result).split(",")[1]??"";};
 reader.readAsDataURL(file);
}
let key="",requestId="";
async function submit(){
 const s=room.value;
 if(!s || !allowed.value.includes(start.value))return;
 const from=slotStart(day.value,start.value/60);
 const attendees=people.value.split(/[，,、;； ]+/).filter(Boolean);
 const next=JSON.stringify([s.id,from,duration.value,attendees]);
 if(next!==key){key=next;requestId=crypto.randomUUID();}
 await perform(async()=>{
   await reservationsApi.create({resourceId:s.id,startTime:new Date(from).toISOString(),
     endTime:new Date(from+duration.value*60000).toISOString(),attendees,proof:proof.value||undefined,clientRequestId:requestId});
   key="";modal.value?.close();
   notify(s.resourceType==="CAREER_ROOM"?"申请已提交，等待审核":"预约成功");
   await campus.loadBookings();
 });
}
function arrive(r:Entry,qr=false){
 return perform(async()=>{
   await request("/library/spaces/"+r.id+"/attend",{method:"POST",body:JSON.stringify({resourceId:r.resourceId,source:qr?"QR":"CARD_SIMULATION"})});
   notify("签到已登记");await campus.loadBookings();
 });
}
function cancel(r:Entry){
 return perform(async()=>{await reservationsApi.cancel(r.id);await campus.loadBookings();notify("已取消并释放");});
}
async function showCode(s:Space){
 await perform(async()=>{
   const url=new URL("/resources",import.meta.env.VITE_PUBLIC_BASE_URL||window.location.origin);
   url.searchParams.set("kind","DISCUSSION_ROOM");url.searchParams.set("booth",s.id);
   codeUrl.value=url.href;
   image.value=await QRCode.toDataURL(url.href,{width:300,margin:3});
   room.value=s;panel.value="code";modal.value?.showModal();
 });
}
function inspect(r:Entry){
 return perform(async()=>{
   image.value=await request<string>("/admin/library/spaces/"+r.id+"/proof");
   note.value="";reviewing.value=r;panel.value="review";modal.value?.showModal();
 });
}
function review(approve:boolean){
 return perform(async()=>{
   await request("/admin/library/spaces/"+reviewing.value!.id+"/review",{method:"POST",body:JSON.stringify({approve,note:note.value})});
   modal.value?.close();notify("审核结果已保存");
 });
}
const when=(v:string)=>Date.parse(v+"+08:00");
const canSign=(r:Entry)=>!r.signed && r.review==="APPROVED" && ["RESERVED","CHECKED_IN"].includes(r.state)
  && Math.abs(now.value-when(r.begin))<=900000 && now.value<when(r.begin)+900000;
onMounted(async()=>{
 if(campus.isDemo)return;
 await perform(async()=>{});
 const s=props.rooms.find(x=>x.id===route.query.room);
 if(s && !props.admin && !s.disabled && roomRules[s.resourceType??""]) open(s);
 if(route.query.booth && !props.admin){
   const r=items.value.find(x=>x.type==="QUIET_POD" && x.resourceId===route.query.booth && canSign(x));
   if(r)await arrive(r,true);else error.value="没有匹配该静音舱的可签到预约";
   void router.replace({path:"/resources",query:{kind:"DISCUSSION_ROOM"}});
 }
});
</script>
<template>
<section class="multi">
  <div class="row"><div class="actions">
    <button v-for="t in types" :key="t" :aria-pressed="filter===t" class="button" :class="filter===t?'primary':'secondary'" @click="filter=t">{{t}}</button>
  </div><button class="button secondary" :disabled="busy" @click="perform(async()=>{})">刷新</button></div>
  <p v-if="campus.isDemo">请登录 API 模式使用多元空间。</p>
  <p v-if="error" role="alert">{{error}}</p>
  <p v-if="until">多元空间暂停预约至 {{formatDateTime(until)}}，其他资源不受影响。</p>
  <div class="rooms">
    <article v-for="s in visible" :key="s.id">
      <small>{{s.location}} · {{s.code}}</small><h3>{{s.name}}</h3>
      <template v-if="roomRules[s.resourceType??'']">
        <p>{{roomRules[s.resourceType!]!.label}} · 至少 {{roomRules[s.resourceType!]!.min}} 人签到</p>
        <p>{{formatHour(roomRules[s.resourceType!]!.open/60)}} – {{formatHour(roomRules[s.resourceType!]!.close/60)}}</p>
        <div class="actions" v-if="!admin">
          <button class="button primary" :disabled="campus.isDemo||s.disabled||!!until" @click="open(s)">{{s.disabled?'已停用':'选择时段'}}</button>
          <button v-if="!campus.isDemo" type="button" class="button secondary"
            :aria-label="`收藏 ${s.name}`" :aria-pressed="ids.includes(s.id)"
            :disabled="savingFavorite" @click="toggle(s.id)">
            {{ ids.includes(s.id) ? "已收藏" : "收藏" }}
          </button>
        </div>
        <button v-else-if="s.resourceType==='QUIET_POD'" class="button secondary" @click="showCode(s)">查看地点码</button>
      </template>
      <p v-else>尚未配置人数规则</p>
    </article>
  </div>
  <p v-if="!visible.length">没有匹配的场地</p>
  <details v-if="!admin"><summary>预约与签到规则</summary>
    <p>今明两天可约，每个使用日限申请一次。开始前后 15 分钟签到，提前签到须场地无人占用。未达最低人数时可在开始后 15 分钟截止前取消。</p>
    <p>逾期人数不足，记申请人违约一次。每累计 3 次暂停多元空间预约 7 天。职达空间审核时段为 08:30–12:00、14:30–18:00，请提前申请。</p>
  </details>
  <h2>{{admin?"职达空间审核":"我的申请与受邀签到"}}</h2>
  <p v-if="!items.length">{{admin?"暂无待审核申请":"暂无申请或邀请"}}</p>
  <article v-for="r in items" :key="r.id">
    <div class="row"><strong>{{r.name}} · {{r.begin.slice(0,16).replace("T"," ")}} – {{r.finish.slice(11,16)}}</strong>
      <span>{{r.state==="CANCELLED"?"已取消":r.review==="PENDING"?"待审核":r.state==="RESERVED"?"待签到":stateLabels[r.state]}}</span></div>
    <p v-if="r.review==='PENDING' && !admin && r.state==='RESERVED'">职达空间等待管理员审核，通过后方可签到。</p>
    <p v-if="r.note">审核意见　{{r.note}}</p>
    <button v-if="admin" class="button secondary" @click="inspect(r)">查看通知与审核</button>
    <div v-else class="actions">
      <span>{{r.owner?'申请人':'受邀人'}} · 已到 {{r.arrived}} 人，最低 {{r.required}} 人</span>
      <span v-if="r.signed">本人已签到</span>
      <button v-else-if="canSign(r) && r.type!=='QUIET_POD'" class="button primary" :disabled="busy" @click="arrive(r)">模拟刷卡签到</button>
      <span v-else-if="canSign(r)">请扫描单人静音舱地点码</span>
      <button v-if="r.owner && r.state==='RESERVED' && now<when(r.begin)+900000" class="button secondary" :disabled="busy" @click="cancel(r)">取消预约</button>
    </div>
  </article>
  <dialog ref="modal" @close="image=proof=''" @cancel="busy && $event.preventDefault()">
    <div class="row"><h2>{{panel==='review'?'审核申请':room?.name}}</h2><button class="button secondary" :disabled="busy" @click="modal?.close()">关闭</button></div>
    <form v-if="panel==='apply' && rule" @submit.prevent="submit">
      <p>{{rule.label}} · 含本人至少 {{rule.min}} 人签到</p>
      <p v-if="room?.resourceType==='CAREER_ROOM'">提交后等待管理员审核，未通过或逾期未审将释放场地，不记违约。</p>
      <div class="actions"><label>日期<select v-model="day"><option :value="today">今天 {{today}}</option><option :value="tomorrow">明天 {{tomorrow}}</option></select></label>
      <label>使用时长<select v-model="duration"><option v-for="n in rule.durations" :key="n" :value="n">{{n}} 分钟</option></select></label></div>
      <label>可约时段<select v-model="start" required><option :value="-1">{{loading?"查询中…":allowed.length?"请选择":"暂无可约时间"}}</option>
      <option v-for="m in allowed" :key="m" :value="m">{{formatHour(m/60)}} – {{formatHour((m+duration)/60)}}</option></select></label>
      <label v-if="rule.cap>1">其他参与人账号（不含本人）<input v-model.trim="people" placeholder="多个账号用逗号隔开" required></label>
      <label v-if="room?.resourceType==='CAREER_ROOM'">面试通知截图（姓名、时间、单位，最多 1 MB）<input type="file" accept="image/png,image/jpeg" required @change="upload"></label>
      <button class="button primary" :disabled="busy||!allowed.includes(start)||!!until||(room?.resourceType==='CAREER_ROOM'&&!proof)">{{room?.resourceType==='CAREER_ROOM'?'提交审核':'确认预约'}}</button>
    </form>
    <img v-else :src="image" :alt="panel==='code'?'地点二维码':'面试通知'">
    <p v-if="panel==='code'">扫码后使用预约账号签到。<a :href="codeUrl">打开地点链接</a>
      <span v-if="codeUrl.includes('127.0.0.1') || codeUrl.includes('localhost')"> 当前为本机地址，手机扫码需要部署可访问的服务。</span>
    </p>
    <template v-if="panel==='review'">
      <p>{{reviewing?.name}} · {{reviewing?.begin.replace('T',' ')}}</p>
      <label>审核意见<input v-model.trim="note" maxlength="300"></label>
      <div class="actions"><button class="button primary" :disabled="!note||busy" @click="review(true)">通过申请</button>
      <button class="button secondary" :disabled="!note||busy" @click="review(false)">驳回申请</button></div>
    </template>
    <p v-if="warning" role="alert">{{warning}}</p>
  </dialog>
</section>
</template>
<style scoped>
.multi,form,label{display:grid;gap:14px;min-width:0}
.rooms{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(270px,100%),1fr));gap:16px}
.row,.actions{display:flex;align-items:center;gap:10px;flex-wrap:wrap}.row{justify-content:space-between}
article,dialog{background:var(--surface);color:var(--text);border:1px solid var(--border);border-radius:16px;padding:20px;overflow-wrap:anywhere}
dialog{width:min(520px,94vw);max-height:88dvh;margin:auto;overflow:auto}dialog::backdrop{background:#0009}
img{display:block;max-width:100%;margin:12px auto}
h2,h3{margin:0;font-size:20px}p,small{color:var(--muted);margin:6px 0}summary{cursor:pointer;color:var(--accent)}
article .actions,dialog .actions,form{margin-top:12px}input,select{min-width:0;max-width:100%;padding:10px;background:var(--bg);color:inherit;border:1px solid var(--border);border-radius:10px}
label{gap:4px;flex:1 1 160px}
</style>
