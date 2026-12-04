<script setup lang="ts">
import { computed, ref, watch, onMounted } from "vue";
import AppIcon from "../components/common/AppIcon.vue";
import ResourceDisableDialog from "../components/ResourceDisableDialog.vue";
import type { DisableResourceResult } from "../services/types";
import { localDate, formatDateTime } from "../utils/presentation";
import { useCampus } from "../composables/useCampus";
import { authState } from "../stores/auth";
import type { Schedule, ScheduleType } from "../types/api";
import type {
  ImportPreviewRequestPayload,
  ImportPreviewResult,
  ImportRowPayload,
} from "../types/api";
import { parseImportFile } from "../utils/importFile";

const {
  state,
  isDemo,
  loadSchedules,
  createSchedule,
  updateSchedule,
  deleteSchedule,
  previewScheduleImport,
  confirmScheduleImport,
} = useCampus();
const spaces = computed(() => state.resources);
const disableDialog = ref<InstanceType<typeof ResourceDisableDialog> | null>(
  null,
);
const disableResult = ref<DisableResourceResult | null>(null);
function onDisabled(result: DisableResourceResult, selectedDate: string) {
  disableResult.value = result;
  date.value = selectedDate;
  resourceFilter.value = result.resourceId;
  void refresh();
}
const submitting = ref(false);
const loading = ref(false);
const error = ref("");
const date = ref(localDate());
const resourceFilter = ref("");

const formDialog = ref<HTMLDialogElement | null>(null);
const editingId = ref<string | null>(null);
const formResource = ref("");
const formType = ref<ScheduleType>("TEACHING");
const formDate = ref(localDate());
const formEndDate = ref(localDate());
const formStart = ref("09:00");
const formEnd = ref("10:00");
const formNote = ref("");

const typeLabels: Record<ScheduleType, string> = {
  OPEN: "开放时间",
  TEACHING: "教学占用",
  EXTERNAL: "外部占用",
  DISABLED: "停用维护",
};

const canWrite = computed(
  () => isDemo || authState.user?.role === "RESOURCE_ADMIN",
);

const records = computed(() =>
  state.schedules.filter((item) => {
    const dayStart = Date.parse(`${date.value}T00:00:00+08:00`);
    if (
      Date.parse(item.startTime) >= dayStart + 86400000 ||
      Date.parse(item.endTime) <= dayStart
    )
      return false;
    if (resourceFilter.value && item.resourceId !== resourceFilter.value)
      return false;
    return true;
  }),
);

async function refresh() {
  loading.value = true;
  error.value = "";
  if (!(await loadSchedules(date.value, resourceFilter.value || undefined)))
    error.value = state.error;
  loading.value = false;
}

onMounted(refresh);
watch([date, resourceFilter], refresh);

function openCreate() {
  editingId.value = null;
  formResource.value = spaces.value[0]?.id ?? "";
  formType.value = "TEACHING";
  formDate.value = date.value;
  formEndDate.value = date.value;
  formStart.value = "09:00";
  formEnd.value = "10:00";
  formNote.value = "";
  error.value = "";
  formDialog.value?.showModal();
}

function openEdit(record: Schedule) {
  editingId.value = record.scheduleId;
  formResource.value = record.resourceId;
  formType.value = record.type;
  formDate.value = record.startTime.slice(0, 10);
  formEndDate.value = record.endTime.slice(0, 10);
  formStart.value = record.startTime.slice(11, 16);
  formEnd.value = record.endTime.slice(11, 16);
  formNote.value = record.note;
  error.value = "";
  formDialog.value?.showModal();
}

function closeDialog() {
  formDialog.value?.close();
}

function localIssue(): string {
  if (!canWrite.value) return "当前账号没有时段维护权限。";
  if (!formResource.value) return "请选择资源。";
  if (!formDate.value || !/^\d{4}-\d{2}-\d{2}$/.test(formDate.value))
    return "请选择有效日期。";
  if (
    `${formDate.value}T${formStart.value}` >=
    `${formEndDate.value}T${formEnd.value}`
  )
    return "结束时间必须晚于开始时间。";
  return "";
}

function buildTimes() {
  return {
    startTime: `${formDate.value}T${formStart.value}:00+08:00`,
    endTime: `${formEndDate.value}T${formEnd.value}:00+08:00`,
  };
}

async function submit() {
  error.value = localIssue();
  if (error.value || submitting.value) return;
  submitting.value = true;
  const { startTime, endTime } = buildTimes();
  try {
    const ok = editingId.value
      ? await updateSchedule(editingId.value, {
          type: formType.value,
          startTime,
          endTime,
          note: formNote.value,
        })
      : await createSchedule({
          resourceId: formResource.value,
          type: formType.value,
          startTime,
          endTime,
          note: formNote.value,
        });
    if (ok) {
      closeDialog();
      await refresh();
    } else {
      error.value = "保存未成功，请检查时段冲突或接口错误后重试。";
    }
  } finally {
    submitting.value = false;
  }
}

async function remove(record: Schedule) {
  if (!canWrite.value) return;
  if (
    !window.confirm(
      `确定删除「${record.resourceName}」的该条${typeLabels[record.type]}安排吗？`,
    )
  )
    return;
  const ok = await deleteSchedule(record.scheduleId, record.type);
  if (ok) await refresh();
}

// ===== 课表批量导入 S2-03 / S2-04 =====
const importDialog = ref<HTMLDialogElement | null>(null);
const importType = ref<"DATE" | "WEEKLY">("DATE");
const importFileName = ref("");
const importRows = ref<ImportRowPayload[]>([]);
const previewResult = ref<ImportPreviewResult | null>(null);
const importing = ref(false);
const importError = ref("");
const firstWeekStart = ref(localDate());
const periodRows = ref([
  { period: 1, startTime: "08:00", endTime: "08:45" },
  { period: 2, startTime: "08:55", endTime: "09:40" },
  { period: 3, startTime: "10:00", endTime: "10:45" },
  { period: 4, startTime: "10:55", endTime: "11:40" },
  { period: 5, startTime: "14:00", endTime: "14:45" },
]);

function openImport() {
  importError.value = "";
  importFileName.value = "";
  importRows.value = [];
  previewResult.value = null;
  importDialog.value?.showModal();
}

function closeImport() {
  importDialog.value?.close();
}

function mapRows(table: string[][]): ImportRowPayload[] {
  // 第 0 行为表头，数据行从第 2 行（1 起）计数，便于错误定位
  return table
    .slice(1)
    .map((cells, index) => {
      const rowNumber = index + 2;
      const [resourceId, col2, col3, col4, col5, col6] = cells.map((c) =>
        (c ?? "").trim(),
      );
      if (importType.value === "WEEKLY") {
        return {
          rowNumber,
          resourceId,
          weeks: col2,
          weekday: Number(col3) || undefined,
          periodStart: Number(col4) || undefined,
          periodEnd: Number(col5) || undefined,
          note: col6,
        };
      }
      return {
        rowNumber,
        resourceId,
        date: col2,
        startTime: col3,
        endTime: col4,
        note: col5,
      };
    })
    .filter((row) => row.resourceId !== "");
}

async function onImportFile(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0];
  if (!file) return;
  importError.value = "";
  importFileName.value = file.name;
  try {
    const table = await parseImportFile(file);
    importRows.value = mapRows(table);
    await runPreview();
  } catch (err) {
    importError.value = err instanceof Error ? err.message : "文件解析失败";
  }
}

function buildPayload(): ImportPreviewRequestPayload {
  return {
    importType: importType.value,
    fileName: importFileName.value,
    config:
      importType.value === "WEEKLY"
        ? { firstWeekStartDate: firstWeekStart.value, periods: periodRows.value }
        : undefined,
    rows: importRows.value,
  };
}

async function runPreview() {
  if (!previewScheduleImport) return;
  const result = await previewScheduleImport(buildPayload());
  previewResult.value = result ?? null;
}

async function runConfirm() {
  if (!confirmScheduleImport || importing.value) return;
  importing.value = true;
  importError.value = "";
  try {
    const result = await confirmScheduleImport(buildPayload());
    if (result) {
      closeImport();
      await refresh();
    } else {
      importError.value = "导入未成功，请检查后重试。";
    }
  } finally {
    importing.value = false;
  }
}
</script>

<template>
  <section class="page-intro">
    <span class="eyebrow">MAKE ROOM FOR EVERYONE</span>
    <h1>有序安排，<span class="gradient-text">共享空间。</span></h1>
    <p>集中维护开放时间与教学占用，让空闲时间一目了然。</p>
  </section>
  <div class="section-heading">
    <div>
      <h2>占用时段管理</h2>
      <p class="muted">
        {{
          isDemo
            ? "管理员界面预览 · 无真实权限和数据库操作"
            : "维护开放时间与教学占用，已有预约的时段会受到保护"
        }}
      </p>
    </div>
    <div class="inline-actions">
      <button
        class="button primary"
        :disabled="!canWrite || isDemo || !state.ready"
        @click="disableDialog?.open(date, resourceFilter)"
      >
        <AppIcon name="shield" :size="18" />停用场地
      </button>
      <button
        class="button secondary"
        :disabled="!canWrite"
        @click="openImport"
      >
        <AppIcon name="plus" :size="18" />批量导入课表
      </button>
      <button class="button primary" :disabled="!canWrite" @click="openCreate">
        <AppIcon name="plus" :size="18" />新增时段安排
      </button>
    </div>
  </div>
  <p
    v-if="disableResult"
    class="panel form-description disable-result"
    role="status"
  >
    停用已生效，自动取消
    {{
      disableResult.cancelledReservationIds.length
    }}
    条受影响预约；取消原因及历史已保留。
  </p>
  <div class="admin-toolbar panel">
    <label>查看日期<input v-model="date" class="input" type="date" /></label>
    <label
      >预约资源<select v-model="resourceFilter" class="input">
        <option value="">全部资源</option>
        <option v-for="space in spaces" :key="space.id" :value="space.id">
          {{ space.name }}
        </option>
      </select></label
    >
    <div class="admin-tip">
      <AppIcon
        name="info"
        :size="17"
      />开放时间与教学占用会与系统预约联合判断可约时段。
    </div>
  </div>
  <div class="table-wrap panel">
    <table class="schedule-table">
      <thead>
        <tr>
          <th>资源 / 位置</th>
          <th>时段类型</th>
          <th>时段</th>
          <th>说明</th>
          <th v-if="canWrite">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="record in records"
          :key="`${record.type}/${record.scheduleId}`"
        >
          <td>
            <strong>{{ record.resourceName }}</strong
            ><small>{{ record.resourceId }}</small>
          </td>
          <td>
            <span class="type-tag" :class="record.type.toLowerCase()">{{
              typeLabels[record.type]
            }}</span>
          </td>
          <td class="tabular">
            {{ formatDateTime(record.startTime) }}—{{
              record.endTime.slice(11, 16)
            }}
          </td>
          <td>{{ record.note }}</td>
          <td v-if="canWrite" class="table-actions">
            <span
              v-if="record.type === 'DISABLED' || record.type === 'EXTERNAL'"
              class="muted"
              >只读记录</span
            >
            <button
              v-if="record.type === 'OPEN' || record.type === 'TEACHING'"
              class="button secondary"
              @click="openEdit(record)"
            >
              编辑
            </button>
            <button
              v-if="record.type === 'OPEN' || record.type === 'TEACHING'"
              class="button danger"
              @click="remove(record)"
            >
              删除
            </button>
          </td>
        </tr>
        <tr v-if="!records.length">
          <td :colspan="canWrite ? 5 : 4" class="table-empty">
            所选日期与资源没有时段安排。可由资源管理员新增开放时间或教学占用。
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <section class="admin-rules">
    <div>
      <AppIcon name="classroom" :size="23" />
      <h3>教学优先</h3>
      <p>教务教学占用与系统预约共同决定教室可约时间。</p>
    </div>
    <div>
      <AppIcon name="sport" :size="23" />
      <h3>场馆统筹</h3>
      <p>体育场馆教学占用时段应在可约时段中排除。</p>
    </div>
    <div>
      <AppIcon name="shield" :size="23" />
      <h3>冲突校验</h3>
      <p>同一资源同类时段重叠时，后端拒绝保存。</p>
    </div>
  </section>
  <ResourceDisableDialog ref="disableDialog" @disabled="onDisabled" />
  <dialog ref="formDialog" class="modal" aria-labelledby="schedule-form-title">
    <form @submit.prevent="submit">
      <div class="modal-heading">
        <div>
          <span class="eyebrow">SCHEDULE PREVIEW</span>
          <h2 id="schedule-form-title">
            {{ editingId ? "编辑时段安排" : "新增时段安排" }}
          </h2>
        </div>
        <button
          type="button"
          class="icon-button"
          aria-label="关闭表单"
          @click="closeDialog"
        >
          <AppIcon name="close" />
        </button>
      </div>
      <p class="muted form-description">
        {{
          isDemo
            ? "仅更新本次页面内的演示数据，刷新后重置。"
            : "保存后由后端校验权限、资源与时段冲突。"
        }}
      </p>
      <label class="form-field"
        >预约资源
        <select v-model="formResource" class="input" :disabled="!!editingId">
          <option v-for="space in spaces" :key="space.id" :value="space.id">
            {{ space.name }}
          </option>
        </select></label
      >
      <div class="form-columns">
        <label class="form-field"
          >日期<input
            v-model="formDate"
            type="date"
            class="input"
            required /></label
        ><label class="form-field"
          >时段类型<select
            v-model="formType"
            class="input"
            :disabled="!!editingId"
          >
            <option value="OPEN">开放时间</option>
            <option value="TEACHING">教学占用</option>
          </select></label
        >
      </div>
      <label class="form-field"
        >结束日期<input
          v-model="formEndDate"
          type="date"
          class="input"
          required
      /></label>
      <div class="form-columns">
        <label class="form-field"
          >开始时间<input
            v-model="formStart"
            class="input"
            type="time"
            required /></label
        ><label class="form-field"
          >结束时间<input v-model="formEnd" class="input" type="time" required
        /></label>
      </div>
      <label class="form-field"
        >{{ formType === "TEACHING" ? "课程/占用说明" : "备注"
        }}<input
          v-model="formNote"
          class="input"
          maxlength="200"
          :placeholder="
            formType === 'TEACHING'
              ? '例如：软件工程课程、体育教学'
              : '例如：节假日调整、临时开放'
          "
      /></label>
      <p v-if="error" class="error-message" role="alert">{{ error }}</p>
      <div class="modal-actions">
        <button class="button secondary" type="button" @click="closeDialog">
          取消</button
        ><button
          class="button primary"
          type="submit"
          :disabled="submitting || !canWrite"
        >
          {{ editingId ? "保存修改" : "保存时段安排" }}
        </button>
      </div>
    </form>
  </dialog>

  <dialog ref="importDialog" class="modal" aria-labelledby="import-title">
    <form @submit.prevent="runConfirm">
      <div class="modal-heading">
        <div>
          <span class="eyebrow">IMPORT TIMETABLE</span>
          <h2 id="import-title">批量导入课表</h2>
        </div>
        <button
          type="button"
          class="icon-button"
          aria-label="关闭导入"
          @click="closeImport"
        >
          <AppIcon name="close" />
        </button>
      </div>

      <div class="form-columns">
        <label class="form-field"
          >导入类型
          <select v-model="importType" class="input">
            <option value="DATE">按具体日期导入</option>
            <option value="WEEKLY">按教学周周期导入</option>
          </select></label
        >
        <label class="form-field"
          >选择文件
          <input type="file" accept=".csv,.xlsx,.xls" @change="onImportFile"
        /></label>
      </div>

      <div v-if="importType === 'WEEKLY'" class="form-columns">
        <label class="form-field"
          >第一教学周起始日期
          <input v-model="firstWeekStart" type="date" class="input" /></label
        >
      </div>
      <details v-if="importType === 'WEEKLY'" class="period-setting">
        <summary>节次起止时间表</summary>
        <table class="period-table">
          <thead>
            <tr><th>节次</th><th>开始</th><th>结束</th></tr>
          </thead>
          <tbody>
            <tr v-for="period in periodRows" :key="period.period">
              <td>第{{ period.period }}节</td>
              <td><input v-model="period.startTime" type="time" class="input" /></td>
              <td><input v-model="period.endTime" type="time" class="input" /></td>
            </tr>
          </tbody>
        </table>
      </details>

      <div v-if="previewResult" class="import-summary panel">
        <span>共 {{ previewResult.summary.total }} 条</span>
        <span class="status-ready">可导入 {{ previewResult.summary.ready }}</span>
        <span class="status-error">错误 {{ previewResult.summary.error }}</span>
        <span class="status-pending">待处理 {{ previewResult.summary.pending }}</span>
      </div>

      <div v-if="previewResult" class="table-wrap panel import-preview">
        <table class="schedule-table">
          <thead>
            <tr>
              <th>行号</th>
              <th>资源</th>
              <th>时段</th>
              <th>状态</th>
              <th>说明 / 原因</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in previewResult.items" :key="`${item.rowNumber}-${item.startAt}`">
              <td class="tabular">{{ item.rowNumber }}</td>
              <td>
                <strong>{{ item.resourceName || "—" }}</strong>
                <small>{{ item.resourceId }}</small>
              </td>
              <td class="tabular">
                <template v-if="item.startAt">{{ formatDateTime(item.startAt) }}</template>
                <template v-else>—</template>
              </td>
              <td>
                <span class="type-tag" :class="item.status.toLowerCase()">{{
                  item.status
                }}</span>
              </td>
              <td class="import-reason">
                <span v-if="item.reason">{{ item.reason }}</span>
                <small v-if="item.expandedFrom">{{ item.expandedFrom }}</small>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <p v-if="importError" class="error-message" role="alert">{{ importError }}</p>
      <div class="modal-actions">
        <button class="button secondary" type="button" @click="closeImport">
          取消
        </button>
        <button
          class="button primary"
          type="submit"
          :disabled="importing || !previewResult || previewResult.summary.ready === 0"
        >
          {{ importing ? "正在导入…" : "确认导入" }}
        </button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
.disable-result {
  padding: 14px 18px;
  line-height: 1.7;
}
.import-summary {
  display: flex;
  gap: 18px;
  padding: 12px 16px;
  margin: 12px 0;
  flex-wrap: wrap;
}
.status-ready { color: var(--color-success, #1f8a4c); }
.status-error { color: var(--color-danger, #c0392b); }
.status-pending { color: var(--color-warning, #b8860b); }
.import-preview {
  max-height: 280px;
  overflow: auto;
}
.import-reason small {
  display: block;
  color: var(--color-muted, #666);
}
.period-setting { margin: 10px 0; }
.period-table { width: 100%; border-collapse: collapse; margin-top: 8px; }
.period-table th,
.period-table td {
  padding: 6px 10px;
  border-bottom: 1px solid var(--color-border, #e5e7eb);
}
</style>
