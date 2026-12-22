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
  | "PENDING_APPROVAL"
  | "RESERVED"
  | "CHECKED_IN"
  | "COMPLETED"
  | "CANCELLED";

export type ReservationCategory = "LIBRARY" | "CLASSROOM" | "SPORTS";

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
  arrivalDeadline: string | null;
  cancelReason: string | null;
  applicationReason?: string | null;
  reviewReason?: string | null;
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
  applicationReason?: string | null;
  reviewReason?: string | null;
  createdAt: string;
  courseConflict?: CourseConflictDetails | null;
}

export interface CourseConflictDetails {
  resourceId: string;
  resourceName: string;
  reservationStartAt: string;
  reservationEndAt: string;
  courseStartAt: string;
  courseEndAt: string;
  scheduleId: string;
  batchId: string;
  fileName: string;
  importType: "DATE" | "WEEKLY";
  rowNumber: number;
  expandedFrom: string | null;
  courseNote: string;
}

export interface CreateReservationPayload {
  attendees?: string[];
  applicationReason?: string;
  proof?: string;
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

export type ScheduleType = "OPEN" | "TEACHING" | "EXAM" | "ACTIVITY" | "OTHER" | "EXTERNAL" | "DISABLED";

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

export interface ImportConfirmPayload extends ImportPreviewRequestPayload {
  clientRequestId: string;
}

export interface ImportItem {
  rowNumber: number;
  resourceId: string | null;
  resourceName: string | null;
  startAt: string | null;
  endAt: string | null;
  status: "READY" | "SUCCESS" | "ERROR" | "PENDING";
  reason: string | null;
  expandedFrom: string | null;
  code: string;
  note: string | null;
  scheduleId: string | null;
  sourceBatchId: string | null;
  affectedReservations: Array<{
    reservationId: string;
    startAt: string;
    endAt: string;
    status: ReservationStatus;
    willCancel?: boolean;
  }>;
}

export interface ImportPreviewResult {
  summary: { total: number; ready: number; error: number; pending: number };
  items: ImportItem[];
  replacedCount?: number;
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
  duplicateCount: number;
  replacedCount?: number | null;
  written: ImportWritten[];
  errors: ImportItem[];
  items: ImportItem[];
}

export interface ImportBatch {
  id: string;
  fileName: string;
  result: ImportConfirmResult | null;
}
