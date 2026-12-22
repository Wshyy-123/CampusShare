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
        transform(code, id) {
          if (id.endsWith("/src/router/index.ts")) {
            return code.replaceAll("createWebHistory", "createMemoryHistory");
          }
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
    demo.slots("1", tomorrow).some((slot) => slot.available),
    "tomorrow is bookable",
  );
  assert.equal(
    await demo.reserve("1", localDate(new Date(Date.now() + 2 * 86400000)), 12),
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
    "/admin/overview": ["管理首页", "待办审核", "教室预约审批", "职达空间审核", "信用申诉审核", "近期预约"],
    "/home": ["今天的安排", "预约场地", "图书馆座位"],
    "/resources": ["选择空间", "图书馆", "座位预约", "多元空间预约", "教室", "体育场所", "图书馆座位图"],
    "/bookings": ["预约场地分类", "图书馆", "教室", "体育场所", "本地演示预约", "09:00"],
    "/admin/resources": ["资源管理", "新增资源", "资源列表", "时段安排"],
    "/admin/reservations": ["预约总览", "场地分类", "教室", "体育场所", "职达空间审核", "申诉审核"],
    "/admin/place-codes": ["地点码打印", "选择资源", "地点码分类", "体育场", "静音舱"],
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
      assert.doesNotMatch(html, /待审批|12:00—13:00/);
      assert.doesNotMatch(html, /MY SCHEDULE|安排好每一段校园时间|查看使用安排|去发现空间</);
    }
    if (page.to === "/profile") assert.doesNotMatch(html, /换设备登录也能查看/);
    if (page.to === "/home") assert.doesNotMatch(html, /· 校园日程/);
    for (const content of [...expected[page.to], "前端交互演示"])
      assert.ok(html.includes(content), `${page.to}: ${content}`);
    console.log(`PASS: ${page.to} route and populated component rendering`);
  }
  const reservations = navigationPages.find((page) => page.name === "admin-reservations");
  const reviewRouter = createRouter({
    history: createMemoryHistory(),
    routes: navigationPages.map((p) => ({ path: p.to, name: p.name, component: p.component })),
  });
  for (const [section, content] of [
    ["career", "career-reviews-title"],
    ["credit", "请在 API 模式登录查看真实记录"],
  ]) {
    await reviewRouter.push({ name: reservations.name, query: { section } });
    const html = await renderToString(createSSRApp({ render: () => h(App) }).use(reviewRouter));
    assert.ok(html.includes(content), `${section} review panel`);
    assert.doesNotMatch(html, /aria-label="场地分类"/);
  }
  await reviewRouter.push({
    name: reservations.name,
    query: { category: "CLASSROOM", status: "PENDING_APPROVAL" },
  });
  const pendingHtml = await renderToString(createSSRApp({ render: () => h(App) }).use(reviewRouter));
  assert.ok(/aria-pressed="true"[^>]*>\s*教室<\/button>/.test(pendingHtml), "classroom category selected from overview");
  assert.ok(/<option value="PENDING_APPROVAL"[^>]*\bselected\b[^>]*>/.test(pendingHtml), "pending status selected from overview");
  console.log("PASS: direct career and credit review links render in reservation queries");
  await campus.loadSchedules(date, "2");
  const managementRouter = (await server.ssrLoadModule("/src/router/index.ts")).default;
  await managementRouter.push("/admin/schedules?resourceId=2");
  const managementRoute = managementRouter.currentRoute.value;
  assert.equal(managementRoute.path, "/admin/resources");
  assert.deepEqual(managementRoute.query, { view: "schedules", resourceId: "2" });
  assert.deepEqual(managementRoute.meta.roles, ["RESOURCE_ADMIN"]);
  const renderManagement = () => renderToString(createSSRApp({ render: () => h(App) }).use(managementRouter));
  const scheduleHtml = await renderManagement();
  assert.ok(/<option value="2"[^>]*\bselected\b/.test(scheduleHtml), "resource selected from a schedule link");
  assert.match(scheduleHtml, /模拟教务课表/);
  assert.match(scheduleHtml, /临时停用/);
  assert.match(scheduleHtml, /全部资源/);
  assert.doesNotMatch(scheduleHtml, /href="\/admin\/schedules"|新增资源/);
  await managementRouter.replace({ name: "resource-management", query: { view: "schedules" } });
  const allSchedules = await renderManagement();
  assert.ok(/<option value=""[^>]*\bselected\b[^>]*>全部资源<\/option>/.test(allSchedules));
  console.log("PASS: schedules redirect, resource filter, all resources and single administration entry");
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
  const { authState } = await apiRuntime.ssrLoadModule("/src/stores/auth.ts");
  const { navigationPages } = await apiRuntime.ssrLoadModule("/src/config/pages.ts");
  const { createRouter, createMemoryHistory } = await apiRuntime.ssrLoadModule("virtual:baseline-router");
  const App = (await apiRuntime.ssrLoadModule("/src/App.vue")).default;
  const router = createRouter({
    history: createMemoryHistory(),
    routes: navigationPages.map((p) => ({ path: p.to, name: p.name, component: p.component })),
  });
  await router.push("/admin/overview");
  authState.user = { id: "1", account: "admin", displayName: "管理员", role: "RESOURCE_ADMIN" };
  const html = await renderToString(createSSRApp({ render: () => h(App) }).use(router));
  const nav = html.match(/<nav class="main-nav"[^>]*>(.*?)<\/nav>/s)?.[1];
  assert.ok(nav && nav.indexOf("管理首页") >= 0 && nav.indexOf("查看空间") > nav.indexOf("管理首页"));
  assert.doesNotMatch(nav, /发现空间/);
  assert.doesNotMatch(html, /职达空间审核与静音舱二维码|违规与申诉管理/);
  const adminIconPaths = [...nav.matchAll(/<path d="([^"]+)"/g)].map((match) => match[1]);
  assert.equal(adminIconPaths.length, 5);
  assert.equal(new Set(adminIconPaths).size, adminIconPaths.length, "administrator navigation renders distinct icons");
  console.log("PASS: administrator sidebar order and overview");

  const { refreshReviewTasks } = await apiRuntime.ssrLoadModule("/src/composables/useReviewTasks.ts");
  const accountBar = async () => {
    const page = await renderToString(createSSRApp({ render: () => h(App) }).use(router));
    return page.match(/<header class="topbar"[^>]*>(.*?)<\/header>/s)[1];
  };
  const pending = { classrooms: 0, careers: 0, appeals: 0 };
  const endpoints = [];
  globalThis.fetch = async (path) => {
    endpoints.push(path);
    const data = path === "/api/v1/admin/credit"
      ? { today: 2, inUse: 1, enabled: 10, records: Array.from({ length: pending.appeals }, () => ({ decision: "PENDING" })) }
      : path === "/api/v1/library/spaces"
        ? { items: Array.from({ length: pending.careers }, () => ({})) }
        : path.includes("category=CLASSROOM&status=PENDING_APPROVAL")
          ? { total: pending.classrooms, items: [] }
          : undefined;
    assert.ok(data, `unexpected request ${path}`);
    return new Response(JSON.stringify({ code: "OK", data }));
  };
  await Promise.all([refreshReviewTasks(), refreshReviewTasks()]);
  assert.equal(endpoints.length, 3, "overview and topbar share a refresh");
  const emptyBar = await accountBar();
  assert.doesNotMatch(emptyBar, /待办审核/);
  assert.equal(emptyBar.match(/资源管理员/g)?.length, 1);
  assert.doesNotMatch(emptyBar, /class="avatar"/);

  pending.classrooms = 2;
  await refreshReviewTasks(true);
  const classroomBar = await accountBar();
  assert.match(classroomBar, /href="\/admin\/reservations\?category=CLASSROOM&amp;status=PENDING_APPROVAL"/);
  assert.match(classroomBar, /待办审核[^<]*<span[^>]*>2<\/span>/);
  assert.doesNotMatch(classroomBar, /<details/);

  pending.careers = 1;
  pending.appeals = 1;
  await refreshReviewTasks(true);
  const multipleBar = await accountBar();
  assert.match(multipleBar, /<details/);
  assert.match(multipleBar, /待办审核[^<]*<span[^>]*>4<\/span>/);
  assert.match(multipleBar, /href="\/admin\/reservations\?section=career"/);
  assert.match(multipleBar, /href="\/admin\/reservations\?section=credit"/);

  Object.assign(pending, { classrooms: 0, careers: 0, appeals: 0 });
  await refreshReviewTasks(true);
  assert.doesNotMatch(await accountBar(), /待办审核/);
  authState.user = { id: "2", account: "student", displayName: "张三", role: "STUDENT" };
  const priorCalls = endpoints.length;
  await refreshReviewTasks();
  assert.equal(endpoints.length, priorCalls);
  const studentBar = await accountBar();
  assert.doesNotMatch(studentBar, /待办审核|资源管理员|class="avatar"/);
  assert.match(studentBar, /张三\s*<small>学生<\/small>/);
  assert.match(studentBar, /退出/);
  authState.user = { id: "3", account: "teacher", displayName: "王老师", role: "TEACHER" };
  const teacherBar = await accountBar();
  assert.doesNotMatch(teacherBar, /待办审核|资源管理员|class="avatar"/);
  assert.match(teacherBar, /王老师\s*<small>教师<\/small>/);
  assert.match(teacherBar, /退出/);
  console.log("PASS: review count visibility, direct and grouped links, refresh and admin-only transport");
} finally {
  globalThis.fetch = originalFetch;
  await apiRuntime.close();
}
console.log(
  "Baseline checks passed. Browser layout, real API, authentication and lifecycle are not covered.",
);
