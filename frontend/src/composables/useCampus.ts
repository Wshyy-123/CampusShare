import { formatHour } from "../utils/presentation";
import { computed } from "vue";
import { createDemoCampusService } from "../services/demoCampusService";
import { createApiCampusService } from "../api/campusApi";
import { ApiError } from "../api/request";
import type { ManagedResourceQuery, ResourceDraft } from "../services/types";

let noticeTimer: ReturnType<typeof setTimeout> | undefined;
export function notify(message: string) {
  service.state.notice = message;
  clearTimeout(noticeTimer);
  noticeTimer = setTimeout(() => {
    service.state.notice = "";
  }, 5000);
}

const configuredMode = import.meta.env.VITE_DATA_MODE ?? "demo";
const service =
  configuredMode === "demo"
    ? createDemoCampusService(notify)
    : createApiCampusService(notify);
let initializePromise: Promise<void> | undefined;
if (!["demo", "api"].includes(configuredMode))
  service.state.error =
    "VITE_DATA_MODE只能为demo或api；配置错误时不会加载演示数据。";

async function run<T>(action: () => Promise<T>, reportError = notify): Promise<T | undefined> {
  service.state.error = "";
  try {
    return await action();
  } catch (error) {
    if (error instanceof ApiError && error.code === "AUTH_CHANGED")
      return undefined;
    service.state.error =
      error instanceof Error ? error.message : "操作失败，请重试";
    reportError(service.state.error);
    return undefined;
  }
}

export function useCampus() {
  return {
    state: service.state,
    isDemo: service.mode === "demo",
    activeBookings: computed(() =>
      service.state.bookings.filter(
        (b) => b.state === "PENDING_APPROVAL" || b.state === "RESERVED" || b.state === "CHECKED_IN",
      ),
    ),
    initialize: async (force = false) => {
      if (
        !["demo", "api"].includes(configuredMode) ||
        (!force && service.state.ready)
      )
        return;
      if (initializePromise) return initializePromise;
      service.state.loading = true;
      const task = (async () => {
        await run(() => service.load());
      })().finally(() => {
        if (initializePromise === task) {
          service.state.loading = false;
          initializePromise = undefined;
        }
      });
      initializePromise = task;
      return task;
    },
    reset: () => {
      clearTimeout(noticeTimer);
      initializePromise = undefined;
      service.reset();
    },
    loadBookings: async (...args: Parameters<typeof service.loadBookings>) =>
      (await run(async () => {
        await service.loadBookings(...args);
        return true;
      })) ?? false,
    recentSeatIds: service.recentSeatIds,
    loadAvailability: async (id: string, date: string) =>
      (await run(async () => {
        await service.loadAvailability(id, date);
        return true;
      })) ?? false,
    enterLibrary: async (...args: Parameters<typeof service.enterLibrary>) =>
      run(() => service.enterLibrary(...args)),
    leaveLibrary: async (...args: Parameters<typeof service.leaveLibrary>) =>
      run(() => service.leaveLibrary(...args)),
    cancelReservation: async (
      ...args: Parameters<typeof service.cancelReservation>
    ) => run(() => service.cancelReservation(...args)),
    checkInAtPlace: async (
      ...args: Parameters<typeof service.checkInAtPlace>
    ) => run(() => service.checkInAtPlace(...args)),
    checkOutAtPlace: async (
      ...args: Parameters<typeof service.checkOutAtPlace>
    ) => run(() => service.checkOutAtPlace(...args)),
    seatClosingText(id: string, date: string) {
      const end = service.closingHour(id, date);
      return end == null ? "暂无开放时间" : "开放至 " + formatHour(end);
    },
    slots: service.slots,
    freeMinutes: (id:string,date:string)=>service.freeMinutes?.(id,date) ?? [],
    isPeriodAvailable: service.isPeriodAvailable,
    blocks: service.blocks,
    reserve: async (resourceId: string, date: string, start: number, end?: number,
      reportError?: (message: string) => void, applicationReason?: string) =>
      (await run(() => service.reserve(resourceId, date, start, end, applicationReason), reportError)) ?? false,
    disableResource: async (
      ...args: Parameters<typeof service.disableResource>
    ) => run(() => service.disableResource(...args)),
    addOccupancy: async (...args: Parameters<typeof service.addOccupancy>) =>
      (await run(() => service.addOccupancy(...args))) ?? false,
    loadManagedResources: async (query: ManagedResourceQuery) =>
      run(() => service.loadManagedResources(query)),
    saveResource: async (resourceId: string | null, draft: ResourceDraft) =>
      run(() => service.saveResource(resourceId, draft)),
    loadSchedules: async (...args: Parameters<typeof service.loadSchedules>) =>
      (await run(async () => {
        await service.loadSchedules(...args);
        return true;
      })) ?? false,
    createSchedule: async (
      ...args: Parameters<typeof service.createSchedule>
    ) => (await run(() => service.createSchedule(...args))) ?? false,
    updateSchedule: async (
      ...args: Parameters<typeof service.updateSchedule>
    ) => (await run(() => service.updateSchedule(...args))) ?? false,
    deleteSchedule: async (
      ...args: Parameters<typeof service.deleteSchedule>
    ) => (await run(() => service.deleteSchedule(...args))) ?? false,
    previewScheduleImport: async (
      ...args: Parameters<typeof service.previewScheduleImport>
    ) => run(() => service.previewScheduleImport(...args)),
    confirmScheduleImport: async (
      ...args: Parameters<typeof service.confirmScheduleImport>
    ) => run(() => service.confirmScheduleImport(...args)),
    loadScheduleImportBatch: async (batchId: string) =>
      run(() => service.loadScheduleImportBatch(batchId)),
  };
}
