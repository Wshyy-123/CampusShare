import { HttpError } from "./http";
import type { ReservationCategory } from "../types/api";

type ExportFormat = "xlsx" | "csv";

function filenameFrom(disposition: string | null, fallback: string): string {
  if (!disposition) return fallback;
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
  if (encoded) {
    try {
      return decodeURIComponent(encoded[1]);
    } catch {
      return fallback;
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(disposition);
  return plain ? plain[1] : fallback;
}

async function download(path: string, fallbackName: string): Promise<void> {
  const response = await fetch(`/api/v1${path}`, { credentials: "same-origin" });
  if (!response.ok) {
    let message = `导出失败（HTTP ${response.status}）`;
    try {
      const body = (await response.json()) as { message?: string };
      if (body?.message) message = body.message;
    } catch {
      // 非 JSON 响应时保留默认提示
    }
    throw new HttpError("EXPORT_FAILED", message);
  }
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filenameFrom(
    response.headers.get("Content-Disposition"),
    fallbackName,
  );
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

export const exportsApi = {
  reservations(
    format: ExportFormat,
    filters: { category?: ReservationCategory; location?: string; date?: string; status?: string },
  ): Promise<void> {
    const params = new URLSearchParams({ format });
    if (filters.category) params.set("category", filters.category);
    if (filters.location) params.set("location", filters.location);
    if (filters.date) params.set("date", filters.date);
    if (filters.status) params.set("status", filters.status);
    return download(
      `/admin/exports/reservations?${params.toString()}`,
      `预约记录.${format}`,
    );
  },

  schedules(
    format: ExportFormat,
    filters: { resourceId?: string; date?: string },
  ): Promise<void> {
    const params = new URLSearchParams({ format });
    if (filters.resourceId) params.set("resourceId", filters.resourceId);
    if (filters.date) params.set("date", filters.date);
    return download(
      `/admin/exports/schedules?${params.toString()}`,
      `课表.${format}`,
    );
  },
};
