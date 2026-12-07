interface AttendanceRecord {
  resourceType?: string;
  status?: string;
  startTime?: string;
  endTime?: string;
  arrivalDeadline?: string | null;
  checkInAt?: string | null;
  checkOutAt?: string | null;
}
const venues = ["CLASSROOM", "SPORTS", "BADMINTON", "TABLE_TENNIS", "TENNIS"];

export function checkInDeadline(value: AttendanceRecord): string | null {
  if (value.resourceType === "DISCUSSION_ROOM") return null;
  const deadline = value.arrivalDeadline ? Date.parse(value.arrivalDeadline) : NaN;
  if (!venues.includes(value.resourceType ?? ""))
    return Number.isFinite(deadline) ? value.arrivalDeadline! : null;
  const start = value.startTime ? Date.parse(value.startTime) : NaN;
  const end = value.endTime ? Date.parse(value.endTime) : Infinity;
  const limit = Math.min(Number.isFinite(deadline) ? deadline : start + 15 * 60_000, end);
  return Number.isFinite(limit) ? new Date(limit).toISOString() : null;
}

export function attendanceHint(value: AttendanceRecord, now: number): string {
  if (value.resourceType === "DISCUSSION_ROOM") return "讨论室无需签到。";
  if (value.status === "CANCELLED") return "预约已取消，不能登记签到。";
  const sports = ["BADMINTON", "TABLE_TENNIS", "TENNIS"].includes(value.resourceType ?? "");
  if (value.status === "COMPLETED") return sports && value.checkInAt && !value.checkOutAt
    ? "预约已完成并释放，可扫码补记签退。" : "预约已完成，无需再次签到。";
  if (value.status === "CHECKED_IN") return sports
    ? "已签到，预约结束后自动释放；到结束时间后可扫码记录签退。"
    : "已签到，预约结束后自动完成并释放。";
  if (value.startTime && now < Date.parse(value.startTime))
    return "可提前查看地点码，到预约开始时间后扫码签到。";
  const deadline = checkInDeadline(value);
  return deadline && now >= Date.parse(deadline)
    ? "签到窗口已结束，请刷新查看预约状态。"
    : "请在签到截止时间之前扫描对应地点码，登记结果以服务端校验为准。";
}
