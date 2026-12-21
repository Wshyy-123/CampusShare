<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useCampus } from "../composables/useCampus";
import type { ImportConfirmPayload, ImportConfirmResult, ImportPreviewRequestPayload, ImportPreviewResult, ImportRowPayload } from "../types/api";
import { dateAfter, localDate } from "../utils/presentation";
import { parseImportFile, type ImportFileRow } from "../utils/importFile";
import AppIcon from "./common/AppIcon.vue";
import ScheduleImportResults from "./ScheduleImportResults.vue";

const emit = defineEmits<{ imported: [result: ImportConfirmResult] }>();
const campus = useCampus();
const dialog = ref<HTMLDialogElement | null>(null);
const mode = ref<"file" | "batch">("file");
const importType = ref<"DATE" | "WEEKLY">("DATE");
const fileInput = ref<HTMLInputElement | null>(null);
const fileName = ref("");
const fileRows = ref<ImportFileRow[]>([]);
const preview = ref<ImportPreviewResult | null>(null);
const result = ref<ImportConfirmResult | null>(null);
const busy = ref<"file" | "preview" | "confirm" | "batch" | null>(null);
const error = ref("");
const refreshWarning = ref("");
const batchId = ref("");
const todayWeekday = new Date(`${localDate()}T12:00:00Z`).getUTCDay();
const firstWeekStart = ref(dateAfter(-((todayWeekday + 6) % 7)));
const periods = ref([
  { period: 1, startTime: "08:00", endTime: "08:45" },
  { period: 2, startTime: "08:55", endTime: "09:40" },
  { period: 3, startTime: "10:00", endTime: "10:45" },
  { period: 4, startTime: "10:55", endTime: "11:40" },
  { period: 5, startTime: "14:00", endTime: "14:45" },
]);
let submission: ImportConfirmPayload | undefined;

const cancelledCount = computed(() => new Set(result.value?.items.flatMap((row) =>
  row.affectedReservations.filter((booking) => booking.status === "CANCELLED").map((booking) => booking.reservationId),
)).size);
const previewCount = computed(() => new Set(preview.value?.items.flatMap((row) =>
  row.status === "READY" ? row.affectedReservations.filter((booking) => booking.willCancel).map((booking) => booking.reservationId) : [],
)).size);
const canConfirm = computed(() => !!preview.value?.summary.ready && !preview.value.summary.error);

function clearPreview() {
  preview.value = null;
  submission = undefined;
}

function open() {
  if (campus.isDemo || !campus.state.ready) return;
  dialog.value?.showModal();
}

function close() {
  if (!busy.value) dialog.value?.close();
}

function startNewImport() {
  fileName.value = "";
  fileRows.value = [];
  result.value = null;
  error.value = "";
  refreshWarning.value = "";
  mode.value = "file";
  clearPreview();
  if (fileInput.value) fileInput.value.value = "";
}

function selectMode(next: "file" | "batch") {
  if (busy.value || mode.value === next) return;
  startNewImport();
  mode.value = next;
}

watch([importType, firstWeekStart, periods], clearPreview, { deep: true, flush: "sync" });

function buildPayload(): ImportPreviewRequestPayload {
  const rows = fileRows.value.filter((row) => row.cells.some((value) => value.trim() !== ""));
  const mapped: ImportRowPayload[] = rows.map(({ number, cells }) => {
    const [resourceId = "", second = "", third = "", fourth = "", fifth = "", sixth = ""] = cells.map((cell) => cell.trim());
    return importType.value === "DATE"
      ? { rowNumber: number, resourceId, date: second, startTime: third, endTime: fourth, note: fifth }
      : { rowNumber: number, resourceId, weeks: second, weekday: Number(third) || undefined,
          periodStart: Number(fourth) || undefined, periodEnd: Number(fifth) || undefined, note: sixth };
  });
  return {
    importType: importType.value,
    fileName: fileName.value,
    rows: mapped,
    config: importType.value === "WEEKLY"
      ? { firstWeekStartDate: firstWeekStart.value, periods: periods.value.map((period) => ({ ...period })) }
      : undefined,
  };
}

function requestKey() {
  if (typeof crypto.randomUUID === "function") return crypto.randomUUID();
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

async function runPreview() {
  if (busy.value || !fileName.value) return;
  clearPreview();
  error.value = "";
  const payload = buildPayload();
  if (!payload.rows.length) {
    error.value = "文件没有可预览的数据行。";
    return;
  }
  busy.value = "preview";
  try {
    const response = await campus.previewScheduleImport(payload);
    if (!response) {
      error.value = campus.state.error || "预览未完成，请重试。";
      return;
    }
    submission = { ...payload, clientRequestId: requestKey() };
    preview.value = response;
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : "预览未完成，请重试。";
  } finally {
    busy.value = null;
  }
}

async function onFile(event: Event) {
  if (busy.value) return;
  const file = (event.target as HTMLInputElement).files?.[0];
  error.value = "";
  fileName.value = "";
  fileRows.value = [];
  clearPreview();
  if (!file) return;
  busy.value = "file";
  try {
    const rows = await parseImportFile(file);
    const header = rows.findIndex((row) => row.cells.some((value) => value.trim() !== ""));
    fileRows.value = header < 0 ? [] : rows.slice(header + 1);
    fileName.value = file.name;
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : "文件解析失败。";
  } finally {
    busy.value = null;
  }
  if (fileName.value) await runPreview();
}

async function runConfirm() {
  if (busy.value || !submission || !canConfirm.value) return;
  busy.value = "confirm";
  error.value = "";
  try {
    const response = await campus.confirmScheduleImport(submission);
    if (!response) {
      error.value = campus.state.error || "导入结果未返回，请重试同一次确认。";
      return;
    }
    result.value = response;
    refreshWarning.value = campus.state.error;
    batchId.value = response.batchId;
    emit("imported", response);
    clearPreview();
  } finally {
    busy.value = null;
  }
}

async function loadBatch() {
  if (busy.value) return;
  const id = batchId.value.trim();
  error.value = "";
  if (!/^[1-9][0-9]*$/.test(id)) {
    error.value = "请输入有效的批次编号。";
    return;
  }
  busy.value = "batch";
  try {
    const batch = await campus.loadScheduleImportBatch(id);
    if (!batch?.result) {
      error.value = batch ? "此批次早于逐行结果记录，无法查看明细。" : campus.state.error || "无法读取该批次。";
      return;
    }
    fileName.value = batch.fileName;
    result.value = batch.result;
  } finally {
    busy.value = null;
  }
}

defineExpose({ open });
</script>

<template>
  <dialog ref="dialog" class="modal detail-modal course-import-dialog" aria-labelledby="course-import-title"
    @cancel="busy && $event.preventDefault()">
    <div class="modal-heading">
      <h2 id="course-import-title">{{ result ? "课表导入结果" : "批量导入课表" }}</h2>
      <button class="icon-button" type="button" aria-label="关闭导入" :disabled="busy !== null" @click="close">
        <AppIcon name="close" />
      </button>
    </div>

    <template v-if="result">
      <p class="muted import-file-name">{{ fileName }} · 批次 #{{ result.batchId }}</p>
      <p class="import-summary" role="status">
        <span>新增成功 <strong>{{ result.successCount }}</strong></span>
        <span>已存在 <strong>{{ result.duplicateCount }}</strong></span>
        <span v-if="result.replacedCount != null">已替换旧安排 <strong>{{ result.replacedCount }}</strong></span>
        <span>错误 <strong>{{ result.errorCount }}</strong></span>
        <span>需处理 <strong>{{ result.pendingCount }}</strong></span>
        <span>已取消预约 <strong>{{ cancelledCount }}</strong></span>
      </p>
      <p v-if="refreshWarning" class="muted" role="alert">{{ refreshWarning }}</p>
      <ScheduleImportResults :items="result.items" />
      <div class="modal-actions">
        <button type="button" class="button secondary" @click="startNewImport">返回导入</button>
        <button type="button" class="button primary" @click="close">完成</button>
      </div>
    </template>

    <template v-else>
      <div class="inline-actions import-modes" aria-label="导入操作">
        <button type="button" class="button" :class="mode === 'file' ? 'primary' : 'secondary'"
          :aria-pressed="mode === 'file'" :disabled="busy !== null" @click="selectMode('file')">上传课表</button>
        <button type="button" class="button" :class="mode === 'batch' ? 'primary' : 'secondary'"
          :aria-pressed="mode === 'batch'" :disabled="busy !== null" @click="selectMode('batch')">查询批次</button>
      </div>

      <form v-if="mode === 'batch'" @submit.prevent="loadBatch">
        <label class="form-field">批次编号<input v-model="batchId" class="input" inputmode="numeric" required :disabled="busy !== null" /></label>
        <p v-if="error" class="error-message" role="alert">{{ error }}</p>
        <div class="modal-actions"><button type="submit" class="button primary" :disabled="busy !== null">查询结果</button></div>
      </form>

      <form v-else @submit.prevent="runConfirm">
        <p class="muted">请上传完整的最新版课表。确认后，上一版中本次未保留的课程将从时段安排中移除。</p>
        <fieldset class="import-fields" :disabled="busy !== null">
          <div class="form-columns">
            <label class="form-field">导入类型
              <select v-model="importType" class="input">
                <option value="DATE">按具体日期导入</option>
                <option value="WEEKLY">按教学周周期导入</option>
              </select>
            </label>
            <label class="form-field">选择文件
              <input ref="fileInput" type="file" accept=".csv,.xlsx,.xls" class="input file-input" @change="onFile" />
            </label>
          </div>
          <template v-if="importType === 'WEEKLY'">
            <label class="form-field">第一教学周周一<input v-model="firstWeekStart" type="date" class="input" /></label>
            <details class="period-setting">
              <summary>节次起止时间表</summary>
              <div v-for="period in periods" :key="period.period" class="period-row">
                <span>第 {{ period.period }} 节</span>
                <input v-model="period.startTime" type="time" class="input" :aria-label="`第 ${period.period} 节开始`" />
                <input v-model="period.endTime" type="time" class="input" :aria-label="`第 ${period.period} 节结束`" />
              </div>
            </details>
          </template>
          <button v-if="fileName" type="button" class="button secondary" @click="runPreview">预览课表</button>
        </fieldset>

        <p v-if="busy === 'file' || busy === 'preview'" class="muted" role="status">正在读取课表…</p>
        <template v-if="preview">
          <p class="import-summary" role="status">
            <span>可导入 <strong>{{ preview.summary.ready }}</strong></span>
            <span>错误 <strong>{{ preview.summary.error }}</strong></span>
            <span>需处理 <strong>{{ preview.summary.pending }}</strong></span>
            <span v-if="preview.replacedCount">将替换旧安排 <strong>{{ preview.replacedCount }}</strong></span>
            <span v-if="previewCount">预计取消预约 <strong>{{ previewCount }}</strong></span>
          </p>
          <p v-if="preview.summary.error" class="error-message">文件有错误，修正后再导入。</p>
          <p v-else class="muted">尚未开始且未签到的冲突预约会取消，已开始或已签到的预约需人工协调。</p>
          <ScheduleImportResults :items="preview.items" />
        </template>
        <p v-if="error" class="error-message" role="alert">{{ error }}</p>
        <div class="modal-actions">
          <button type="button" class="button secondary" :disabled="busy !== null" @click="close">关闭</button>
          <button type="submit" class="button primary" :disabled="busy !== null || !canConfirm">
            {{ busy === "confirm" ? "正在导入…" : "确认替换课表" }}
          </button>
        </div>
      </form>
    </template>
  </dialog>
</template>

<style scoped>
.course-import-dialog { width: min(900px, calc(100% - 32px)); }
.import-modes { margin-bottom: 18px; }
.import-fields { border: 0; padding: 0; margin: 0; min-inline-size: 0; }
.import-fields .form-columns { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.import-fields .form-field, .import-fields .input { min-width: 0; }
.import-fields .input { max-width: 100%; }
.file-input { padding: 8px; }
.import-file-name { overflow-wrap: anywhere; }
.import-summary { display: flex; gap: 8px 20px; flex-wrap: wrap; padding: 12px 0; margin: 8px 0; }
.period-setting { margin: 0 0 14px; }
.period-row { display: grid; grid-template-columns: auto repeat(2, minmax(0, 1fr)); gap: 8px; align-items: center; margin: 10px 0; }
@media (max-width: 600px) {
  .import-fields .form-columns { grid-template-columns: minmax(0, 1fr); }
  .period-row span { grid-column: 1 / -1; }
  .period-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
