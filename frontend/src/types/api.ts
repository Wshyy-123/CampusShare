export interface ApiResponse<T> {
  code: string;
  message: string;
  data: T;
  requestId: string;
}

export interface PageData<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

export interface CurrentUser {
  id: string;
  account: string;
  displayName: string;
  role: string;
}

export interface Resource {
  resourceId: string;
  name: string;
  location: string;
  resourceType: string;
  unitLabel: string;
  enabled: boolean;
  building?: string | null;
  area?: string | null;
  floor?: number | null;
}

export interface Interval {
  startTime: string;
  endTime: string;
}

export interface Block extends Interval {
  blockType: string;
  reason: string;
}

export interface ReservationSlot extends Interval {
  reservationId: string;
  status: string;
}

export interface Availability {
  resource: Resource;
  date: string;
  openings: Interval[];
  blocks: Block[];
  reservations: ReservationSlot[];
  availablePeriods: Interval[];
}

export type ReservationStatus =
  | "RESERVED"
  | "CHECKED_IN"
  | "COMPLETED"
  | "CANCELLED";

export interface AdminReservation {
  reservationId: string;
  resourceId: string;
  resourceName: string;
  resourceType: string;
  location: string;
  unitLabel: string;
  userAccount: string;
  userDisplayName: string;
  startTime: string;
  endTime: string;
  status: ReservationStatus;
  createdAt: string;
}

export interface Reservation {
  reservationId: string;
  resourceId: string;
  resourceName: string;
  resourceType: string;
  location: string;
  unitLabel: string;
  startTime: string;
  endTime: string;
  status: ReservationStatus;
  acceptedAt: string;
  arrivalDeadline: string | null;
  checkInAt: string | null;
  checkOutAt: string | null;
  cancelReason: string | null;
  createdAt: string;
}

export interface CreateReservationPayload {
  resourceId: string;
  startTime: string;
  endTime: string;
  clientRequestId: string;
}

// XIA-2 管理员新增/修改资源的请求体，对应 docs/api/admin-resources.yaml。
export interface ResourcePayload {
  name: string;
  location: string;
  resourceType: string;
  unitLabel: string;
  enabled: boolean;
  building?: string;
  area?: string;
  floor?: number | null;
}

export type ScheduleType = "OPEN" | "TEACHING" | "EXTERNAL" | "DISABLED";

export interface Schedule {
  scheduleId: string;
  resourceId: string;
  resourceName: string;
  type: ScheduleType;
  startTime: string;
  endTime: string;
  note: string;
}

export interface ScheduleCreatePayload {
  resourceId: string;
  type: ScheduleType;
  startTime: string;
  endTime: string;
  note?: string;
}

export interface ScheduleUpdatePayload {
  type: ScheduleType;
  startTime: string;
  endTime: string;
  note?: string;
}

export interface PlaceScanPayload {
  resourceId: string;
  source: "QR";
}
export interface PlaceAttendance {
  place: Resource;
  reservation: Reservation | null;
  serverTime: string;
}

export interface CardSwipePayload {
  resourceId: string;
  source: "CARD_SIMULATION";
}

// ===== S2-03 / S2-04 课表批量导入 =====

export interface ImportPeriod {
  period: number;
  startTime: string;
  endTime: string;
}

export interface ImportConfig {
  firstWeekStartDate: string;
  periods: ImportPeriod[];
}

export interface ImportRowPayload {
  rowNumber: number;
  resourceId: string;
  date?: string;
  startTime?: string;
  endTime?: string;
  weeks?: string;
  weekday?: number;
  periodStart?: number;
  periodEnd?: number;
  note?: string;
}

export interface ImportPreviewRequestPayload {
  importType: "DATE" | "WEEKLY";
  fileName: string;
  config?: ImportConfig;
  rows: ImportRowPayload[];
}

export interface ImportPreviewItem {
  rowNumber: number;
  resourceId: string;
  resourceName: string;
  startAt: string | null;
  endAt: string | null;
  status: "READY" | "ERROR" | "PENDING";
  reason: string | null;
  expandedFrom: string | null;
}

export interface ImportPreviewResult {
  summary: { total: number; ready: number; error: number; pending: number };
  items: ImportPreviewItem[];
}

export interface ImportWritten {
  scheduleId: string;
  resourceId: string;
  resourceName: string;
  startAt: string;
  endAt: string;
  note: string | null;
}

export interface ImportConfirmResult {
  batchId: string;
  successCount: number;
  errorCount: number;
  pendingCount: number;
  written: ImportWritten[];
  errors: ImportPreviewItem[];
}

