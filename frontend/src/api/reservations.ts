import type {
  AdminReservation,
  PlaceScanPayload,
  CreateReservationPayload,
  PageData,
  Reservation,
} from "../types/api";
import { confirmOverlap } from "../utils/confirmOverlap";
import { HttpError, queryString, request } from "./http";

export const reservationsApi = {
  async create(payload: CreateReservationPayload): Promise<Reservation> {
    let overlapConfirmation: string | undefined;
    for (;;) {
      try {
        return await request<Reservation>("/reservations", {
          method: "POST", body: JSON.stringify({ ...payload, overlapConfirmation }),
        });
      } catch (error) {
        if (!(error instanceof HttpError) || error.code !== "PERSONAL_OVERLAP" ||
            typeof error.data !== "string" || error.data === overlapConfirmation) throw error;
        if (!await confirmOverlap(error.message)) throw new HttpError("EDIT_BOOKING", "已返回修改，未提交预约");
        overlapConfirmation = error.data;
      }
    }
  },

  mine(params: {
    status?: string;
    page?: number;
    size?: number;
  }): Promise<PageData<Reservation>> {
    return request<PageData<Reservation>>(
      `/reservations/mine${queryString(params)}`,
    );
  },

  detail(reservationId: string): Promise<Reservation> {
    return request<Reservation>(
      `/reservations/${encodeURIComponent(reservationId)}`,
    );
  },

  adminList(params: {
    location?: string;
    date?: string;
    status?: string;
    page?: number;
    size?: number;
  }): Promise<PageData<AdminReservation>> {
    return request<PageData<AdminReservation>>(
      `/admin/reservations${queryString(params)}`,
    );
  },

  // XIA-7/13：体育或教室预约使用前取消，成功后返回最新预约详情
  cancel(reservationId: string): Promise<Reservation> {
    return request<Reservation>(
      `/reservations/${encodeURIComponent(reservationId)}/cancel`,
      { method: "POST" },
    );
  },

  // XIA-8：体育扫码签到
  checkIn(reservationId: string, scan: PlaceScanPayload): Promise<Reservation> {
    return request<Reservation>(
      `/reservations/${encodeURIComponent(reservationId)}/check-in`,
      { method: "POST", body: JSON.stringify(scan) },
    );
  },

  // XIA-8：体育扫码签退
  checkOut(
    reservationId: string,
    scan: PlaceScanPayload,
  ): Promise<Reservation> {
    return request<Reservation>(
      `/reservations/${encodeURIComponent(reservationId)}/check-out`,
      { method: "POST", body: JSON.stringify(scan) },
    );
  },
};
