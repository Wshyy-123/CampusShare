import { roomRules } from "./librarySpaces";
export const kindLabels = {
  LIBRARY_SEAT: "图书馆座位",
  CLASSROOM: "空闲教室",
  SPORTS: "体育场所",
  DISCUSSION_ROOM: "多元空间",
};
export const stateLabels = {
  RESERVED: "待签到",
  CHECKED_IN: "使用中",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
};

const cancellationLabels: Record<string, string> = {
  REVIEW_REJECTED:"审核未通过", REVIEW_EXPIRED:"审核超时",
  USER_CANCEL: "本人取消",
  NO_SHOW: "未到超时",
  RESOURCE_DISABLED: "资源停用",
  COURSE_CONFLICT: "课程冲突",
};

export function cancelReasonLabel(reason: string | null | undefined): string | undefined {
  return reason && Object.hasOwn(cancellationLabels, reason) ? cancellationLabels[reason] : undefined;
}

export function localDate(date = new Date()): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Shanghai",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(date);
  const value = (type: string) =>
    parts.find((part) => part.type === type)?.value ?? "";
  return `${value("year")}-${value("month")}-${value("day")}`;
}

export function formatHour(hour: number): string {
  const minutes = Math.round(hour * 60);
  return `${String(Math.floor(minutes / 60)).padStart(2, "0")}:${String(minutes % 60).padStart(2, "0")}`;
}

export function dateAfter(days: number): string {
  return localDate(
    new Date(Date.parse(`${localDate()}T12:00:00+08:00`) + days * 86400000),
  );
}
export function formatDateTime(iso: string): string {
  const date = localDate(new Date(iso));
  const minutes =
    (Date.parse(iso) - Date.parse(`${date}T00:00:00+08:00`)) / 60000;
  return `${date} ${formatHour(minutes / 60)}`;
}

export const rules = {
  DISCUSSION_ROOM: [
    "在图书馆的多元空间预约中查看审核及签到人数，开始前后 15 分钟签到。",
    "已达到最低签到人数，到期自动释放。",
  ],
  LIBRARY_SEAT: [
    "按详情截止时间刷卡入馆，次日预约须在次日 08:00 前入馆。",
    "签到截止前未签到可取消。暂离保留 60 分钟，正常刷卡离场立即释放。",
  ],
  CLASSROOM: [
    "预约账户扫描对应教室码签到。",
    "开始后 15 分钟未签到取消释放；预约结束自动完成。",
  ],
  SPORTS: [
    "预约账户扫描对应球桌或场地码签到。",
    "开始后 15 分钟未签到取消释放并记录违规；预约结束自动完成。",
  ],
};

export function resourceTypeLabel(type: string): string {
  if(roomRules[type])return roomRules[type].label;
  return (
    (
      {
        LIBRARY_SEAT: "图书馆座位",
        CLASSROOM: "教室",
        BADMINTON: "羽毛球场",
        TABLE_TENNIS: "乒乓球台",
        TENNIS: "网球场",
        DISCUSSION_ROOM: "讨论室",
      } as Record<string, string>
    )[type] ?? type
  );
}
