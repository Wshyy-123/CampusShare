export interface TimelineRange {
  start: number;
  end: number;
}

export interface TimelineSegment extends TimelineRange {
  style: "past" | "occupied" | "closed" | "free";
}

export function timelineSegments(
  available: readonly TimelineRange[],
  blocks: readonly TimelineRange[],
  pastUntil: number,
  disabled: boolean,
): TimelineSegment[] {
  const clamp = (hour: number) => Math.min(24, Math.max(0, hour));
  const edges = new Set([0, 24, clamp(pastUntil)]);
  for (const { start, end } of [...available, ...blocks]) {
    if (Number.isFinite(start) && Number.isFinite(end) && start < end) {
      edges.add(clamp(start));
      edges.add(clamp(end));
    }
  }
  const hours = [...edges].sort((a, b) => a - b);
  const segments: TimelineSegment[] = [];
  for (let i = 1; i < hours.length; i++) {
    const start = hours[i - 1]!;
    const end = hours[i]!;
    let style: TimelineSegment["style"] = "closed";
    if (start < pastUntil) {
      style = "past";
    } else if (!disabled) {
      if (blocks.some((block) => block.start < end && start < block.end)) {
        style = "occupied";
      } else if (available.some((range) => range.start <= start && end <= range.end)) {
        style = "free";
      }
    }
    const previous = segments.at(-1);
    if (previous && previous.style === style) {
      previous.end = end;
    } else {
      segments.push({ start, end, style });
    }
  }
  return segments;
}

/** Select a whole-minute start and up to one hour within a continuous free interval. */
export function pickTimelineRange(segment: TimelineRange, fraction: number): TimelineRange | null {
  const first = Math.ceil(segment.start * 60 - 1e-8);
  const end = Math.floor(segment.end * 60 + 1e-8);
  if (first >= end) return null;
  const position = segment.start + fraction * (segment.end - segment.start);
  const start = Math.max(first, Math.min(end - 1, Math.round(position * 12) * 5));
  return { start: start / 60, end: Math.min(end, start + 60) / 60 };
}
