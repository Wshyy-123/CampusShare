<script setup lang="ts">
import { computed } from "vue";
import { cancelReasonLabel, stateLabels } from "../utils/presentation";

const props = defineProps<{
  status: string;
  cancelReason?: string | null;
  resourceType?: string;
}>();

const label = computed(() => {
  if (props.status === "PENDING_APPROVAL") return stateLabels.PENDING_APPROVAL;
  if (props.cancelReason === "APPROVAL_REJECTED") return "已驳回";
  if (props.status === "RESERVED") {
    if (props.resourceType === "DISCUSSION_ROOM") return "已预约";
    if (props.resourceType === "LIBRARY_SEAT") return "已预约 · 待到馆";
    if (props.resourceType) return "已预约 · 待签到";
    return "已预约";
  }
  if (props.status === "CHECKED_IN") {
    return props.resourceType === "LIBRARY_SEAT" ? "已确认到馆" : stateLabels.CHECKED_IN;
  }
  if (props.status === "COMPLETED") return "已完成";
  if (props.status === "CANCELLED") {
    const reason = cancelReasonLabel(props.cancelReason);
    return reason ? `已取消 · ${reason}` : "已取消";
  }
  return props.status;
});

const badgeClass = computed(() => `badge status-${props.status === "PENDING_APPROVAL" ? "reserved" : props.status.toLowerCase()}`);
</script>

<template>
  <span :class="badgeClass">{{ label }}</span>
</template>
