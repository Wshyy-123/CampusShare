// 前端展示模型；SPORTS 是界面分组，不替代后端具体资源类型。
export type SpaceKind =
  "LIBRARY_SEAT" | "CLASSROOM" | "SPORTS" | "DISCUSSION_ROOM";
export type BookingState =
  "PENDING_APPROVAL" | "RESERVED" | "CHECKED_IN" | "COMPLETED" | "CANCELLED";
export interface Space {
  id: string;
  name: string;
  code: string;
  kind: SpaceKind;
  resourceType?: string;
  location: string;
  building?: string;
  area?: string;
  floor?: number;
  capacity?: number;
  tags: string[];
  open: number;
  close: number;
  disabled?: boolean;
  variant: number;
}
export interface Occupancy {
  id: string;
  resourceId: string;
  date: string;
  start: number;
  end: number;
  kind: "TEACHING" | "EXTERNAL" | "MAINTENANCE";
  note: string;
}
export interface Booking {
  id: string;
  resourceId: string;
  date: string;
  start: number;
  end: number;
  state: BookingState;
  createdAt?: string;
  applicationReason?: string | null;
  reviewReason?: string | null;
  startTime?: string;
  endTime?: string;
  arrivalDeadline?: string | null;
  cancelReason?: string | null;
}
