import assert from "node:assert/strict";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createServer } from "vite";
import * as XLSX from "xlsx";

const server = await createServer({
  // Keep SSR checks from invalidating the running development server cache.
  cacheDir: resolve(dirname(fileURLToPath(import.meta.url)), "../node_modules/.vite-checks", "check-schedule-import"),
  root: resolve(dirname(fileURLToPath(import.meta.url)), ".."),
  envDir: false,
  appType: "custom",
  mode: "test",
  server: { middlewareMode: true },
});
const originalFetch = globalThis.fetch;
try {
  const { parseImportFile } = await server.ssrLoadModule("/src/utils/importFile.ts");
  const csv = new File([
    'resourceId,date,startTime,endTime,note\r\n101,2026-11-29,10:00,11:00,"改课\r\n说明"\r\n\r\n,2026-11-29,10:00,11:00,缺少资源\r\n',
  ], "test.csv");
  const csvRows = await parseImportFile(csv);
  assert.deepEqual(csvRows.filter((r) => r.cells.some(Boolean)).map((r) => r.number), [1, 2, 5]);
  assert.equal(csvRows[1].cells[4], "改课\r\n说明");
  assert.equal(csvRows[3].cells[0], "");
  await assert.rejects(parseImportFile(new File(['note\r\n"unclosed'], "bad.csv")), /第 2 行/);

  const workbook = XLSX.utils.book_new();
  const sheet = XLSX.utils.aoa_to_sheet([
    ["resourceId", "date", "startTime", "endTime", "note"],
    ["9007199254740993", "2026-11-29", "10:00", "11:00", "补课"],
    [],
    ["", "2026-11-29", "14:00", "15:00", "缺少资源"],
  ]);
  XLSX.utils.book_append_sheet(workbook, sheet, "课表");
  const xlsxFile = new File([XLSX.write(workbook, { type: "array", bookType: "xlsx" })], "test.xlsx");
  const xlsxRows = await parseImportFile(xlsxFile);
  assert.deepEqual(xlsxRows.filter((r) => r.cells.some(Boolean)).map((r) => r.number), [1, 2, 4]);
  assert.equal(xlsxRows[1].cells[0], "9007199254740993");
  assert.equal(xlsxRows[3].cells[0], "");

  const { createApiCampusService } = await server.ssrLoadModule("/src/api/campusApi.ts");
  const { cancelReasonLabel } = await server.ssrLoadModule("/src/utils/presentation.ts");
  const service = createApiCampusService();
  assert.equal(cancelReasonLabel("COURSE_CONFLICT"), "课程冲突");
  const batchId = "9007199254740993";
  const payload = { importType: "DATE", fileName: "test.csv", rows: [], clientRequestId: "same-import" };
  const result = { batchId, successCount: 0, errorCount: 0, pendingCount: 1, duplicateCount: 0,
    written: [], errors: [], items: [{ status: "PENDING", affectedReservations: [] }] };
  let attempts = 0;
  function ok(data) {
    return new Response(JSON.stringify({ code: "OK", data }), { headers: { "Content-Type": "application/json" } });
  }
  globalThis.fetch = async (url, options) => {
    const path = new URL(String(url), "http://localhost").pathname;
    if (path.endsWith("/auth/csrf")) return ok({ token: "test-csrf", headerName: "X-XSRF-TOKEN" });
    if (path === `/api/v1/admin/schedule-imports/${batchId}`) return ok({ id: batchId, fileName: payload.fileName, result });
    assert.equal(path, "/api/v1/admin/schedule-imports/confirm");
    assert.equal(options.headers["X-XSRF-TOKEN"], "test-csrf");
    assert.deepEqual(JSON.parse(options.body), payload);
    if (++attempts === 1) throw new Error("response lost");
    return ok(result);
  };
  await assert.rejects(service.confirmScheduleImport(payload));
  assert.deepEqual(await service.confirmScheduleImport(payload), result);
  assert.deepEqual((await service.loadScheduleImportBatch(batchId)).result, result);
  console.log("PASS: CSV/XLSX source line numbers, string IDs, shared CSRF, import retry payload and batch results");
} finally {
  globalThis.fetch = originalFetch;
  await server.close();
}
