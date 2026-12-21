<script setup lang="ts">
import { onMounted, ref } from "vue";
import { errorMessage, request } from "../api/http";
import { useCampus } from "../composables/useCampus";
import { refreshReviewTasks } from "../composables/useReviewTasks";

interface PendingApplication {
  id: string;
  name: string;
  begin: string;
  finish: string;
}

const { isDemo } = useCampus();
const applications = ref<PendingApplication[]>([]);
const selected = ref<PendingApplication>();
const proof = ref("");
const note = ref("");
const dialog = ref<HTMLDialogElement>();
const loading = ref(false);
const busy = ref(false);
const error = ref("");
const reviewError = ref("");
const message = ref("");

async function load() {
  if (isDemo || loading.value) return;
  loading.value = true;
  error.value = "";
  try {
    const result = await request<{ items: PendingApplication[] }>("/library/spaces");
    applications.value = result.items;
  } catch (exception) {
    error.value = errorMessage(exception);
  } finally {
    loading.value = false;
  }
}

async function inspect(application: PendingApplication) {
  if (busy.value) return;
  busy.value = true;
  error.value = message.value = "";
  try {
    proof.value = await request<string>(`/admin/library/spaces/${application.id}/proof`);
    selected.value = application;
    note.value = reviewError.value = "";
    dialog.value?.showModal();
  } catch (exception) {
    await load();
    error.value = errorMessage(exception);
  } finally {
    busy.value = false;
  }
}

async function review(approve: boolean) {
  const application = selected.value;
  if (!application || !note.value.trim() || busy.value) return;
  busy.value = true;
  reviewError.value = "";
  try {
    await request(`/admin/library/spaces/${application.id}/review`, {
      method: "POST",
      body: JSON.stringify({ approve, note: note.value.trim() }),
    });
    void refreshReviewTasks(true);
    dialog.value?.close();
    applications.value = applications.value.filter((item) => item.id !== application.id);
    message.value = "审核结果已保存";
    await load();
  } catch (exception) {
    reviewError.value = errorMessage(exception);
  } finally {
    busy.value = false;
  }
}

onMounted(load);
</script>

<template>
  <section class="table-wrap panel career-reviews" aria-labelledby="career-reviews-title">
    <div class="section-heading">
      <h2 id="career-reviews-title">职达空间审核</h2>
      <button v-if="!isDemo" type="button" class="button secondary" :disabled="loading || busy" @click="load">
        刷新
      </button>
    </div>
    <p v-if="message" role="status">{{ message }}</p>
    <p v-if="error" class="error-message" role="alert">{{ error }}</p>
    <p v-if="isDemo" class="muted">请在 API 模式登录审核申请。</p>
    <p v-else-if="loading" class="muted" role="status">正在读取申请…</p>
    <p v-else-if="!applications.length && !error" class="muted">暂无待审核申请。</p>
    <table v-else-if="applications.length" class="schedule-table">
      <thead><tr><th>预约编号</th><th>场地</th><th>时段</th><th>审核操作</th></tr></thead>
      <tbody>
        <tr v-for="application in applications" :key="application.id">
          <td>#{{ application.id }}</td>
          <td>{{ application.name }}</td>
          <td>{{ application.begin.slice(0, 16).replace("T", " ") }} — {{ application.finish.slice(11, 16) }}</td>
          <td><button type="button" class="button secondary" :disabled="busy" @click="inspect(application)">查看通知与审核</button></td>
        </tr>
      </tbody>
    </table>
  </section>

  <dialog ref="dialog" class="modal" aria-labelledby="career-review-title"
    @close="proof = ''" @cancel="busy && $event.preventDefault()">
    <h2 id="career-review-title">审核职达空间申请</h2>
    <p v-if="selected" class="muted">{{ selected.name }} · 预约 #{{ selected.id }}</p>
    <img v-if="proof" :src="proof" alt="面试通知" class="application-proof">
    <label class="form-field">审核意见
      <input v-model.trim="note" class="input" maxlength="300">
    </label>
    <p v-if="reviewError" class="error-message" role="alert">{{ reviewError }}</p>
    <div class="inline-actions">
      <button type="button" class="button secondary" :disabled="busy" @click="dialog?.close()">关闭</button>
      <button type="button" class="button secondary" :disabled="!note || busy" @click="review(false)">驳回申请</button>
      <button type="button" class="button primary" :disabled="!note || busy" @click="review(true)">通过申请</button>
    </div>
  </dialog>
</template>

<style scoped>
.career-reviews {
  padding: clamp(16px, 2vw, 24px);
}
.application-proof {
  display: block;
  max-width: 100%;
  max-height: 42vh;
  object-fit: contain;
  margin: 12px auto;
}
</style>
