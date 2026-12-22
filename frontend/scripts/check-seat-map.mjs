import assert from "node:assert/strict";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createServer } from "vite";
import { createSSRApp, h } from "vue";
import { renderToString } from "@vue/server-renderer";
import { createMemoryHistory, createRouter } from "vue-router";

const server = await createServer({
  // Keep SSR checks from invalidating the running development server cache.
  cacheDir: resolve(dirname(fileURLToPath(import.meta.url)), "../node_modules/.vite-checks", "check-seat-map"), root: resolve(dirname(fileURLToPath(import.meta.url)), ".."),
  envDir: false, mode: "test", appType: "custom", server: { middlewareMode: true } });
const originalFetch = globalThis.fetch;
const originalNow = Date.now;
try {
  const { localDate, dateAfter, formatDateTime } = await server.ssrLoadModule("/src/utils/presentation.ts");
  const day = localDate();
  const iso = (time, date = day) => `${date}T${time}:00+08:00`;
  const now = Date.parse(iso("08:00"));
  Date.now = () => now;
  const { timeToHour, validBookingRange } = await server.ssrLoadModule("/src/utils/bookingRange.ts");
  const { checkInDeadline, attendanceHint } = await server.ssrLoadModule("/src/utils/attendancePresentation.ts");
  assert.equal(timeToHour("09:30"), 9.5);
  assert.equal(timeToHour("09:10"), 9 + 10 / 60);
  assert.ok(Number.isNaN(timeToHour("24:00")));
  assert.ok(validBookingRange(day, 9.5, 12.5));
  assert.ok(!validBookingRange(day, 7, 9));
  assert.ok(!validBookingRange(day, 10, 9));
  assert.ok(validBookingRange(dateAfter(1), 9, 10));
  assert.ok(!validBookingRange(dateAfter(2), 9, 10));

  const { timelineSegments, pickTimelineRange } = await server.ssrLoadModule("/src/utils/bookingTimeline.ts");
  const available = [{ start: 8, end: 12 }, { start: 13, end: 18 }];
  const blocks = [{ start: 9, end: 10 }, { start: 12, end: 13 }];
  assert.deepEqual(
    timelineSegments(available, blocks, 10.5, false).map(({ start, end, style }) => [start, end, style]),
    [[0, 10.5, "past"], [10.5, 12, "free"], [12, 13, "occupied"],
      [13, 18, "free"], [18, 24, "closed"]],
  );
  assert.deepEqual(timelineSegments(available, blocks, 10.5, true), [
    { start: 0, end: 10.5, style: "past" }, { start: 10.5, end: 24, style: "closed" },
  ]);
  assert.deepEqual(timelineSegments([{ start: 20.25, end: 22 }], [{ start: 10, end: 10.75 }], 20.25, false), [
    { start: 0, end: 20.25, style: "past" }, { start: 20.25, end: 22, style: "free" },
    { start: 22, end: 24, style: "closed" },
  ]);
  assert.deepEqual(pickTimelineRange({ start: 10.5, end: 11 }, 0), { start: 10.5, end: 11 });
  assert.equal(pickTimelineRange({ start: 10 + 59.5 / 60, end: 11 }, 0), null);
  const { default: BookingTimeline } = await server.ssrLoadModule("/src/components/BookingTimeline.vue");
  const timelineHtml = await renderToString(createSSRApp({
    render: () => h(BookingTimeline, {
      date: day, now: Date.parse(iso("10:30")), available, blocks,
      selected: { start: 14, end: 15 }, interactive: true,
    }),
  }));
  assert.match(timelineHtml, /本次选择 14:00–15:00/);
  assert.match(timelineHtml, /<button[^>]*aria-label="选择时段，10:30–12:00 可预约"/);
  assert.match(timelineHtml, /aria-label="00:00–10:30 已过时"/);
  assert.match(timelineHtml, /aria-label="12:00–13:00 已占用"/);
  assert.match(timelineHtml, /aria-label="18:00–24:00 未开放"/);
  assert.doesNotMatch(timelineHtml, /<button[^>]*aria-label="[^"]*(已过时|已占用|未开放)/);
  assert.doesNotMatch(timelineHtml, /不可预约/);

  // Render the real form before the user has entered the classroom reason.
  const { default: form } = await server.ssrLoadModule("/src/views/ReservationCreateView.vue");
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: "/:id", component: form }] });
  await router.push("/501");
  async function renderSelection(reason, end = 15.75) {
    const app = createSSRApp({
      ...form,
      setup(props, ctx) {
        const state = form.setup(props, ctx);
        state.availability.value = {
          resource: { resourceId: "501", resourceType: "CLASSROOM", enabled: true, name: "A101" },
          availablePeriods: [{ startTime: iso("11:40"), endTime: iso("16:00") }],
          reservations: [], blocks: [], openings: [],
        };
        state.loading.value = false;
        state.selectRange({ start: 14.75, end });
        state.applicationReason.value = reason;
        return state;
      },
    });
    return renderToString(app.use(router));
  }
  for (const reason of ["", "课程研讨", "测".repeat(101)]) {
    const html = await renderSelection(reason);
    assert.match(html, /本次选择 14:45–15:45/);
    assert.match(html, /booking-segment selection/);
    const submit = html.match(/<button[^>]*type="submit"[^>]*>/)?.[0];
    assert.ok(submit);
    assert.equal(submit.includes("disabled"), reason !== "课程研讨");
  }
  assert.doesNotMatch(await renderSelection("课程研讨", 16.5), /booking-segment selection/);

  const { createApiCampusService } = await server.ssrLoadModule("/src/api/campusApi.ts");
  const id = "9007199254740993";
  const resource = { resourceId: id, name: "测试座位", location: "图书馆", resourceType: "LIBRARY_SEAT", unitLabel: "A-01", enabled: true };
  const interval = (start, end) => ({ startTime: iso(start), endTime: iso(end) });
  const stored = new Map();
  const posts = [];
  let lostResponse = true;
  let conflict = false;
  let unavailable = false;
  let availabilityReads = 0;
  const ok = data => new Response(JSON.stringify({ code: "OK", data }), { headers: { "Content-Type": "application/json" } });
  globalThis.fetch = async (url, options = {}) => {
    const path = new URL(String(url), "http://localhost").pathname;
    if (path.endsWith("/auth/csrf")) return ok({ token: "seat-csrf", headerName: "X-XSRF-TOKEN" });
    if (path.endsWith("/availability")) {
      availabilityReads++;
      return ok({ resource, date: day, openings: [interval("08:00", "22:00")], blocks: [], reservations: [],
        availablePeriods: unavailable ? [] : [interval("09:15", "12:45"), interval("13:00", "14:00")] });
    }
    if (path.endsWith("/reservations/mine")) return ok({ items: [...stored.values()], total: stored.size, page: 1, size: 20 });
    assert.equal(path, "/api/v1/reservations");
    assert.equal(options.headers["X-XSRF-TOKEN"], "seat-csrf");
    const body = JSON.parse(options.body);
    posts.push(body);
    assert.equal(body.resourceId, id);
    assert.equal(body.userId, undefined);
    if (conflict) {
      unavailable = true;
      return new Response(JSON.stringify({ code: "RESOURCE_UNAVAILABLE", message: "已被预约" }), { status: 409 });
    }
    if (!stored.has(body.clientRequestId)) stored.set(body.clientRequestId, {
      reservationId: String(stored.size + 1), resourceId: id, resourceName: resource.name,
      resourceType: resource.resourceType, location: resource.location, unitLabel: resource.unitLabel,
      startTime: body.startTime, endTime: body.endTime, status: "RESERVED", acceptedAt: iso("08:00"),
      arrivalDeadline: iso("08:30"), checkInAt: null, checkOutAt: null, cancelReason: null, createdAt: iso("08:00"),
    });
    if (lostResponse) { lostResponse = false; throw new Error("response lost"); }
    return ok(stored.get(body.clientRequestId));
  };
  const service = createApiCampusService();
  await service.loadAvailability(id, day);
  assert.ok(service.isPeriodAvailable(id, day, 9.5, 12.5));
  assert.ok(service.isPeriodAvailable(id, day, 9.25, 9.5));
  assert.ok(!service.isPeriodAvailable(id, day, 9, 10));
  assert.ok(!service.isPeriodAvailable(id, day, 12.5, 13.5));
  await assert.rejects(service.reserve(id, day, 9.5, 12.5), error => error.code === "NETWORK_ERROR");
  await service.reserve(id, day, 9.5, 11.5);
  await service.reserve(id, day, 9.5, 12.5);
  assert.notEqual(posts[0].clientRequestId, posts[1].clientRequestId);
  assert.equal(posts[0].clientRequestId, posts[2].clientRequestId);
  assert.equal(Date.parse(posts[0].startTime), Date.parse(iso("09:30")));
  assert.equal(Date.parse(posts[0].endTime), Date.parse(iso("12:30")));
  conflict = true;
  const before = availabilityReads;
  await assert.rejects(service.reserve(id, day, 13), /已被预约/);
  assert.ok(availabilityReads > before);
  assert.ok(!service.isPeriodAvailable(id, day, 13, 14));

  const { createDemoCampusService } = await server.ssrLoadModule("/src/services/demoCampusService.ts");
  const demo = createDemoCampusService();
  demo.state.occupancy = []; demo.state.bookings = [];
  const seat = demo.state.resources.find(space => space.kind === "LIBRARY_SEAT");
  seat.open = 8; seat.close = 22;
  assert.ok(await demo.reserve(seat.id, day, 9.5, 12.5));
  assert.equal(demo.state.bookings[0].end, 12.5);
  assert.ok(!demo.isPeriodAvailable(seat.id, day, 10, 11));
  assert.ok(demo.isPeriodAvailable(seat.id, day, 12.5, 13));

  assert.equal(checkInDeadline({ resourceType: "DISCUSSION_ROOM", arrivalDeadline: iso("08:30") }), null);
  assert.equal(checkInDeadline({ resourceType: "LIBRARY_SEAT", arrivalDeadline: iso("08:30"), endTime: iso("08:15") }), iso("08:30"));
  const classroom = { resourceType: "CLASSROOM", status: "RESERVED", startTime: iso("10:00"), endTime: iso("10:05"), arrivalDeadline: iso("10:15") };
  assert.equal(Date.parse(checkInDeadline(classroom)), Date.parse(iso("10:05")));
  assert.ok(formatDateTime(checkInDeadline(classroom)).endsWith("10:05"));
  assert.match(attendanceHint(classroom, Date.parse(iso("09:00"))), /09:55 起到场扫码签到/);
  assert.match(attendanceHint(classroom, Date.parse(iso("10:05"))), /窗口已结束/);
  assert.match(attendanceHint({ ...classroom, status: "CHECKED_IN" }, now), /自动完成并释放/);
  assert.doesNotMatch(attendanceHint({ ...classroom, status: "CHECKED_IN" }, now), /签退/);
  console.log("PASS: precise seat ranges, API payload/retry/409 refresh, demo overlap, deadline and attendance boundaries");
} finally {
  globalThis.fetch = originalFetch;
  Date.now = originalNow;
  await server.close();
}
