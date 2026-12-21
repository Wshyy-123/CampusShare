<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from "vue";
import type { Reservation } from "../types/api";
import { useCampus } from "../composables/useCampus";
import { authState } from "../stores/auth";
const props = defineProps<{ reservation: Reservation }>();
const emit = defineEmits<{ updated: [Reservation] }>();
const campus = useCampus();
const busy = ref(false);
import { request } from "../api/http";
import { localDate,formatDateTime } from "../utils/presentation";
import { useCurrentTime } from "../composables/useCurrentTime";
import { computed } from "vue";
const now=useCurrentTime();
const correctDay=computed(()=>localDate(new Date(props.reservation.startTime))===localDate(new Date(now.value)));
type BreakState = {state:string;deadline:string|null};
const pause=ref<BreakState>();
async function changeBreak(action:string) {
  if (busy.value || campus.isDemo) return;
  const current=props.reservation;
  const version=generation;
  error.value=message.value="";
  busy.value=true;
  try {
    const data=await request<BreakState>("/library/reservations/"+current.reservationId+"/break/"+action,{
      method:"POST",body:JSON.stringify({resourceId:current.resourceId,source:"CARD_SIMULATION"})
    });
    if(version!==generation)return;
    pause.value=data;
    if(data.state==="RELEASED"){
      message.value="暂离未刷卡出馆，已释放座位并记录违规。";
      emit("updated",await request<Reservation>("/reservations/"+current.reservationId));
      await campus.initialize(true);
    }
  } catch(e){error.value=e instanceof Error?e.message:"操作失败，请刷新";}
  finally {busy.value=false;}
}
const message = ref("");
const error = ref("");
let generation = 0;
watch([() => props.reservation.reservationId, () => authState.user?.id], () => {
  generation++;
  message.value = "";
  error.value = "";
});
onBeforeUnmount(() => {
  generation++;
});
watch(()=>[props.reservation.reservationId,props.reservation.status] as const,()=>{
  pause.value=undefined;
  if(props.reservation.status==="CHECKED_IN" && typeof window!=="undefined")void changeBreak("status");
},{immediate:true});
async function swipe(direction: "enter" | "leave") {
  if (busy.value || campus.isDemo) return;
  const version = generation;
  const current = props.reservation;
  busy.value = true;
  message.value = "";
  error.value = "";
  try {
    const payload = {
      resourceId: current.resourceId,
      source: "CARD_SIMULATION" as const,
    };
    const result =
      direction === "enter"
        ? await campus.enterLibrary(current.reservationId, payload)
        : await campus.leaveLibrary(current.reservationId, payload);
    if (version !== generation) return;
    if (result) {
      emit("updated", result);
      message.value =
        direction === "enter"
          ? "刷卡入场成功，已登记到馆时间。"
          : "刷卡离场成功，本次预约已结束，座位已释放。";
    } else error.value = campus.state.error || "刷卡未成功，请重新核验。";
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section class="card panel" aria-live="polite">
    <h2>图书馆模拟刷卡</h2>
    <p class="small">
      {{ reservation.resourceName }} · {{ reservation.unitLabel }}
    </p>
    <p class="small">
      请在预约当天、最晚到馆时间前刷卡。未签到可在截止前取消。正常离馆立即释放，暂离最多保留 60 分钟且不超过闭馆时间。
    </p>
    <p v-if="campus.isDemo" class="small">
      模拟刷卡需要连接后端，演示数据模式不会登记到馆。
    </p>
    <div class="card-actions">
      <button
        v-if="reservation.status === 'RESERVED'"
        class="button primary"
        :disabled="busy || campus.isDemo || !correctDay || (!!reservation.arrivalDeadline && Date.parse(reservation.arrivalDeadline)<=now)"
        @click="swipe('enter')"
      >
        模拟刷卡入场
      </button>
      <p v-if="reservation.status==='RESERVED' && !correctDay">请在预约当天入馆。</p>
      <template v-if="reservation.status==='CHECKED_IN'">
        <template v-if="!pause || pause.state==='INSIDE'">
          <button class="button primary" :disabled="!pause || busy || campus.isDemo" @click="swipe('leave')">模拟刷卡离场并释放</button>
          <button class="button secondary" :disabled="!pause || busy" @click="changeBreak('start')">临时离开</button>
        </template>
        <template v-else-if="pause?.deadline">
          <p>保留至 {{formatDateTime(pause.deadline)}}，超时释放并记录违规。</p>
          <template v-if="pause.state==='TEMP_LEAVE'">
            <button class="button primary" :disabled="busy" @click="changeBreak('exit')">暂离 · 刷卡出馆</button>
            <button class="button secondary" :disabled="busy" @click="changeBreak('return')">未刷卡出馆直接返回（释放并记违规）</button>
          </template>
          <button v-else class="button primary" :disabled="busy" @click="changeBreak('return')">模拟返回刷卡签到</button>
        </template>
        <button v-if="!pause && !busy" class="button secondary" @click="changeBreak('status')">刷新暂离状态</button>
      </template>
      <p v-if="reservation.status === 'COMPLETED'" class="small">
        本次使用已结束。
      </p>
      <p v-if="reservation.status === 'CANCELLED'" class="small">
        预约已取消，刷卡不能恢复。
      </p>
    </div>
    <p v-if="message" class="alert alert-success" role="status">
      {{ message }}
    </p>
    <p v-if="error" class="alert alert-warning" role="alert">{{ error }}</p>
  </section>
</template>
<style scoped>
.card-actions {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 16px;
}
</style>
