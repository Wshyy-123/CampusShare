<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useCampus } from "../composables/useCampus";
import { useFavorites } from "../composables/useFavorites";
import { refreshReviewTasks } from "../composables/useReviewTasks";
import { authState } from "../stores/auth";
import { request, errorMessage } from "../api/http";
import { dateAfter, formatDateTime, kindLabels } from "../utils/presentation";
import AppIcon from "../components/common/AppIcon.vue";

type Case = {id:string;account:string;reservationId:string;resource:string;reason:string;occurredAt:string;
  explanation:string|null;decision:string|null;response:string|null;reviewer:string|null;reviewedAt:string|null};
type Data = {score:number;grade:string;violations:number;completed:number;suspendedUntil?:string|null;records:Case[]};
const reasons:Record<string,string>={MULTI_NO_SHOW:"多元空间签到人数不足",NO_SHOW:"未按时到馆",SPORTS_NO_SHOW:"体育未签到",NO_EXIT:"闭馆未签离",TEMP_NO_EXIT:"暂离未刷卡",TEMP_TIMEOUT:"暂离超时"};
const labels:Record<string,string>={PENDING:"待审核",APPROVED:"申诉通过 · 已撤销扣分",REJECTED:"未通过"};
const props = defineProps<{ reviewOnly?: boolean }>();
const admin = props.reviewOnly;
const campus=useCampus();
const {ids,toggle,pending,refresh}=useFavorites();
const legacy=ref<string[]>([]);
const importing=ref(false);
onMounted(()=>{
  if(admin || campus.isDemo) return;
  try {
    const value=JSON.parse(localStorage.getItem("campusshare:seats:"+authState.user?.id)??"[]");
    if(Array.isArray(value)) legacy.value=value.filter(id=>campus.state.resources.some(s=>s.kind==="LIBRARY_SEAT" && s.id===id));
  } catch { /* Local storage may be disabled. */ }
});
async function importLocal(){
  importing.value=true;
  try {
    for(const id of legacy.value) await request("/favorites/"+id,{method:"PUT"});
    legacy.value=[];
    await refresh();
  } catch(e){error.value=errorMessage(e);}
  finally{importing.value=false;}
}
const data=ref<Data>();
const error=ref("");
const loading=ref(false);
const message=ref("");
const filter=ref(props.reviewOnly ? "PENDING" : "ALL");
const query=ref("");
const favorites=computed(()=>ids.value.map(id=>({id,place:campus.state.resources.find(s=>s.id===id)})));
const tickets=computed(()=>data.value?.records.filter(r=>
  (filter.value==="ALL" || r.decision===filter.value) &&
  (r.account+" "+r.resource+" "+r.reservationId).includes(query.value.trim()))??[]);
const queue=computed(()=>data.value?.records.filter(r=>r.decision==="PENDING").length??0);
const modal=ref<HTMLDialogElement>();
const chosen=ref<Case>();
const text=ref("");
const verdict=ref("");
const failure=ref("");
const sending=ref(false);
function open(row:Case){
  chosen.value=row; text.value=""; verdict.value=""; failure.value=""; message.value="";
  modal.value?.showModal();
}
async function load(){
  if(campus.isDemo || loading.value) return;
  error.value=""; loading.value=true;
  try {data.value=await request<Data>(admin?"/admin/credit":"/credit");}
  catch(e){error.value=errorMessage(e);}
  finally{loading.value=false;}
}
onMounted(load);
async function send(){
  if(!chosen.value || !text.value.trim() || sending.value || (admin&&!verdict.value)) return;
  sending.value=true; failure.value="";
  try {
    const id=chosen.value.id;
    await request(admin?"/admin/credit/"+id+"/review":"/credit/"+id+"/appeal",{
      method:"POST",body:JSON.stringify({text:text.value.trim(),approve:admin?verdict.value==="yes":undefined})
    });
    if (admin) void refreshReviewTasks(true);
    modal.value?.close();
    message.value=admin?"审核结果已保存":"申诉已提交，请在此查看进度。";
    await load();
  }catch(e){failure.value=errorMessage(e);}
  finally{sending.value=false;}
}
</script>
<template>
<section class="member">
  <header v-if="!reviewOnly"><h1>个人中心</h1>
    <button v-if="!campus.isDemo" class="button secondary" :disabled="loading" @click="load();refresh()">刷新</button>
  </header>
  <p v-if="campus.isDemo">请在 API 模式登录查看真实记录。</p>
  <div v-if="error" class="actions">
    <p role="alert">{{error}}</p>
    <button v-if="reviewOnly" type="button" class="button secondary" :disabled="loading" @click="load">重试</button>
  </div>
  <p v-if="loading" role="status">正在同步…</p>
  <template v-if="data && !error">
    <template v-if="!admin">
      <div class="stats"><div>预约信用 · {{data.grade}}<b>{{data.score}} 分</b></div>
        <div>正常完成<b>{{data.completed}} 次</b></div><div>有效违规<b>{{data.violations}} 次</b></div>
        <div>待审核申诉<b>{{queue}} 条</b></div></div>
      <p v-if="data.suspendedUntil" class="alert alert-warning">
        预约权限已暂停，将于 {{formatDateTime(data.suspendedUntil)}} 恢复。
      </p>
      <details><summary>预约信用规则</summary>
        <p>按近 30 天记录计算，满分 100 分。每次有效违规扣 5 分，正常完成一次加 2 分，申诉通过后撤销对应扣分。</p>
        <p>违规后为 75～84 分，暂停新预约 3 天。低于 75 分，暂停 7 天。期满自动恢复。</p>
        <p>90 分起为优秀，80 分起为良好，60 分起为一般，低于 60 分为需改善。</p>
      </details>
      <section class="box"><header><h2>我的收藏 · {{favorites.length}}</h2><RouterLink class="text-link" to="/resources">发现空间 <AppIcon name="chevron" :size="15" /></RouterLink></header>
        <button v-if="legacy.some(id=>!ids.includes(id))" class="button secondary" :disabled="importing" @click="importLocal">导入本机旧版座位收藏</button>
        <article v-for="{id,place} in favorites" :key="id">
          <div><strong>{{place?.name || "已下架资源 #"+id}}</strong><small v-if="place">{{kindLabels[place.kind]}} · {{place.location}}</small></div>
          <div class="actions"><RouterLink v-if="place && !place.disabled" class="text-link" :to="place.kind==='DISCUSSION_ROOM'?{path:'/resources',query:{kind:'DISCUSSION_ROOM',room:id}}:place.kind==='LIBRARY_SEAT'?{path:'/resources',query:{seat:id}}:'/resources/'+id+'/reserve'">去预约 <AppIcon name="chevron" :size="15" /></RouterLink>
            <button class="button secondary" :disabled="pending" @click="toggle(id)">取消收藏</button></div>
        </article>
      </section>
    </template>
    <section class="box">
      <header><h2>{{admin?"违规与申诉管理":"违规与申诉记录"}}</h2>
        <div class="actions"><input v-if="admin" v-model="query" placeholder="账号、场地或预约号" aria-label="查询违规记录">
          <select v-model="filter" aria-label="申诉状态"><option value="ALL">全部记录</option><option value="PENDING">待审核</option><option value="APPROVED">已通过</option><option value="REJECTED">未通过</option></select>
          <button v-if="reviewOnly" type="button" class="button secondary" :disabled="loading" @click="load">刷新</button>
        </div>
      </header>
      <p role="status">{{message}}</p>
      <p v-if="!tickets.length">没有符合条件的记录。</p>
      <article v-for="r in tickets" :key="r.id">
        <div><strong>{{r.resource}} · {{reasons[r.reason] || r.reason}}</strong>
          <small>{{admin?r.account+" · ":""}}{{r.occurredAt.replace("T"," ").slice(0,16)}} · 预约 #{{r.reservationId}}</small>
          <small v-if="r.occurredAt.slice(0,10)<dateAfter(-29)">已超出 30 天计分期，不影响当前分数</small>
          <p v-if="r.explanation">申诉说明　{{r.explanation}}</p>
          <p v-if="r.response">处理意见　{{r.response}} <small>{{r.reviewer}} · {{r.reviewedAt?.replace("T"," ").slice(0,16)}}</small></p>
        </div>
        <div class="actions"><span>{{r.decision?labels[r.decision]:"未申诉"}}</span>
          <button v-if="admin?r.decision==='PENDING':!r.decision" class="button secondary" @click="open(r)">{{admin?"审核":"提交申诉"}}</button></div>
      </article>
    </section>
  </template>
  <dialog ref="modal" aria-label="预约申诉" @cancel="sending && $event.preventDefault()">
    <form @submit.prevent="send">
      <h2>{{admin?"审核申诉":"提交申诉"}}</h2>
      <p>{{chosen?.resource}} · 预约 #{{chosen?.reservationId}}</p>
      <p v-if="admin">{{chosen?.explanation}}</p>
      <select v-if="admin" v-model="verdict" required aria-label="审核结果"><option value="">选择审核结果</option><option value="yes">通过并撤销扣分</option><option value="no">不通过</option></select>
      <label>{{admin?"审核意见":"申诉原因"}}<textarea v-model="text" required maxlength="500" rows="4"></textarea></label>
      <small>每条记录仅可{{admin?"审核":"申诉"}}一次，提交后无法修改。</small><p role="alert">{{failure}}</p>
      <div class="actions"><button type="button" class="button secondary" :disabled="sending" @click="modal?.close()">返回</button>
      <button class="button primary" :disabled="sending || !text.trim() || (admin&&!verdict)">确认提交</button></div>
    </form>
  </dialog>
</section>
</template>
<style scoped>
.member,form{display:grid;gap:20px;min-width:0;overflow-wrap:anywhere}
h1,h2,p{margin:0}h1{font-size:34px}h2{font-size:20px}p{margin-top:8px}
header,article,.actions{display:flex;gap:12px;align-items:center;justify-content:space-between;flex-wrap:wrap}
article{border-top:1px solid var(--border);padding:18px 0}article>div:first-child{flex:1;min-width:min(240px,100%)}
.stats{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:14px}
.stats>*,.box,dialog{border:1px solid var(--border);border-radius:16px;padding:clamp(14px,2vw,24px);background:var(--surface);text-align:left;color:var(--text);min-width:0}
.stats>*:first-child{background:color-mix(in srgb,var(--accent) 12%,var(--surface))}
b{display:block;margin-top:12px;font-size:clamp(24px,3vw,34px);color:var(--accent)}
small,p{display:block;color:var(--muted)}small{margin-top:5px}
summary,.actions a,header a{cursor:pointer;color:var(--accent)}
.box header{margin-bottom:18px}
input,select,textarea{max-width:100%;padding:10px;border-radius:10px;border:1px solid var(--border);background:var(--bg);color:var(--text);font:inherit}
textarea{display:block;width:100%}dialog{width:min(480px,94vw);margin:auto}dialog::backdrop{background:#0009}
@media(max-width:800px){.stats{grid-template-columns:1fr 1fr}.actions{max-width:100%}}
</style>
