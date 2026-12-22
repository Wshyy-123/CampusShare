import type { ScheduleType } from "../types/api";

export const typeLabels: Record<ScheduleType, string> = {
  OPEN: "开放时间",
  TEACHING: "教学占用",
  EXAM: "考试占用",
  ACTIVITY: "活动占用",
  OTHER: "其他占用",
  EXTERNAL: "外部占用",
  DISABLED: "停用维护",
};

export function blockLabel(type: string) {
  if (type === "SPORTS" || type === "SPORTS_OCCUPANCY") return typeLabels.EXTERNAL;
  return Object.hasOwn(typeLabels, type) ? typeLabels[type as ScheduleType] : "已占用";
}
