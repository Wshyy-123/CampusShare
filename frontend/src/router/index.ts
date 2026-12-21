import { createRouter, createWebHistory } from "vue-router";
import { navigationPages } from "../config/pages";
import { authState, restoreAuth, clearAuth } from "../stores/auth";
import { setUnauthorizedHandler } from "../api/http";
import { useCampus, notify } from "../composables/useCampus";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", redirect: "/home" },
    ...navigationPages.map((page) => ({
      path: page.to,
      name: page.name,
      component: page.component,
      meta: {
        title: page.label,
        roles: "roles" in page ? page.roles : undefined,
      },
    })),
    {
      path: "/login",
      name: "login",
      component: () => import("../views/LoginView.vue"),
      meta: { title: "登录", public: true },
    },
    {
      path: "/resources/:id/reserve",
      component: () => import("../views/ReservationCreateView.vue"),
      meta: { title: "预约资源", roles: ["STUDENT", "TEACHER"] },
    },
    {
      path: "/bookings/:id",
      name: "booking-detail",
      component: () => import("../views/ReservationDetailView.vue"),
      meta: { title: "预约详情", roles: ["STUDENT", "TEACHER"] },
    },
    {
      path: "/places/:id",
      name: "place-attendance",
      component: () => import("../views/PlaceAttendanceView.vue"),
      meta: { title: "地点签到" },
    },
    { path: "/reservations", redirect: "/bookings" },
    {
      path: "/reservations/:id",
      redirect: (to) => `/bookings/${String(to.params.id)}`,
    },
    {
      path: "/admin/schedules",
      redirect: (to) => ({
        name: "resource-management",
        query: { ...to.query, view: "schedules" },
      }),
    },
    { path: "/:pathMatch(.*)*", redirect: "/resources" },
  ],
  scrollBehavior: () => ({ top: 0 }),
});

const campus = useCampus();
setUnauthorizedHandler(() => {
  clearAuth();
  campus.reset();
  if (
    router.currentRoute.value.matched.length &&
    router.currentRoute.value.path !== "/login"
  )
    void router.replace({
      path: "/login",
      query: { redirect: router.currentRoute.value.fullPath },
    });
});
router.beforeEach(async (to) => {
  if (campus.isDemo || to.meta.public) return true;
  await restoreAuth();
  if (!authState.user)
    return { path: "/login", query: { redirect: to.fullPath } };
  if (
    Array.isArray(to.meta.roles) &&
    !to.meta.roles.includes(authState.user.role)
  ) {
    if (authState.user.role === "RESOURCE_ADMIN" &&
        (to.name === "home" || to.name === "bookings" || to.name === "booking-detail")) {
      return { name: to.name==="home" ? "admin-overview" : "admin-reservations", replace: true };
    }
    notify("当前账号无权访问该页面。");
    return "/resources";
  }
  await campus.initialize();
  if (!authState.user)
    return { path: "/login", query: { redirect: to.fullPath } };
  return true;
});
export default router;
