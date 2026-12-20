<script setup lang="ts">
import { computed } from "vue";
import { slotStart } from "../utils/bookingTime";
import { formatHour } from "../utils/presentation";
import { pickTimelineRange, timelineSegments } from "../utils/bookingTimeline";
import type { TimelineRange, TimelineSegment } from "../utils/bookingTimeline";

const props = defineProps<{
  date: string;
  now: number;
  available: readonly TimelineRange[];
  blocks: readonly TimelineRange[];
  selected?: TimelineRange | null;
  disabled?: boolean;
  interactive?: boolean;
}>();
const emit = defineEmits<{ select: [range: TimelineRange] }>();
const segments = computed(() => timelineSegments(
  props.available,
  props.blocks,
  (props.now - slotStart(props.date, 0)) / 3_600_000,
  !!props.disabled,
));
const labels = {
  past: "已过时",
  occupied: "已占用",
  closed: "未开放",
  free: "可预约",
  selection: "本次选择",
} as const;
function segmentLabel(segment: TimelineSegment) {
  return `${formatHour(segment.start)}–${formatHour(segment.end)} ${labels[segment.style]}`;
}

function select(event: MouseEvent, segment: TimelineRange) {
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect();
  const fraction = event.detail && rect.width
    ? Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width))
    : 0;
  const range = pickTimelineRange(segment, fraction);
  if (range) emit("select", range);
}

function trackPosition(range: TimelineRange) {
  return {
    left: `${range.start / 24 * 100}%`,
    width: `${(range.end - range.start) / 24 * 100}%`,
  };
}
</script>

<template>
  <div class="booking-timeline">
    <div class="booking-track" role="group" aria-label="当日预约时间条，零点至二十四点">
      <template v-for="segment in segments" :key="segment.start">
        <button
          v-if="interactive && segment.style === 'free' && pickTimelineRange(segment, 0)"
          type="button"
          class="booking-segment"
          :class="segment.style"
          :style="trackPosition(segment)"
          :title="segmentLabel(segment)"
          :aria-label="`选择时段，${segmentLabel(segment)}`"
          @click="select($event, segment)"
        />
        <span v-else class="booking-segment" :class="segment.style"
          :style="trackPosition(segment)" :title="segmentLabel(segment)"
          role="img" :aria-label="segmentLabel(segment)" />
      </template>
      <span v-if="selected" class="booking-segment selection"
        :style="trackPosition(selected)" aria-hidden="true" />
    </div>
    <div class="booking-ticks" aria-hidden="true">
      <span v-for="hour in [0, 4, 8, 12, 16, 20, 24]" :key="hour">{{ formatHour(hour) }}</span>
    </div>
    <div class="booking-legend" aria-label="时间条颜色说明">
      <span v-for="(label, style) in labels" :key="style">
        <i :class="style" aria-hidden="true" />{{ label }}
      </span>
    </div>
    <p class="booking-selection" aria-live="polite">
      <template v-if="selected">
        本次选择 {{ formatHour(selected.start) }}–{{ formatHour(selected.end) }}
      </template>
    </p>
  </div>
</template>

<style scoped>
.booking-timeline {
  --past: #626964;
  --occupied: #a97640;
  --closed: #303934;
  --free: #316f59;
  --selection: #c4e49b;
  min-width: 0;
}
:global(:root[data-theme="light"]) .booking-timeline {
  --past: #a4aaa6;
  --occupied: #e2b270;
  --closed: #e3e8e4;
  --free: #add6c1;
  --selection: #3a7a35;
}
.booking-track {
  position: relative;
  height: 38px;
  isolation: isolate;
  background: var(--closed);
  border: 1px solid var(--border);
  border-radius: 8px;
  overflow: hidden;
}
.booking-segment {
  position: absolute;
  inset-block: 0;
  background: var(--segment-color);
  border: 0;
  padding: 0;
  border-radius: 0;
}
button.booking-segment:hover,
button.booking-segment:focus-visible {
  box-shadow: inset 0 0 0 2px var(--text);
  outline: 0;
}
button.booking-segment:active { transform: none; }
.past { --segment-color: var(--past); }
.occupied { --segment-color: var(--occupied); }
.closed { --segment-color: var(--closed); }
.free { --segment-color: var(--free); }
.selection { --segment-color: var(--selection); }
.booking-segment.selection {
  inset-block: 3px;
  border: 1px solid var(--text);
  border-radius: 3px;
  pointer-events: none;
}
.booking-ticks,
.booking-legend {
  display: flex;
  color: var(--muted);
  font-size: 12px;
  margin-top: 8px;
}
.booking-ticks { justify-content: space-between; font-variant-numeric: tabular-nums; }
.booking-legend { flex-wrap: wrap; gap: 5px 12px; }
.booking-legend span { display: inline-flex; align-items: center; gap: 5px; }
.booking-legend i {
  width: 10px;
  height: 10px;
  border: 1px solid var(--border);
  border-radius: 2px;
  background: var(--segment-color);
}
.booking-selection { color: var(--text); margin: 8px 0 0; font-size: 13px; }
.booking-selection:empty { margin: 0; }
</style>
