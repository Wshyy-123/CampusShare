import { reactive } from "vue";
import { spaces } from "../data/preview";
import { localDate, dateAfter } from "../utils/presentation";
import { hasStarted, isBookingDay } from "../utils/bookingTime";
import { validBookingRange } from "../utils/bookingRange";
import { resourceIdentity } from "../utils/resourceIdentity";
import type {
  CampusService,
  ManagedResource,
  ManagedResourcePage,
  ManagedResourceQuery,
  ResourceDraft,
} from "./types";
import type { Occupancy, Booking, SpaceKind } from "../types/campus";
import type {
} from "../types/api";

const demoTypes: Record<SpaceKind, string> = {
  LIBRARY_SEAT: "LIBRARY_SEAT",
  CLASSROOM: "CLASSROOM",
  DISCUSSION_ROOM: "DISCUSSION_ROOM",
  SPORTS: "BADMINTON",
};
function kindOf(resourceType: string): SpaceKind {
  return resourceType === "LIBRARY_SEAT" ||
    resourceType === "CLASSROOM" ||
    resourceType === "DISCUSSION_ROOM"
    ? resourceType
    : "SPORTS";
}
import type {
  Schedule,
  ScheduleCreatePayload,
  ScheduleUpdatePayload,
} from "../types/api";

export function createDemoCampusService(
  notify: (message: string) => void = () => {},
): CampusService {
  const today = localDate();
  let nextDemoId = 2000;
  const state = reactive({
    resources: structuredClone(spaces),
    loading: false,
    error: "",
    ready: true,
    scheduleWritable: true,
    bookingTotal: 3,
    bookingPage: 1,
    bookingPageSize: 10,
    bookings: [
      {
        id: "1001",
        resourceId: "2",
        date: today,
        start: 18,
        end: 20,
        state: "RESERVED",
      },
      {
        id: "1002",
        resourceId: "1",
        date: today,
        start: 9,
        end: 12,
        state: "CHECKED_IN",
      },
      {
        id: "1003",
        resourceId: "6",
        date: today,
        start: 8,
        end: 9,
        state: "COMPLETED",
      },
    ] as Booking[],
    occupancy: [
      {
        id: "1",
        resourceId: "2",
        date: today,
        start: 8,
        end: 12,
        kind: "TEACHING",
        note: "模拟教务课表 · 软件工程课程",
      },
      {
        id: "2",
        resourceId: "3",
        date: today,
        start: 14,
        end: 16,
        kind: "EXTERNAL",
        note: "模拟场馆占用 · 社团训练",
      },
      {
        id: "3",
        resourceId: "6",
        date: today,
        start: 10,
        end: 12,
        kind: "TEACHING",
        note: "模拟体育教学占用",
      },
      {
        id: "4",
        resourceId: "1",
        date: today,
        start: 18,
        end: 19,
        kind: "MAINTENANCE",
        note: "模拟日常维护",
      },
    ] as Occupancy[],
    schedules: [
      {
        scheduleId: "s1",
        resourceId: "2",
        resourceName: "教学楼 · 301 教室",
        type: "TEACHING",
        startTime: `${today}T08:00:00+08:00`,
        endTime: `${today}T12:00:00+08:00`,
        note: "模拟教务课表 · 软件工程课程",
      },
      {
        scheduleId: "s2",
        resourceId: "6",
        resourceName: "北体育馆 · 乒乓球 3 号桌",
        type: "TEACHING",
        startTime: `${today}T10:00:00+08:00`,
        endTime: `${today}T12:00:00+08:00`,
        note: "模拟体育教学占用",
      },
      {
        scheduleId: "s3",
        resourceId: "2",
        resourceName: "教学楼 · 301 教室",
        type: "OPEN",
        startTime: `${today}T08:00:00+08:00`,
        endTime: `${today}T22:00:00+08:00`,
        note: "日常开放",
      },
    ] as Schedule[],
    notice: "",
  });

  // 资源管理演示数据：从当前样例资源生成，保存只更新本次页面内存。
  const managed = reactive<ManagedResource[]>(
    state.resources.map((space) => ({
      id: space.id,
      name: space.name,
      location: space.location,
      resourceType: space.resourceType ?? demoTypes[space.kind],
      unitLabel: space.code,
      enabled: !space.disabled,
      building: space.building,
      area: space.area,
      floor: space.floor,
    })),
  );

  async function loadManagedResources(
    query: ManagedResourceQuery,
  ): Promise<ManagedResourcePage> {
    const keyword = query.keyword?.trim().toLowerCase() ?? "";
    const filtered = managed.filter(
      (item) =>
        (!keyword ||
          [item.name, item.location, item.unitLabel].some((text) =>
            text.toLowerCase().includes(keyword),
          )) &&
        (!query.resourceType || item.resourceType === query.resourceType),
    );
    const start = (query.page - 1) * query.size;
    return {
      items: filtered.slice(start, start + query.size),
      total: filtered.length,
      page: query.page,
      size: query.size,
    };
  }

  async function saveResource(
    resourceId: string | null,
    draft: ResourceDraft,
  ): Promise<ManagedResource> {
    if (
      managed.some(
        (item) =>
          item.id !== resourceId &&
          resourceIdentity(item) === resourceIdentity(draft),
      )
    ) {
      throw new Error(
        "同一地点、类型和编号标签的资源已存在，请编辑已有资源或更正编号。",
      );
    }
    if (resourceId === null) {
      const created: ManagedResource = { id: String(++nextDemoId), ...draft };
      managed.push(created);
      state.resources.push({
        id: created.id,
        name: created.name,
        code: created.unitLabel,
        kind: kindOf(created.resourceType),
        resourceType: created.resourceType,
        location: created.location,
        building: created.building,
        area: created.area,
        floor: created.floor ?? undefined,
        tags: [],
        open: 8,
        close: 22,
        variant: 1,
      });
      return created;
    }
    const target = managed.find((item) => item.id === resourceId);
    if (!target) throw new Error("演示资源不存在，请刷新后重试");
    Object.assign(target, draft);
    const space = state.resources.find((item) => item.id === resourceId);
    if (space)
      Object.assign(space, {
        name: draft.name,
        location: draft.location,
        building: draft.building,
        area: draft.area,
        floor: draft.floor ?? undefined,
        code: draft.unitLabel,
        kind: kindOf(draft.resourceType),
        resourceType: draft.resourceType,
        disabled: !draft.enabled,
      });
    return target;
  }

  const active = (booking: Booking) =>
    booking.state === "PENDING_APPROVAL" || booking.state === "RESERVED" || booking.state === "CHECKED_IN";

  function blocks(resourceId: string, date: string) {
    const sports = state.resources.some((space) => space.id === resourceId && space.kind === "SPORTS");
    const gap = sports ? 10 / 60 : 0;
    return [
      ...state.occupancy
        .filter((p) => p.resourceId === resourceId && p.date === date)
        .map((p) => ({
          ...p,
          start: p.start - gap,
          end: p.end + gap,
          label:
            p.kind === "TEACHING"
              ? "教学占用"
              : p.kind === "EXTERNAL"
                ? "外部占用"
                : "停用维护",
          style: p.kind.toLowerCase(),
        })),
      ...state.bookings
        .filter((b) => active(b) || (sports && b.state === "COMPLETED"))
        .filter((b) => b.resourceId === resourceId && b.date === date)
        .map((b) => ({ ...b, start: b.start - gap, end: b.end + gap, label: "系统预约", style: "reserved" })),
    ];
  }

  function slots(resourceId: string, date: string) {
    const space = state.resources.find((s) => s.id === resourceId);
    if (!space || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return [];
    return Array.from({ length: space.close - space.open }, (_, i) => {
      const start = space.open + i;
      const block = blocks(resourceId, date).find(
        (p) => start < p.end && start + 1 > p.start,
      );
      return {
        start,
        end: start + 1,
        available:
          isBookingDay(date) &&
          !hasStarted(date, start) &&
          !space.disabled &&
          !block,
        reason: !isBookingDay(date)
          ? "仅可预约今天或明天"
          : hasStarted(date, start)
            ? "已过期"
            : space.disabled
              ? "场地维护中"
              : (block?.label ?? "可预约"),
      };
    });
  }

  function isPeriodAvailable(resourceId: string, date: string, start: number, end: number): boolean {
    const space = state.resources.find(s => s.id === resourceId);
    if(space?.kind==="LIBRARY_SEAT" && start===0 && end===24) {
      const current=Date.now();
      const midnight=Date.parse(date+"T00:00:00+08:00");
      return !space.disabled && [localDate(),dateAfter(1)].includes(date) &&
        current>=Date.parse(localDate()+"T07:00:00+08:00") && current<midnight+space.close*3600000 &&
        !blocks(resourceId,date).some(b=>b.end*3600000+midnight>current);
    }
    return validBookingRange(date, start, end) && !!space && !space.disabled
      && start >= space.open && end <= space.close
      && (space.kind !== "SPORTS" || end - start <= 1.5)
      && !blocks(resourceId, date).some(block => start < block.end && end > block.start);
  }
  async function reserve(
    resourceId: string,
    date: string,
    start: number,
    end = start + 1,
    applicationReason?: string,
  ): Promise<boolean> {
    const classroom = state.resources.some((space) =>
      space.id === resourceId && space.kind === "CLASSROOM");
    const normalizedApplicationReason = applicationReason?.trim() ?? "";
    const applicationReasonLength = Array.from(normalizedApplicationReason).length;
    if (classroom && (!applicationReasonLength || applicationReasonLength > 100)) {
      notify(applicationReasonLength ? "申请理由最多 100 字。" : "教室预约需要填写申请理由。");
      return false;
    }
    const seat = state.resources.find(s=>s.id===resourceId && s.kind==="LIBRARY_SEAT" && start===0 && end===24);
    if (!seat && !isBookingDay(date)) {
      notify("请选择今天或明天。");
      return false;
    }
    if (!isPeriodAvailable(resourceId, date, start, end)) {
      notify("该演示时段已被占用，请重新选择。");
      return false;
    }
    if (seat) {
      start=Math.max(seat.open,(Date.now()-Date.parse(date+"T00:00:00+08:00"))/3600000);
      end=seat.close;
    }
    if (seat && state.bookings.some((booking) =>
      active(booking) && state.resources.some((space) =>
        space.id === booking.resourceId && space.kind === "LIBRARY_SEAT") &&
      Date.parse(`${booking.date}T00:00:00+08:00`) + booking.end * 3_600_000 > Date.now()
    )) {
      notify("你已有生效中的图书馆座位预约。");
      return false;
    }
    if (state.bookings.some((booking) => active(booking) && booking.date === date &&
      booking.start < end && booking.end > start)) {
      notify("该时段与已有预约重叠，请选择其他时间。");
      return false;
    }
    state.bookings.unshift({
      id: String(++nextDemoId),
      resourceId,
      date,
      start,
      end,
      state: classroom ? "PENDING_APPROVAL" : "RESERVED",
      createdAt: new Date().toISOString(),
      applicationReason: classroom ? normalizedApplicationReason : null,
    });
    notify("已添加演示预约，可在“我的预约”查看。仅保存在本次页面中。");
    return true;
  }

  async function addOccupancy(
    resourceId: string,
    date: string,
    start: number,
    end: number,
    kind: Occupancy["kind"],
    note: string,
  ): Promise<boolean> {
    if (
      !state.resources.some((s) => s.id === resourceId) ||
      !/^\d{4}-\d{2}-\d{2}$/.test(date) ||
      !Number.isFinite(start) ||
      !Number.isFinite(end) ||
      start >= end ||
      start < 8 ||
      end > 22
    )
      return false;
    if (
      state.bookings
        .filter(active)
        .some(
          (b) =>
            b.resourceId === resourceId &&
            b.date === date &&
            start < b.end &&
            end > b.start,
        )
    ) {
      notify("该时段与已有演示预约冲突，请换一个时间。");
      return false;
    }
    state.occupancy.push({
      id: String(++nextDemoId),
      resourceId,
      date,
      start,
      end,
      kind,
      note: note || "管理员添加的演示占用",
    });
    notify("演示占用已添加，资源详情中的时段同步更新。");
    return true;
  }

  async function loadSchedules(
    _date: string,
    _resourceId?: string,
  ): Promise<void> {
    // 演示数据仅保存在页面内存，列表由页面按筛选条件过滤。
  }

  async function createSchedule(
    payload: ScheduleCreatePayload,
  ): Promise<boolean> {
    const resource = state.resources.find((s) => s.id === payload.resourceId);
    if (!resource) {
      notify("请选择有效资源。");
      return false;
    }
    if (
      !payload.startTime ||
      !payload.endTime ||
      Date.parse(payload.startTime) >= Date.parse(payload.endTime)
    ) {
      notify("开始时间必须早于结束时间。");
      return false;
    }
    state.schedules.push({
      scheduleId: String(++nextDemoId),
      resourceId: payload.resourceId,
      resourceName: resource.name,
      type: payload.type,
      startTime: payload.startTime,
      endTime: payload.endTime,
      note: payload.note ?? "",
    });
    notify("演示时段安排已保存，仅保存在本次页面中。");
    return true;
  }

  async function updateSchedule(
    scheduleId: string,
    payload: ScheduleUpdatePayload,
  ): Promise<boolean> {
    const index = state.schedules.findIndex((s) => s.scheduleId === scheduleId);
    if (index < 0) {
      notify("未找到要修改的时段安排。");
      return false;
    }
    if (
      !payload.startTime ||
      !payload.endTime ||
      Date.parse(payload.startTime) >= Date.parse(payload.endTime)
    ) {
      notify("开始时间必须早于结束时间。");
      return false;
    }
    const prev = state.schedules[index];
    state.schedules[index] = {
      ...prev,
      type: payload.type,
      startTime: payload.startTime,
      endTime: payload.endTime,
      note: payload.note ?? "",
    };
    notify("演示时段安排已更新。");
    return true;
  }

  async function deleteSchedule(scheduleId: string): Promise<boolean> {
    const index = state.schedules.findIndex((s) => s.scheduleId === scheduleId);
    if (index < 0) {
      notify("未找到要删除的时段安排。");
      return false;
    }
    state.schedules.splice(index, 1);
    notify("演示时段安排已删除。");
    return true;
  }

  const realScheduleImportOnly = async () => {
    throw new Error("批量导入课表需要登录后端接口模式。");
  };

  const realAttendanceOnly = async () => {
    throw new Error("到离场操作需要后端接口模式，演示数据不会登记签到。");
  };
  return {
    enterLibrary: realAttendanceOnly,
    leaveLibrary: realAttendanceOnly,
    cancelReservation: realAttendanceOnly,
    checkInAtPlace: realAttendanceOnly,
    checkOutAtPlace: realAttendanceOnly,
    mode: "demo",
    state,
    load: async () => {},
    recentSeatIds: async () => state.bookings.filter(b => b.state !== "CANCELLED" &&
      state.resources.some(s => s.id === b.resourceId && s.kind === "LIBRARY_SEAT")
    ).map(b => b.resourceId),
    reset: () => {},
    loadBookings: async () => {
      state.bookingTotal = state.bookings.length;
    },
    loadAvailability: async () => {},
    blocks,
    slots,
    reserve,
    closingHour: id => state.resources.find(space => space.id === id)?.close,
    isPeriodAvailable,
    loadManagedResources,
    saveResource,
    addOccupancy,
    disableResource: async () => {
      throw new Error("停用场地需要使用后端接口模式；演示数据不会写入数据库。");
    },
    loadSchedules,
    createSchedule,
    updateSchedule,
    deleteSchedule,
    previewScheduleImport: realScheduleImportOnly,
    confirmScheduleImport: realScheduleImportOnly,
    loadScheduleImportBatch: realScheduleImportOnly,
  };
}
