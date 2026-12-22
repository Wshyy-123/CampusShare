import type {
  AdminReservation,
  PlaceScanPayload,
  CreateReservationPayload,
  PageData,
  Reservation,
  ReservationCategory,
} from "../types/api";
import { queryString, request } from "./http";

export const reservationsApi = {
  create(payload: CreateReservationPayload): Promise<Reservation> {
    return request<Reservation>("/reservations", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  review(reservationId: string, approved: boolean, reason?: string): Promise<void> {
    return request<void>(`/admin/reservations/${encodeURIComponent(reservationId)}/review`, {
      method: "POST",
      body: JSON.stringify({ approved, reason }),
    });
  },

  mine(params: {
    status?: string;
    category?: ReservationCategory;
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
    category?: ReservationCategory;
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
