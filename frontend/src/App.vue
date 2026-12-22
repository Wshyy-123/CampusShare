<script setup lang="ts">
import { computed, onMounted, ref, watchPostEffect } from "vue";
import { RouterLink, RouterView, useRoute, useRouter } from "vue-router";
import AppIcon from "./components/common/AppIcon.vue";
import CampusTower from "./components/CampusTower.vue";
import AdminReviewReminder from "./components/AdminReviewReminder.vue";
import ThemeToggle from "./components/common/ThemeToggle.vue";
import { useCampus, notify } from "./composables/useCampus";
import { authState, logout, roleLabel } from "./stores/auth";
import { navigationPages } from "./config/pages";
import { shouldShowGuide, snoozeGuide } from "./utils/loginGuide";

const { state, activeBookings, isDemo, initialize } = useCampus();
onMounted(() => {
  if (isDemo || authState.user) void initialize();
});
const route = useRoute();
const showWorkspace = computed(
  () => route.name !== "login" && (isDemo || !!authState.user),
);
const isAdmin = computed(() => !isDemo && authState.user?.role === "RESOURCE_ADMIN");
const scopeDialog = ref<HTMLDialogElement | null>(null);
const campus = useCampus();
const router = useRouter();
const signingOut = ref(false);
// Only an explicit login queues the guide. Wait for its destination to render.
watchPostEffect(() => {
  const dialog = scopeDialog.value;
  if (!dialog || isDemo) return;
  const user = authState.user;
  if (!user || route.name === "login") {
    if (dialog.open) dialog.close();
    return;
  }
  if (!authState.loginGuidePending) return;
  authState.loginGuidePending = false;
  if (!dialog.open && shouldShowGuide(user.id)) dialog.showModal();
});

function dismissGuide(period?: "today" | "week") {
  if (period && authState.user && !snoozeGuide(authState.user.id, period)) {
    notify("浏览器未能保存设置，下次登录时仍会显示说明。");
  }
  scopeDialog.value?.close();
}
const nav = computed(() =>
  navigationPages.filter(
    (page) =>
      isDemo ||
      !("roles" in page) ||
      (authState.user && page.roles?.includes(authState.user.role)),
  ).map((page) => ({
    ...page,
    label: authState.user?.role === "RESOURCE_ADMIN" && "adminLabel" in page
      ? page.adminLabel
      : page.label,
  })),
);
async function signOut() {
  signingOut.value = true;
  try {
    await logout();
    campus.reset();
    await router.replace("/login");
  } catch (error) {
    notify(error instanceof Error ? error.message : "退出失败，请重试");
  } finally {
    signingOut.value = false;
  }
}
</script>

<template>
  <a class="skip-link" href="#main-content">跳转到内容</a>
  <div class="app-shell" :class="{ 'place-code-print': route.name === 'place-code-print' }">
    <aside v-if="showWorkspace" class="sidebar">
      <RouterLink class="brand" to="/home" aria-label="校享首页"
        ><span class="brand-mark"><span /><span /><span /><span /></span
        ><span>校享<span class="brand-en">CAMPUSSHARE</span></span></RouterLink
      >
      <nav class="main-nav" aria-label="主导航">
        <RouterLink v-for="item in nav" :key="item.to" :to="item.to"
          ><AppIcon :name="item.icon" class="nav-icon" /><span>{{ item.label }}</span
          ><span v-if="isDemo && item.to === '/bookings'" class="nav-count">{{
            activeBookings.length
          }}</span></RouterLink
        >
      </nav>
      <CampusTower />
      <div class="sidebar-footer">
        <span class="small-brand" aria-hidden="true">C.</span>
        <span>校园公共场地预约平台</span>
      </div>
    </aside>
    <div class="main-shell" :class="{ 'login-shell': route.name === 'login' }">
      <header v-if="showWorkspace" class="topbar">
        <AdminReviewReminder v-if="isAdmin" />
        <div
          v-if="!isDemo && authState.user"
          class="sync-status"
          :class="{ 'sync-error': state.error }"
        >
          <span />{{
            state.error ? "同步异常" : state.ready ? "已同步" : "正在同步"
          }}
        </div>
        <ThemeToggle />
        <div class="profile">
          <span class="profile-name" :class="{ 'profile-admin-name': isAdmin, 'profile-demo-name': isDemo }">
            {{ isDemo ? "演示访客" : isAdmin ? "资源管理员" : authState.user?.displayName }}
            <small v-if="isDemo">学生视角</small>
            <small v-else-if="authState.user && !isAdmin">{{ roleLabel(authState.user.role) }}</small>
          </span>
          <span v-if="isDemo" class="avatar" aria-hidden="true">访</span>
          <button
            v-if="!isDemo && authState.user"
            class="button secondary session-button"
            :disabled="signingOut"
            @click="signOut"
          >
            {{ signingOut ? "退出中…" : "退出" }}
          </button>
        </div>
      </header>
      <div v-if="isDemo" class="demo-banner">
        <span class="demo-dot" /><span
          ><strong>{{ isDemo ? "前端交互演示" : "后端接口模式" }}</strong
          ><span class="banner-extra">{{
            isDemo
              ? " · 当前为模拟数据，未连接后端"
              : " · 登录与预约以服务端结果为准"
          }}</span></span
        ><button @click="scopeDialog?.showModal()">
          查看说明 <AppIcon name="arrow" :size="14" />
        </button>
      </div>
      <main id="main-content" class="main-content">
        <div v-if="state.error" class="inline-note" role="alert">
          {{ state.error }}
          <button v-if="!state.ready && !state.loading && !isDemo" class="button secondary" @click="initialize(true)">重新同步</button>
        </div>
        <RouterView :key="route.path" />
      </main>
    </div>
    <div v-if="state.notice" class="toast" role="status">
      <AppIcon name="info" :size="18" />{{ state.notice }}
    </div>
    <dialog
      ref="scopeDialog"
      class="modal scope-modal"
      aria-labelledby="scope-title"
      aria-describedby="scope-intro"
      @click.self="dismissGuide()"
    >
      <div class="guide-content">
        <div class="modal-heading">
          <div>
            <span class="eyebrow">CAMPUS GUIDE</span>
            <h2 id="scope-title">预约使用说明</h2>
          </div>
          <button
            type="button"
            class="icon-button"
            aria-label="关闭说明"
            @click="dismissGuide()"
          >
            <AppIcon name="close" />
          </button>
        </div>
        <p id="scope-intro" class="muted">
          {{ authState.user?.role === "RESOURCE_ADMIN"
            ? "管理员可维护场地和课表、查询预约。预约请使用学生或教师账号。"
            : "图书馆、教室和体育场地均可预约今天或明天。" }}
        </p>
        <div class="scope-item">
          <AppIcon name="book" />
          <div>
            <strong>图书馆座位</strong>
            <p>
              每日 07:00 开放今天和明天的座位。馆内预约当天自动签到，馆外以详情的到馆期限为准。次日预约须次日 08:00 前入馆。签到前且未到截止时间可取消，暂离保留 60 分钟。
            </p>
          </div>
        </div>
        <div class="scope-item">
          <AppIcon name="classroom" />
          <div>
            <strong>教室与体育场地</strong>
            <p>
              开始前且未签到可取消。预约开始前 5 分钟至开始后 15 分钟，可用预约账号扫描现场地点码签到，须在预约结束前完成。逾期未签到会自动取消。
            </p>
          </div>
        </div>
        <div class="scope-item">
          <AppIcon name="calendar" />
          <div>
            <strong>图书馆多元空间</strong>
            <p>
              研讨间、职达空间和静音舱每天合计限约一次。开始前后 15 分钟签到，累计 3 次违约暂停多元空间预约 7 天。
            </p>
          </div>
        </div>
        <p v-if="isDemo" class="inline-note">
          当前为演示模式，操作仅保存在当前页面。
        </p>
        <div class="guide-actions">
          <template v-if="!isDemo">
            <button type="button" class="button secondary" @click="dismissGuide('today')">今日不再提示</button>
            <button type="button" class="button secondary" @click="dismissGuide('week')">七天不再提示</button>
          </template>
          <button type="button" class="button primary" @click="dismissGuide()">关闭</button>
        </div>
      </div>
    </dialog>
  </div>
</template>
