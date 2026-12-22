import type {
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
import { queryString, request } from "./http";

export const schedulesApi = {
  list(params: { resourceId?: string; date?: string }): Promise<Schedule[]> {
    return request<Schedule[]>(`/admin/schedules${queryString(params)}`);
  },

  create(payload: ScheduleCreatePayload): Promise<Schedule> {
    const resourceId = encodeURIComponent(payload.resourceId);
    if (["EXAM", "ACTIVITY", "OTHER"].includes(payload.type)) {
      const { type, startTime, endTime, note } = payload;
      return request<Schedule>(`/admin/resources/${resourceId}/occupancies`, {
        method: "POST", body: JSON.stringify({ type, startTime, endTime, note }),
      });
    }
    const body =
      payload.type === "OPEN"
        ? {
            startTime: payload.startTime,
            endTime: payload.endTime,
            note: payload.note,
          }
        : {
            startTime: payload.startTime,
            endTime: payload.endTime,
            reason: payload.note,
          };
    const path =
      payload.type === "OPEN"
        ? `/admin/resources/${resourceId}/openings`
        : `/admin/resources/${resourceId}/teaching-blocks`;
    return request<Schedule>(path, {
      method: "POST",
      body: JSON.stringify(body),
    });
  },

  update(
    scheduleId: string,
    payload: ScheduleUpdatePayload,
  ): Promise<Schedule> {
    return request<Schedule>(
      `/admin/schedules/${encodeURIComponent(scheduleId)}`,
      { method: "PUT", body: JSON.stringify(payload) },
    );
  },

  remove(scheduleId: string, type: ScheduleType): Promise<void> {
    return request<void>(
      `/admin/schedules/${encodeURIComponent(scheduleId)}${queryString({ type })}`,
      {
        method: "DELETE",
      },
    );
  },

  previewImport(payload: ImportPreviewRequestPayload): Promise<ImportPreviewResult> {
    return request<ImportPreviewResult>("/admin/schedule-imports/preview", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  confirmImport(payload: ImportConfirmPayload): Promise<ImportConfirmResult> {
    return request<ImportConfirmResult>("/admin/schedule-imports/confirm", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  importBatch(batchId: string): Promise<ImportBatch> {
    return request<ImportBatch>(`/admin/schedule-imports/${encodeURIComponent(batchId)}`);
  },
};
