import { computed, shallowRef } from "vue";
import { request } from "../api/http";
import { reservationsApi } from "../api/reservations";
import { authState } from "../stores/auth";
import type { CurrentUser } from "../types/api";

interface Overview {
  today: number;
  inUse: number;
  enabled: number;
}

interface ReviewSnapshot {
  user: CurrentUser;
  overview?: Overview;
  classrooms?: number;
  careers?: number;
  appeals?: number;
}

const snapshot = shallowRef<ReviewSnapshot>();
let pending: { user: CurrentUser; promise: Promise<void> } | undefined;

export function refreshReviewTasks(afterReview = false): Promise<void> {
  const user = authState.user;
  if (user?.role !== "RESOURCE_ADMIN") return Promise.resolve();
  if (!afterReview && pending?.user === user) return pending.promise;

  const promise = Promise.allSettled([
    request<Overview & { records: { decision: string | null }[] }>("/admin/credit")
      .then(({ records, today, inUse, enabled }) => ({
        overview: { today, inUse, enabled },
        appeals: records.filter((record) => record.decision === "PENDING").length,
      })),
    reservationsApi.adminList({ category: "CLASSROOM", status: "PENDING_APPROVAL", page: 1, size: 1 })
      .then(({ total }) => total),
    request<{ items: unknown[] }>("/library/spaces")
      .then(({ items }) => items.length),
  ]).then(([summary, classrooms, careers]) => {
    if (pending?.promise !== promise || authState.user !== user) return;
    snapshot.value = {
      user,
      overview: summary.status === "fulfilled" ? summary.value.overview : undefined,
      appeals: summary.status === "fulfilled" ? summary.value.appeals : undefined,
      classrooms: classrooms.status === "fulfilled" ? classrooms.value : undefined,
      careers: careers.status === "fulfilled" ? careers.value : undefined,
    };
  }).finally(() => {
    if (pending?.promise === promise) pending = undefined;
  });
  pending = { user, promise };
  return promise;
}

export function useReviewTasks() {
  const current = computed(() => snapshot.value?.user === authState.user ? snapshot.value : undefined);
  const overview = computed(() => current.value?.overview);
  const tasks = computed(() => [
    {
      label: "教室预约审批",
      icon: "classroom",
      count: current.value?.classrooms,
      to: { name: "admin-reservations", query: { category: "CLASSROOM", status: "PENDING_APPROVAL" } },
    },
    {
      label: "职达空间审核",
      icon: "clipboard",
      count: current.value?.careers,
      to: { name: "admin-reservations", query: { section: "career" } },
    },
    {
      label: "信用申诉审核",
      icon: "shield",
      count: current.value?.appeals,
      to: { name: "admin-reservations", query: { section: "credit" } },
    },
  ]);
  return { overview, tasks };
}
