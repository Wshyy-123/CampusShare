import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createServer } from "vite";
import { createSSRApp, h } from "vue";
import { renderToString } from "@vue/server-renderer";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
async function runtime(mode) {
  return createServer({
  // Keep SSR checks from invalidating the running development server cache.
  cacheDir: resolve(dirname(fileURLToPath(import.meta.url)), "../node_modules/.vite-checks", "check-baseline"),
    root,
    mode: "test",
    envDir: false,
    appType: "custom",
    server: { middlewareMode: true },
    define: { "import.meta.env.VITE_DATA_MODE": JSON.stringify(mode) },
    plugins: [
      {
        name: "baseline-check-runtime",
        resolveId(id) {
          if (id === "virtual:baseline-router") return "\0baseline-router";
        },
        load(id) {
          if (id === "\0baseline-router")
            return "export { createRouter, createMemoryHistory } from 'vue-router'";
        },
      },
    ],
  });
}

const server = await runtime("demo");
const originalFetch = globalThis.fetch;
const originalNow = Date.now;
try {
  const { createDemoCampusService } = await server.ssrLoadModule(
    "/src/services/demoCampusService.ts",
  );
  const { localDate } = await server.ssrLoadModule(
    "/src/utils/presentation.ts",
  );
  const date = localDate();
  Date.now = () => Date.parse(`${date}T10:00:00+08:00`);
  const demo = createDemoCampusService();
  assert.equal(
    demo.slots("1", date).find((s) => s.start === 9).available,
    false,
    "past hour",
  );
  assert.equal(
    await demo.reserve("1", date, 9),
    false,
    "past request rejected",
  );
  const { hasStarted } = await server.ssrLoadModule(
    "/src/utils/bookingTime.ts",
  );
  assert.equal(hasStarted(date, 10, Date.now()), false, "exact start boundary");
  assert.equal(
    hasStarted(date, 10, Date.now() + 1),
    true,
    "one millisecond past start",
  );
  const tomorrow = localDate(new Date(Date.now() + 86400000));
  assert.ok(
    demo.slots("1", tomorrow).every((slot) => !slot.available),
    "tomorrow is not bookable",
  );
  assert.equal(
    await demo.reserve("1", tomorrow, 12),
    false,
    "future-day booking rejected in demo",
  );
  assert.deepEqual(
    new Set(demo.state.resources.filter(r => r.kind === "LIBRARY_SEAT").map(r => r.area)),
    new Set(["综合阅览区", "人文社科阅览区", "自然科学阅览区", "报刊阅览区", "电子阅览区"]),
  );
  assert.deepEqual(demo.slots("2", ""), []);
  assert.equal(await demo.reserve("2", date, 9), false, "teaching conflict");
  assert.equal(await demo.reserve("3", date, 14), false, "external conflict");
  assert.equal(
    await demo.reserve("1", date, 18),
    false,
    "maintenance conflict",
  );
  assert.equal(await demo.reserve("5", date, 12), false, "disabled resource");
  assert.equal(
    await demo.reserve("2", date, 18),
    false,
    "existing reservation",
  );
  assert.equal(
    await demo.reserve("2", date, 12),
    false,
    "classroom reason required",
  );
  assert.equal(await demo.reserve("2", date, 12, 13, "课程研讨"), true);
  assert.equal(demo.state.bookings[0].applicationReason, "课程研讨");
  const adminViewSource = await readFile(
    resolve(root, "src/views/ReservationAdminView.vue"),
    "utf8",
  );
  assert.match(
    adminViewSource,
    /applicationReason:\s*booking\.applicationReason\s*\?\?\s*null/,
    "admin demo rows keep the classroom application reason",
  );
  assert.equal(
    await demo.reserve("2", date, 12, 13, "课程研讨"),
    false,
    "duplicate",
  );
  assert.equal(
    demo.slots("2", date).find((s) => s.start === 13).available,
    true,
    "adjacent boundary",
  );
  assert.equal(
    await demo.addOccupancy("2", date, 12, 14, "TEACHING", ""),
    false,
  );
  assert.equal(
    await demo.addOccupancy("2", date, 13, 14, "TEACHING", ""),
    true,
  );
  assert.equal(
    demo.slots("2", date).find((s) => s.start === 13).available,
    false,
  );
  assert.equal(
    await demo.addOccupancy("2", date, 14, 13, "TEACHING", ""),
    false,
  );
  console.log(
    "PASS: demo exclusions, conflicts, adjacent intervals and shared occupancy",
  );

  const created = await demo.saveResource(null, {
    name: "演示新资源",
    location: "图书馆一楼",
    resourceType: "LIBRARY_SEAT",
    unitLabel: "A-99",
    enabled: true,
  });
  await assert.rejects(
    () =>
      demo.saveResource(null, {
        name: "换名称也不能重复",
        location: " 图书馆一楼 ",
        resourceType: "LIBRARY_SEAT",
        unitLabel: "ａ－９９",
        enabled: true,
      }),
    /已存在/,
  );
  const managedPage = await demo.loadManagedResources({
    page: 1,
    size: 20,
    keyword: "演示新资源",
  });
  assert.equal(managedPage.total, 1);
  assert.equal(managedPage.items[0].unitLabel, "A-99");
  await demo.saveResource(created.id, {
    name: "演示新资源（停用）",
    location: "图书馆一楼",
    resourceType: "LIBRARY_SEAT",
    unitLabel: "A-99",
    enabled: false,
  });
  const disabledPage = await demo.loadManagedResources({
    page: 1,
    size: 20,
    keyword: "停用",
  });
  assert.equal(disabledPage.total, 1);
  assert.equal(disabledPage.items[0].enabled, false);
  assert.equal(
    (await demo.loadManagedResources({ page: 2, size: 20 })).items.length,
    0,
  );
  console.log("PASS: demo resource maintenance stays in page memory only");

  const { request } = await server.ssrLoadModule("/src/api/request.ts");
  let calls = 0;
  globalThis.fetch = async () => {
    calls++;
    throw new Error("offline");
  };
  await assert.rejects(request("/reservations", { method: "POST" }), {
    code: "CSRF_REQUIRED",
  });
  assert.equal(calls, 0);
  await assert.rejects(request("//example.invalid"), { code: "INVALID_PATH" });
  await assert.rejects(request("/resources"), { code: "NETWORK_ERROR" });
  globalThis.fetch = async () =>
    new Response(JSON.stringify({ code: "FORBIDDEN", message: "无权限" }), {
      status: 403,
    });
  await assert.rejects(request("/resources"), {
    code: "FORBIDDEN",
    status: 403,
  });
  globalThis.fetch = async () => new Response("<html>broken</html>");
  await assert.rejects(request("/resources"), { code: "BAD_RESPONSE" });
  globalThis.fetch = async (url, options) => {
    assert.equal(url, "/api/v1/reservations");
    assert.equal(options.credentials, "same-origin");
    assert.equal(options.headers["X-CSRF-DEMO"], "test-token");
    assert.equal(options.headers.Authorization, undefined);
    return new Response(JSON.stringify({ code: "OK", data: { id: 42 } }));
  };
  assert.deepEqual(
    await request("/reservations", {
      method: "POST",
      body: { resourceId: 2 },
      csrf: { headerName: "X-CSRF-DEMO", token: "test-token" },
    }),
    { id: 42 },
  );
  globalThis.fetch = originalFetch;
  console.log(
    "PASS: request errors, no silent success, session/CSRF transport",
  );

  const { useCampus } = await server.ssrLoadModule(
    "/src/composables/useCampus.ts",
  );
  const campus = useCampus();
  await campus.initialize();
  assert.equal(
    await campus.reserve("2", date, 12, 13, undefined, "课程研讨"),
    true,
  );
  const App = (await server.ssrLoadModule("/src/App.vue")).default;
  const { navigationPages } = await server.ssrLoadModule(
    "/src/config/pages.ts",
  );
  assert.equal(
    new Set(navigationPages.map((p) => p.to)).size,
    navigationPages.length,
  );
  assert.equal(
    new Set(navigationPages.map((p) => p.name)).size,
    navigationPages.length,
  );
  const { createRouter, createMemoryHistory } = await server.ssrLoadModule(
    "virtual:baseline-router",
  );
  const expected = {
    "/profile": ["个人中心"],
    "/admin/overview": ["管理首页"],
    "/home": ["今天的安排", "预约场地", "图书馆座位"],
    "/resources": ["选择空间", "图书馆", "座位预约", "多元空间预约", "教室", "体育场所", "图书馆座位图"],
    "/bookings": ["本地演示预约", "12:00"],
    "/admin/schedules": ["占用时段管理", "模拟教务课表"],
    "/admin/resources": ["资源管理", "新增资源"],
    "/admin/reservations": ["预约总览", "场地分类", "图书馆", "教室", "体育场所"],
    "/admin/place-codes": ["地点码打印", "选择资源"],
  };
  for (const page of navigationPages) {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: navigationPages.map((p) => ({
        path: p.to,
        name: p.name,
        component: p.component,
        meta: { title: p.label },
      })),
    });
    await router.push(page.to);
    await router.isReady();
    const app = createSSRApp({ render: () => h(App) }).use(router);
    const html = await renderToString(app);
    assert.doesNotMatch(html, /校园工作台|让校园空间被好好使用|场景配图由 AI 生成/);
    if (page.to === "/resources") assert.doesNotMatch(html, /全部空间|图书馆选座|查看座位图|discovery-hero|reservation-preview|bottom-tip|EXPLORE \/ 选择空间/);
    if (page.to === "/bookings") {
      assert.match(html, /预约记录/);
      assert.doesNotMatch(html, /MY SCHEDULE|安排好每一段校园时间|查看使用安排|去发现空间</);
    }
    if (page.to === "/profile") assert.doesNotMatch(html, /换设备登录也能查看/);
    if (page.to === "/home") assert.doesNotMatch(html, /· 校园日程/);
    for (const content of [...expected[page.to], "前端交互演示"])
      assert.ok(html.includes(content), `${page.to}: ${content}`);
    console.log(`PASS: ${page.to} route and populated component rendering`);
  }
} finally {
  Date.now = originalNow;
  globalThis.fetch = originalFetch;
  await server.close();
}

const apiRuntime = await runtime("api");
try {
  const { useCampus } = await apiRuntime.ssrLoadModule(
    "/src/composables/useCampus.ts",
  );
  const api = useCampus();
  assert.equal(api.isDemo, false);
  await api.initialize();
  assert.equal(api.state.ready, false);
  assert.ok(api.state.error.includes("无法连接"));
  assert.deepEqual(api.state.resources, []);
  assert.deepEqual(api.state.bookings, []);
  assert.equal(await api.reserve("2", "2099-01-01", 12), false);
  assert.deepEqual(api.slots("2", "2099-01-01"), []);
  console.log(
    "PASS: offline API mode stays unavailable and never falls back to demo",
  );
} finally {
  await apiRuntime.close();
}
console.log(
  "Baseline checks passed. Browser layout, real API, authentication and lifecycle are not covered.",
);
