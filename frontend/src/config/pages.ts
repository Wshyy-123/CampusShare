// 同学增加主功能时，在这里注册页面、标题与导航；局部表单使用弹窗，不额外开浏览器窗口。
export const navigationPages = [
  {
    to: "/home", name: "home", label: "首页", icon: "home",
    roles: ["STUDENT", "TEACHER"],
    component: () => import("../views/HomeView.vue"),
  },
  {
    to: "/admin/overview", name: "admin-overview", label: "管理首页", icon: "dashboard",
    roles: ["RESOURCE_ADMIN"],
    component: () => import("../views/AdminOverviewView.vue"),
  },
  {
    to: "/resources",
    name: "resources",
    label: "发现空间",
    adminLabel: "查看空间",
    icon: "compass",
    component: () => import("../views/ResourceExplorer.vue"),
  },
  {
    to: "/bookings",
    name: "bookings",
    label: "我的预约",
    icon: "calendar",
    roles: ["STUDENT", "TEACHER"],
    component: () => import("../views/MyReservations.vue"),
  },
  {
    to: "/profile", name: "profile", label: "个人中心", icon: "user",
    roles: ["STUDENT", "TEACHER"],
    component: () => import("../views/MemberView.vue"),
  },
  {
    to: "/admin/reservations",
    name: "admin-reservations",
    label: "预约查询",
    icon: "clipboard",
    roles: ["RESOURCE_ADMIN"],
    component: () => import("../views/ReservationAdminView.vue"),
  },
  {
    to: "/admin/resources",
    name: "resource-management",
    label: "资源管理",
    icon: "layers",
    roles: ["RESOURCE_ADMIN"],
    component: () => import("../views/ResourceManagementView.vue"),
  },
  {
    to: "/admin/place-codes",
    name: "place-code-print",
    label: "地点码打印",
    icon: "qr",
    roles: ["RESOURCE_ADMIN"],
    component: () => import("../views/PlaceCodePrintView.vue"),
  },
];
