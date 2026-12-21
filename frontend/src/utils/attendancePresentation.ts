import { formatDateTime } from "./presentation";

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
const minute = 60_000;

export function venueCheckInOpensAt(value: AttendanceRecord): number | null {
  if (!venues.includes(value.resourceType ?? "")) return null;
  const start = Date.parse(value.startTime ?? "");
  return Number.isFinite(start) ? start - 5 * minute : null;
}

export function checkInDeadline(value: AttendanceRecord): string | null {
  if (value.resourceType === "DISCUSSION_ROOM" || value.status === "PENDING_APPROVAL") return null;
  const deadline = value.arrivalDeadline ? Date.parse(value.arrivalDeadline) : NaN;
  if (!venues.includes(value.resourceType ?? ""))
    return Number.isFinite(deadline) ? value.arrivalDeadline! : null;
  const start = value.startTime ? Date.parse(value.startTime) : NaN;
  const end = value.endTime ? Date.parse(value.endTime) : Infinity;
  const limit = Math.min(Number.isFinite(deadline) ? deadline : start + 15 * minute, end);
  return Number.isFinite(limit) ? new Date(limit).toISOString() : null;
}

export function canCheckInAtVenue(value: AttendanceRecord, now: number): boolean {
  const opensAt = venueCheckInOpensAt(value);
  const deadline = checkInDeadline(value);
  return value.status === "RESERVED" && opensAt !== null && now >= opensAt
    && deadline !== null && now <= Date.parse(deadline) && now < Date.parse(value.endTime ?? "");
}

export function attendanceHint(value: AttendanceRecord, now: number): string {
  if (value.resourceType === "DISCUSSION_ROOM") return "讨论室无需签到。";
  if (value.status === "PENDING_APPROVAL") return "教室预约通过管理员审批后才能签到。";
  if (value.status === "CANCELLED") return "预约已取消，不能登记签到。";
  const sports = ["BADMINTON", "TABLE_TENNIS", "TENNIS"].includes(value.resourceType ?? "");
  if (value.status === "COMPLETED") return sports && value.checkInAt && !value.checkOutAt
    ? "预约已完成并释放，可扫描现场地点码补记签退。" : "预约已完成，无需再次签到。";
  if (value.status === "CHECKED_IN") return sports
    ? "已签到，预约结束后自动释放。结束后可扫描现场地点码记录签退。"
    : "已签到，预约结束后自动完成并释放。";
  const opensAt = venueCheckInOpensAt(value);
  if (opensAt !== null && now < opensAt)
    return `请于 ${formatDateTime(new Date(opensAt).toISOString())} 起到场扫码签到。`;
  const deadline = checkInDeadline(value);
  return deadline && (now > Date.parse(deadline) || now >= Date.parse(value.endTime ?? ""))
    ? "签到窗口已结束，请刷新查看预约状态。"
    : "请在签到期限内扫描场地现场张贴的二维码。";
}
