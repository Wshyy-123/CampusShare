import { reactive } from "vue";
import { authState } from "../stores/auth";
import { adminResourcesApi, resourcesApi } from "./resources";
import { libraryApi } from "./library";
import { reservationsApi } from "./reservations";
import { HttpError, request } from "./http";
import { schedulesApi } from "./schedules";
import { localDate } from "../utils/presentation";
import { hasStarted, isBookingDay } from "../utils/bookingTime";
import { blockLabel, typeLabels } from "../utils/scheduleLabels";
import { validBookingRange } from "../utils/bookingRange";
import type {
  Availability,
  PlaceScanPayload,
  CardSwipePayload,
  Resource,
  ResourcePayload,
  Reservation,
  ReservationCategory,
  Interval,
  Schedule,
  ScheduleType,
  ScheduleCreatePayload,
  ScheduleUpdatePayload,
  ImportPreviewRequestPayload,
  ImportPreviewResult,
  ImportConfirmPayload,
  ImportConfirmResult,
  ImportBatch,
} from "../types/api";
import type { Booking, Space, SpaceKind } from "../types/campus";
import type {
  CampusService,
  DisableResourceResult,
  CampusState,
  ManagedResource,
  ManagedResourcePage,
  ManagedResourceQuery,
  OccupancyBlock,
  ResourceDraft,
} from "../services/types";

const hourMs = 3600000;
import { roomRules } from "../utils/librarySpaces";
const kinds: Record<string, SpaceKind> = {
  ...Object.fromEntries(Object.keys(roomRules).map(key=>[key,"DISCUSSION_ROOM" as const])),
  LIBRARY_SEAT: "LIBRARY_SEAT",
  CLASSROOM: "CLASSROOM",
  BADMINTON: "SPORTS",
  TABLE_TENNIS: "SPORTS",
  TENNIS: "SPORTS",
  DISCUSSION_ROOM: "DISCUSSION_ROOM",
};
function requireValue(condition: unknown): asserts condition {
  if (!condition)
    throw new HttpError(
      "BAD_RESPONSE",
      "服务端返回的数据格式不符合当前接口约定",
    );
}
function id(value: unknown): asserts value is string {
  requireValue(typeof value === "string" && /^[1-9][0-9]*$/.test(value));
}
function instant(value: unknown): asserts value is string {
  requireValue(
    typeof value === "string" &&
      /(?:Z|[+-]\d{2}:\d{2})$/.test(value) &&
      Number.isFinite(Date.parse(value)),
  );
}
function hour(value: string, date: string) {
  return (Date.parse(value) - Date.parse(`${date}T00:00:00+08:00`)) / hourMs;
}
function closingHourFor(value: Availability | undefined, date: string) {
  if (!value?.openings.length) return undefined;
  return Math.min(24, Math.max(...value.openings.map(v => hour(v.endTime, date))));
}
function interval(value: Interval) {
  requireValue(value && typeof value === "object");
  instant(value.startTime);
  instant(value.endTime);
  requireValue(Date.parse(value.startTime) < Date.parse(value.endTime));
}
function scheduleToState(value: unknown): Schedule {
  requireValue(value && typeof value === "object");
  const v = value as Record<string, unknown>;
  id(v.scheduleId);
  id(v.resourceId);
  instant(v.startTime);
  instant(v.endTime);
  requireValue(
    typeof v.type === "string" && Object.hasOwn(typeLabels, v.type),
  );
  requireValue(typeof v.resourceName === "string");
  requireValue(v.note === null || typeof v.note === "string");
  return {
    scheduleId: v.scheduleId,
    resourceId: v.resourceId,
    resourceName: v.resourceName,
    type: v.type as Schedule["type"],
    startTime: v.startTime,
    endTime: v.endTime,
    note: v.note ?? "",
  };
}
export function resourceToSpace(value: Resource, variant = 1): Space {
  requireValue(value && typeof value === "object");
  id(value.resourceId);
  requireValue(
    typeof value.name === "string" &&
      typeof value.location === "string" &&
      typeof value.unitLabel === "string" &&
      typeof value.enabled === "boolean" &&
      Object.hasOwn(kinds, value.resourceType),
  );
  return {
    id: value.resourceId,
    name: value.name,
    code: value.unitLabel || value.resourceId,
    location: value.location,
    building: value.building ?? undefined,
    area: value.area ?? undefined,
    floor: value.floor ?? undefined,
    kind: kinds[value.resourceType]!,
    resourceType: value.resourceType,
    tags: value.unitLabel ? [value.unitLabel] : [],
    open: 0,
    close: 0,
    disabled: !value.enabled,
    variant,
  };
}
function managedResource(value: Resource): ManagedResource {
  requireValue(value && typeof value === "object");
  id(value.resourceId);
  requireValue(
    typeof value.name === "string" &&
      typeof value.location === "string" &&
      typeof value.resourceType === "string" &&
      value.resourceType.length > 0 &&
      typeof value.unitLabel === "string" &&
      typeof value.enabled === "boolean",
  );
  return {
    id: value.resourceId,
    name: value.name,
    location: value.location,
    resourceType: value.resourceType,
    unitLabel: value.unitLabel,
    enabled: value.enabled,
    building: value.building ?? undefined,
    area: value.area ?? undefined,
    floor: value.floor ?? undefined,
  };
}

export function reservationToBooking(value: Reservation): Booking {
  requireValue(value && typeof value === "object");
  id(value.reservationId);
  id(value.resourceId);
  instant(value.startTime);
  instant(value.endTime);
  requireValue(
    ["PENDING_APPROVAL", "RESERVED", "CHECKED_IN", "COMPLETED", "CANCELLED"].includes(
      value.status,
    ) && Date.parse(value.startTime) < Date.parse(value.endTime),
  );
  if (value.arrivalDeadline !== null) instant(value.arrivalDeadline);
  const date = localDate(new Date(value.startTime));
  return {
    id: value.reservationId,
    resourceId: value.resourceId,
    date,
    start: hour(value.startTime, date),
    end: hour(value.endTime, date),
    startTime: value.startTime,
    endTime: value.endTime,
    arrivalDeadline: value.arrivalDeadline,
    cancelReason: value.cancelReason,
    applicationReason: value.applicationReason,
    reviewReason: value.reviewReason,
    createdAt: value.createdAt,
    state: value.status,
  };
}

export function createApiCampusService(
  notify: (message: string) => void = () => {},
): CampusService {
  const state = reactive<CampusState>({
    resources: [],
    bookings: [],
    occupancy: [],
    schedules: [],
    loading: false,
    ready: false,
    error: "",
    notice: "",
    scheduleWritable: true,
    bookingTotal: 0,
    bookingPage: 1,
    bookingPageSize: 10,
  });
  const cache = reactive<Record<string, Availability>>({});
  const pending = new Map<string, string>();
  const inFlight = new Map<string, Promise<void>>();
  let epoch = 0;
  let bookingRequest = 0;
  let scheduleRequest = 0;
  function reset() {
    epoch++;
    bookingRequest++;
    scheduleRequest++;
    pending.clear();
    inFlight.clear();
    for (const key of Object.keys(cache)) delete cache[key];
    Object.assign(state, {
      resources: [],
      bookings: [],
      occupancy: [],
      schedules: [],
      ready: false,
      loading: false,
      error: "",
      notice: "",
      bookingTotal: 0,
      bookingPage: 1,
      bookingPageSize: 10,
    });
  }
  function current(version: number) {
    if (version !== epoch)
      throw new HttpError("AUTH_CHANGED", "登录状态已变化，请重新加载");
  }
  async function loadBookings(status?: string, page = 1, size = 10, category?: ReservationCategory) {
    const version = epoch;
    const sequence = ++bookingRequest;
    if (authState.user?.role === "RESOURCE_ADMIN") {
      state.bookings = [];
      state.bookingTotal = 0;
      return;
    }
    const result = await reservationsApi.mine({ status, page, size, category });
    current(version);
    requireValue(
      result &&
        Array.isArray(result.items) &&
        Number.isSafeInteger(result.total) &&
        result.total >= 0 &&
        result.page === page &&
        result.size === size,
    );
    const bookings = result.items.map(reservationToBooking);
    const missing = [...new Set(bookings.map((b) => b.resourceId))].filter(
      (resourceId) => !state.resources.some((s) => s.id === resourceId),
    );
    const extras = await Promise.all(
      missing.map(async (resourceId) => {
        const value = await resourcesApi.get(resourceId);
        requireValue(value.resourceId === resourceId);
        return resourceToSpace(value);
      }),
    );
    current(version);
    if (sequence !== bookingRequest) return;
    for (const extra of extras)
      if (!state.resources.some((s) => s.id === extra.id))
        state.resources.push(extra);
    Object.assign(state, {
      bookings,
      bookingTotal: result.total,
      bookingPage: result.page,
      bookingPageSize: result.size,
    });
  }
  async function loadAvailability(
    resourceId: string,
    date: string,
  ): Promise<void> {
    id(resourceId);
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date))
      throw new HttpError("INVALID_ARGUMENT", "请选择有效日期");
    const key = `${resourceId}/${date}`;
    if (inFlight.has(key)) return inFlight.get(key)!;
    delete cache[key];
    const version = epoch;
    const task = (async () => {
      const value = await resourcesApi.availability(resourceId, date);
      current(version);
      requireValue(
        value &&
          value.resource?.resourceId === resourceId &&
          value.date === date &&
          Array.isArray(value.openings) &&
          Array.isArray(value.blocks) &&
          Array.isArray(value.reservations) &&
          Array.isArray(value.availablePeriods),
      );
      value.openings.forEach(interval);
      value.blocks.forEach(interval);
      value.reservations.forEach(interval);
      value.availablePeriods.forEach(interval);
      const space = resourceToSpace(value.resource);
      const original = state.resources.find((s) => s.id === resourceId);
      if (original) {
        space.variant = original.variant;
        Object.assign(original, space, {
          open: value.openings.length
            ? Math.max(
                0,
                Math.min(...value.openings.map((v) => hour(v.startTime, date))),
              )
            : 0,
          close: closingHourFor(value, date) ?? 0,
        });
      }
      cache[key] = value;
      state.occupancy = state.occupancy.filter(
        (p) => p.resourceId !== resourceId || p.date !== date,
      );
      state.occupancy.push(
        ...value.blocks.map((b, i) => ({
          id: `${key}/block-${i}`,
          resourceId,
          date,
          start: Math.max(0, hour(b.startTime, date)),
          end: Math.min(24, hour(b.endTime, date)),
          kind:
            b.blockType === "TEACHING"
              ? ("TEACHING" as const)
              : ["EXTERNAL", "EXAM", "ACTIVITY", "OTHER"].includes(b.blockType)
                ? ("EXTERNAL" as const)
                : ("MAINTENANCE" as const),
          note: b.reason,
        })),
      );
    })().finally(() => {
      if (version === epoch) inFlight.delete(key);
    });
    inFlight.set(key, task);
    return task;
  }
  function blocks(resourceId: string, date: string): OccupancyBlock[] {
    const value = cache[`${resourceId}/${date}`];
    if (!value) return [];
    return [
      ...value.blocks.map((b, i) => ({
        id: `block-${i}`,
        start: Math.max(0, hour(b.startTime, date)),
        end: Math.min(24, hour(b.endTime, date)),
        label: blockLabel(b.blockType),
        style:
          b.blockType === "TEACHING"
            ? "teaching"
            : ["EXTERNAL", "EXAM", "ACTIVITY", "OTHER"].includes(b.blockType)
              ? "external"
              : "maintenance",
      })),
      ...value.reservations.map((b) => ({
        id: b.reservationId,
        start: Math.max(0, hour(b.startTime, date)),
        end: Math.min(24, hour(b.endTime, date)),
        label: "系统预约",
        style: "reserved",
      })),
    ];
  }
  function slots(resourceId: string, date: string) {
    const value = cache[`${resourceId}/${date}`];
    if (!value || !value.openings.length) return [];
    const lower = Math.max(
      0,
      Math.floor(
        Math.min(...value.openings.map((v) => hour(v.startTime, date))),
      ),
    );
    const upper = Math.min(
      24,
      Math.ceil(Math.max(...value.openings.map((v) => hour(v.endTime, date)))),
    );
    return Array.from({ length: Math.max(0, upper - lower) }, (_, i) => {
      const start = lower + i;
      const end = start + 1;
      const available =
        isBookingDay(date) &&
        !hasStarted(date, start) &&
        value.resource.enabled &&
        value.availablePeriods.some(
          (v) =>
            hour(v.startTime, date) <= start && hour(v.endTime, date) >= end,
        );
      return {
        start,
        end,
        available,
        reason: !value.resource.enabled
          ? "场地已停用"
          : !isBookingDay(date)
            ? "仅可预约今天或明天"
            : hasStarted(date, start)
              ? "已过期"
              : available
                ? "可预约"
                : (blocks(resourceId, date).find(
                    (b) => start < b.end && end > b.start,
                  )?.label ?? "未开放或已过时"),
      };
    });
  }
  async function load() {
    const version = epoch;
    state.ready = false;
    const result = await resourcesApi.list();
    current(version);
    requireValue(Array.isArray(result));
    const resources = result.map((r, i) => resourceToSpace(r, i + 1));
    state.resources = resources;
    await loadBookings();
    current(version);
    // 限制首页首次同步的并发量，避免同时发出整个目录的请求。
    const date = localDate();
    const pending = resources.values();
    const workers = Array.from({ length: Math.min(6, resources.length) }, async () => {
      for (let item = pending.next(); !item.done; item = pending.next()) {
        current(version);
        await loadAvailability(item.value.id, date);
      }
    });
    const results = await Promise.allSettled(workers);
    const failure = results.find(result => result.status === "rejected");
    if (failure) throw failure.reason;
    current(version);
    state.ready = true;
    state.error = "";
  }
  function isPeriodAvailable(resourceId: string, date: string, start: number, end: number) {
    const value = cache[`${resourceId}/${date}`];
    if (value?.resource.resourceType === "LIBRARY_SEAT" && start === 0 && end === 24) {
      const opens = value.openings.map(o=>Date.parse(o.startTime));
      const closes = value.openings.map(o=>Date.parse(o.endTime));
      const midnight = Date.parse(date+"T00:00:00+08:00");
      const current = Date.now();
      const first = Math.max(midnight, current, Math.min(...opens));
      const last = Math.min(midnight+86400000, Math.max(...closes));
      const latest = Math.max(midnight+8*hourMs, current+hourMs/2);
      return value.resource.enabled && current>=Date.parse(localDate()+"T07:00:00+08:00") &&
        first<last && first<=latest && value.availablePeriods.some(p=>Date.parse(p.startTime)<=first && Date.parse(p.endTime)>=last);
    }
    const sports = ["BADMINTON", "TABLE_TENNIS", "TENNIS"].includes(value?.resource.resourceType ?? "");
    return validBookingRange(date, start, end) && !!value?.resource.enabled
      && (!sports || end - start <= 1.5)
      && value.availablePeriods.some(period => hour(period.startTime, date) <= start
        && hour(period.endTime, date) >= end);
  }
  async function reserve(
    resourceId: string,
    date: string,
    start: number,
    end = start + 1,
    applicationReason?: string,
  ) {
    if (!isPeriodAvailable(resourceId, date, start, end))
      throw new HttpError("RESOURCE_UNAVAILABLE", "该时段不可预约，请重新加载");
    const version = epoch;
    const key = `${resourceId}/${date}/${start}/${end}/${applicationReason?.trim() ?? ""}`;
    const clientRequestId = pending.get(key) ?? crypto.randomUUID();
    pending.set(key, clientRequestId);
    const startTime = new Date(
      Date.parse(`${date}T00:00:00+08:00`) + start * hourMs,
    ).toISOString();
    const endTime = new Date(Date.parse(`${date}T00:00:00+08:00`) + end * hourMs).toISOString();
    let booking: Booking;
    try {
      booking = reservationToBooking(
        await reservationsApi.create({
          resourceId,
          startTime,
          endTime,
          applicationReason: applicationReason?.trim() || undefined,
          clientRequestId,
        }),
      );
    } catch (error) {
      if (error instanceof HttpError && error.status === 409)
        await loadAvailability(resourceId, date).catch(() => {});
      throw error;
    }
    current(version);
    pending.delete(key);
    state.bookings = [
      booking,
      ...state.bookings.filter((b) => b.id !== booking.id),
    ];
    const refresh = await Promise.allSettled([
      loadBookings(),
      loadAvailability(resourceId, date),
    ]);
    current(version);
    if (refresh.some((r) => r.status === "rejected"))
      state.error = "预约记录已保存，列表刷新失败，请重新加载。";
    notify(booking.state === "PENDING_APPROVAL"
      ? "已提交教室预约申请，可在「我的预约」查看审批结果。"
      : "预约成功，可在「我的预约」查看。");
    return true;
  }
  async function loadManagedResources(
    query: ManagedResourceQuery,
  ): Promise<ManagedResourcePage> {
    const version = epoch;
    const result = await adminResourcesApi.list({
      page: query.page,
      size: query.size,
      keyword: query.keyword,
      type: query.resourceType,
    });
    requireValue(
      result &&
        Array.isArray(result.items) &&
        Number.isSafeInteger(result.total) &&
        result.total >= 0 &&
        Number.isSafeInteger(result.page) &&
        Number.isSafeInteger(result.size),
    );
    current(version);
    return {
      items: result.items.map(managedResource),
      total: result.total,
      page: result.page,
      size: result.size,
    };
  }

  async function saveResource(
    resourceId: string | null,
    draft: ResourceDraft,
  ): Promise<ManagedResource> {
    const version = epoch;
    const payload: ResourcePayload = {
      name: draft.name,
      location: draft.location,
      resourceType: draft.resourceType,
      unitLabel: draft.unitLabel,
      enabled: draft.enabled,
      building: draft.building,
      area: draft.area,
      floor: draft.floor ?? null,
    };
    let value: Resource;
    if (resourceId === null) {
      value = await adminResourcesApi.create(payload);
    } else {
      id(resourceId);
      value = await adminResourcesApi.update(resourceId, payload);
    }
    current(version);
    const saved = managedResource(value);
    await refreshAfterWrite(version, saved.id);
    return saved;
  }

  async function disableResource(
    resourceId: string,
    startTime: string,
    endTime: string,
    reason: string,
  ): Promise<DisableResourceResult> {
    id(resourceId);
    instant(startTime);
    instant(endTime);
    if (
      Date.parse(startTime) >= Date.parse(endTime) ||
      !reason.trim() ||
      reason.length > 500
    )
      throw new HttpError(
        "INVALID_ARGUMENT",
        "请填写有效起止时间和500字以内的停用原因",
      );
    const version = epoch;
    const result = await request<DisableResourceResult>(
      `/admin/resources/${encodeURIComponent(resourceId)}/disable-periods`,
      {
        method: "POST",
        body: JSON.stringify({ startTime, endTime, reason: reason.trim() }),
      },
    );
    current(version);
    requireValue(
      result &&
        result.resourceId === resourceId &&
        Array.isArray(result.cancelledReservationIds),
    );
    result.cancelledReservationIds.forEach(id);
    // 等待写入前发出的可用性查询结束，再丢弃旧缓存并重新读取，防止旧响应覆盖停用结果。
    await Promise.allSettled(
      [...inFlight]
        .filter(([key]) => key.startsWith(`${resourceId}/`))
        .map(([, task]) => task),
    );
    current(version);
    const dates = new Set([
      localDate(new Date(startTime)),
      localDate(new Date(endTime)),
    ]);
    for (const key of Object.keys(cache)) {
      if (key.startsWith(`${resourceId}/`)) {
        dates.add(key.slice(resourceId.length + 1));
        delete cache[key];
      }
    }
    state.occupancy = state.occupancy.filter(
      (record) => record.resourceId !== resourceId,
    );
    const refreshed = await Promise.allSettled([
      loadBookings(),
      ...[...dates].map((date) => loadAvailability(resourceId, date)),
    ]);
    current(version);
    if (refreshed.some((r) => r.status === "rejected"))
      state.error =
        "停用已成功，但列表刷新失败，请重新加载后查看；无需重复提交。";
    notify(
      `停用已生效，自动取消 ${result.cancelledReservationIds.length} 条受影响预约。`,
    );
    return result;
  }
  async function refreshAfterWrite(version: number, resourceId?: string) {
    // 等待写入前的查询，再清掉可用性缓存，避免旧响应覆盖新状态。
    await Promise.allSettled([...inFlight.values()]);
    current(version);
    const entries = Object.keys(cache).filter(
      (key) => !resourceId || key.startsWith(`${resourceId}/`),
    );
    for (const key of entries) delete cache[key];
    state.occupancy = resourceId
      ? state.occupancy.filter((row) => row.resourceId !== resourceId)
      : [];
    const tasks = entries.map((key) => {
      const slash = key.indexOf("/");
      return loadAvailability(key.slice(0, slash), key.slice(slash + 1));
    });
    const publicResources = resourcesApi.list().then((rows) => {
      current(version);
      requireValue(Array.isArray(rows));
      state.resources = rows.map((row, index) =>
        resourceToSpace(row, index + 1),
      );
    });
    const publicResult = await Promise.allSettled([publicResources]);
    current(version);
    const results = [
      ...publicResult,
      ...(await Promise.allSettled([loadBookings(), ...tasks])),
    ];
    current(version);
    if (results.some((result) => result.status === "rejected"))
      state.error = "保存已成功，但列表刷新失败，请重新加载；无需重复提交。";
  }
  async function loadSchedules(
    date: string,
    resourceId?: string,
  ): Promise<void> {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date))
      throw new HttpError("INVALID_ARGUMENT", "请选择有效日期");
    const version = epoch;
    const sequence = ++scheduleRequest;
    const result = await schedulesApi.list({ date, resourceId });
    current(version);
    requireValue(Array.isArray(result));
    const rows = result.map(scheduleToState);
    if (sequence === scheduleRequest) state.schedules = rows;
  }
  async function createSchedule(
    payload: ScheduleCreatePayload,
  ): Promise<boolean> {
    const version = epoch;
    const saved = scheduleToState(await schedulesApi.create(payload));
    current(version);
    await refreshAfterWrite(version, saved.resourceId);
    notify("时段安排已由后端保存。");
    return true;
  }
  async function updateSchedule(
    scheduleId: string,
    payload: ScheduleUpdatePayload,
  ): Promise<boolean> {
    const version = epoch;
    const saved = scheduleToState(
      await schedulesApi.update(scheduleId, payload),
    );
    current(version);
    await refreshAfterWrite(version, saved.resourceId);
    notify("时段安排已由后端更新。");
    return true;
  }
  async function deleteSchedule(
    scheduleId: string,
    type: ScheduleType,
  ): Promise<boolean> {
    const version = epoch;
    await schedulesApi.remove(scheduleId, type);
    current(version);
    await refreshAfterWrite(version);
    notify("时段安排已由后端删除。");
    return true;
  }
  async function previewScheduleImport(
    payload: ImportPreviewRequestPayload,
  ): Promise<ImportPreviewResult> {
    const version = epoch;
    const result = await schedulesApi.previewImport(payload);
    current(version);
    return result;
  }
  async function confirmScheduleImport(
    payload: ImportConfirmPayload,
  ): Promise<ImportConfirmResult> {
    const version = epoch;
    const result = await schedulesApi.confirmImport(payload);
    current(version);
    if (result.successCount > 0 || result.items.some((row) =>
      row.affectedReservations.some((booking) => booking.status === "CANCELLED"),
    )) {
      await refreshAfterWrite(version);
    }
    return result;
  }
  async function loadScheduleImportBatch(batchId: string): Promise<ImportBatch> {
    id(batchId);
    const version = epoch;
    const result = await schedulesApi.importBatch(batchId);
    current(version);
    return result;
  }
  async function reservationAction(
    action: "cancel" | "checkIn" | "checkOut",
    reservationId: string,
    scan?: PlaceScanPayload,
  ): Promise<Reservation> {
    id(reservationId);
    const version = epoch;
    const value =
      action === "cancel"
        ? await reservationsApi.cancel(reservationId)
        : action === "checkIn"
          ? await reservationsApi.checkIn(reservationId, scan!)
          : await reservationsApi.checkOut(reservationId, scan!);
    current(version);
    requireValue(value.reservationId === reservationId);
    reservationToBooking(value);
    await refreshAfterWrite(version, value.resourceId);
    return value;
  }
  async function libraryAction(
    action: "enter" | "leave",
    reservationId: string,
    swipe: CardSwipePayload,
  ): Promise<Reservation> {
    id(reservationId);
    id(swipe.resourceId);
    const version = epoch;
    const value = await libraryApi[action](reservationId, swipe);
    current(version);
    requireValue(
      value.reservationId === reservationId &&
        value.resourceId === swipe.resourceId &&
        value.resourceType === "LIBRARY_SEAT",
    );
    reservationToBooking(value);
    await refreshAfterWrite(version, value.resourceId);
    return value;
  }
  return {
    enterLibrary: (id: string, swipe: CardSwipePayload) =>
      libraryAction("enter", id, swipe),
    leaveLibrary: (id: string, swipe: CardSwipePayload) =>
      libraryAction("leave", id, swipe),
    cancelReservation: (id: string) => reservationAction("cancel", id),
    checkInAtPlace: (id: string, scan: PlaceScanPayload) =>
      reservationAction("checkIn", id, scan),
    checkOutAtPlace: (id: string, scan: PlaceScanPayload) =>
      reservationAction("checkOut", id, scan),
    mode: "api",
    state,
    reset,
    load,
    loadBookings,
    // Do not replace the current "我的预约" page or its status filter.
    async recentSeatIds() {
      if (authState.user?.role === "RESOURCE_ADMIN") return [];
      const version = epoch;
      const page = await reservationsApi.mine({ page: 1, size: 100 });
      current(version);
      return page.items.filter(row => row.resourceType === "LIBRARY_SEAT" &&
        row.status !== "CANCELLED").map(row => row.resourceId);
    },
    loadAvailability,
    slots,
    blocks,
    reserve,
    closingHour: (id, date) => closingHourFor(cache[id + "/" + date], date),
    freeMinutes(id,date) {
      const row=cache[id+"/"+date];
      if(!row?.resource.enabled) return [];
      const day=Date.parse(date+"T00:00:00+08:00");
      return row.availablePeriods.map(p=>({
        from:Math.ceil((Date.parse(p.startTime)-day)/60000),
        to:Math.floor((Date.parse(p.endTime)-day)/60000)
      }));
    },
    isPeriodAvailable,
    loadManagedResources,
    saveResource,
    disableResource,
    loadSchedules,
    createSchedule,
    updateSchedule,
    deleteSchedule,
    previewScheduleImport,
    confirmScheduleImport,
    loadScheduleImportBatch,
    addOccupancy: async () => {
      throw new HttpError(
        "NOT_IMPLEMENTED",
        "占用维护写接口尚未接入，当前只能查看服务端占用",
      );
    },
  };
}
