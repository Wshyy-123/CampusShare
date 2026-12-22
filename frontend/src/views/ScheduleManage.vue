<script setup lang="ts">
import { computed, ref, watch, onMounted } from "vue";
import AppIcon from "../components/common/AppIcon.vue";
import ResourceDisableDialog from "../components/ResourceDisableDialog.vue";
import ScheduleImportDialog from "../components/ScheduleImportDialog.vue";
import type { DisableResourceResult, ManagedResource } from "../services/types";
import { localDate, formatDateTime } from "../utils/presentation";
import { loadAllManagedResources } from "../utils/managedResourcePages";
import { useCampus } from "../composables/useCampus";
import { authState } from "../stores/auth";
import { exportsApi } from "../api/exports";
import { errorMessage } from "../api/http";
import { typeLabels } from "../utils/scheduleLabels";
import type { Schedule, ScheduleType } from "../types/api";
const {
  state,
  isDemo,
  loadManagedResources,
  loadSchedules,
  createSchedule,
  updateSchedule,
  deleteSchedule,
} = useCampus();
const spaces = computed(() => state.resources);
const managedResources = ref<ManagedResource[]>([]);
const scheduleResources = computed(() => managedResources.value.length
  ? managedResources.value
  : spaces.value.map(({ id, name, location, code, disabled }) => ({
      id, name, location, unitLabel: code, enabled: !disabled,
    })),
);
const resourceDetails = computed(() =>
  new Map(scheduleResources.value.map(({ id, location, unitLabel }) => [
    id,
    [location, unitLabel ? `编号标签：${unitLabel}` : ""].filter(Boolean).join(" · "),
  ])),
);
const resourceFilter = defineModel<string>("resourceId", { required: true });
const canScheduleSelected = computed(() => scheduleResources.value.some((item) =>
  item.enabled && (!resourceFilter.value || item.id === resourceFilter.value),
));

async function loadResourceDetails() {
  if (isDemo) return;
  try {
    managedResources.value = await loadAllManagedResources(loadManagedResources);
  } catch {
    // 时段列表可继续按资源名称展示。
  }
}
const disableDialog = ref<InstanceType<typeof ResourceDisableDialog> | null>(
  null,
);
const disableResult = ref<DisableResourceResult | null>(null);
function onDisabled(result: DisableResourceResult, selectedDate: string) {
  disableResult.value = result;
  if (date.value === selectedDate && resourceFilter.value === result.resourceId) {
    void refresh();
    return;
  }
  date.value = selectedDate;
  resourceFilter.value = result.resourceId;
}
const submitting = ref(false);
const exporting = ref(false);
const exportError = ref("");

async function exportSchedules(format: "xlsx" | "csv") {
  if (isDemo) {
    exportError.value = "演示模式不提供导出，请使用真实数据模式";
    return;
  }
  if (!records.value.some((record) => record.type === "TEACHING")) {
    exportError.value = "当前日期与资源没有可导出的课表记录（仅导出教学占用）";
    return;
  }
  exporting.value = true;
  exportError.value = "";
  try {
    await exportsApi.schedules(format, {
      resourceId: resourceFilter.value,
      date: date.value,
    });
  } catch (exception) {
    exportError.value = errorMessage(exception);
  } finally {
    exporting.value = false;
  }
}
const loading = ref(false);
const loadError = ref("");
const error = ref("");
const date = ref(localDate());

const formDialog = ref<HTMLDialogElement | null>(null);
const editingId = ref<string | null>(null);
const formResource = ref("");
const formResources = computed(() => scheduleResources.value.filter((item) =>
  item.enabled || (!!editingId.value && item.id === formResource.value),
));
const formType = ref<ScheduleType>("TEACHING");
const formDate = ref(localDate());
const formEndDate = ref(localDate());
const formStart = ref("09:00");
const formEnd = ref("10:00");
const formNote = ref("");

const typeFilter = ref<ScheduleType | "">("");
const editableTypes = ["OPEN", "TEACHING", "EXAM", "ACTIVITY", "OTHER"] as const;
const placeholders: Record<string, string> = {
  OPEN: "例如：节假日调整、临时开放",
  TEACHING: "例如：软件工程课程、体育教学",
  EXAM: "例如：计算机网络期末考试",
  ACTIVITY: "例如：社团展演、羽毛球比赛",
  OTHER: "例如：设备调试、会议布置",
};

const canWrite = computed(
  () => isDemo || authState.user?.role === "RESOURCE_ADMIN",
);

const records = computed(() =>
  state.schedules.filter((item) => {
    if (typeFilter.value && item.type !== typeFilter.value) return false;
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

let loadSequence = 0;
async function refresh() {
  const sequence = ++loadSequence;
  loading.value = true;
  loadError.value = "";
  const ok = await loadSchedules(date.value, resourceFilter.value || undefined);
  if (sequence !== loadSequence) return;
  if (!ok) loadError.value = "时段列表加载失败，请重试。";
  loading.value = false;
}

function scheduleTime(record: Schedule) {
  const start = formatDateTime(record.startTime);
  const end = formatDateTime(record.endTime);
  return `${start}—${start.slice(0, 10) === end.slice(0, 10) ? end.slice(11) : end}`;
}

onMounted(refresh);
onMounted(loadResourceDetails);
watch([date, resourceFilter], refresh);

function openCreate() {
  editingId.value = null;
  formResource.value = resourceFilter.value || formResources.value[0]?.id || "";
  formType.value = typeFilter.value && !["EXTERNAL","DISABLED"].includes(typeFilter.value) ? typeFilter.value : "TEACHING";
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
      if (typeFilter.value && typeFilter.value !== formType.value) typeFilter.value = "";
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

const importDialog = ref<InstanceType<typeof ScheduleImportDialog> | null>(null);
</script>

<template>
  <div class="section-heading">
    <p v-if="isDemo" class="muted">管理员界面预览 · 无真实权限和数据库操作</p>
    <div class="inline-actions">
      <button
        class="button secondary"
        :disabled="!canWrite || isDemo || !state.ready || !canScheduleSelected"
        @click="disableDialog?.open(date, resourceFilter)"
      >
        <AppIcon name="wrench" :size="18" />临时停用
      </button>
      <button
        class="button secondary"
        :disabled="!canWrite || isDemo || !state.ready"
        @click="importDialog?.open()"
      >
        <AppIcon name="upload" :size="18" />批量导入课表
      </button>
      <button class="button primary" :disabled="!canWrite || !canScheduleSelected" @click="openCreate">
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
    <label>时段类型<select class="input" v-model="typeFilter">
      <option value="">全部类型</option>
      <option v-for="(label, key) in typeLabels" :key="key" :value="key">{{ label }}</option>
    </select></label>
    <label>查看日期<input v-model="date" class="input" type="date" /></label>
    <label
      >预约资源<select v-model="resourceFilter" class="input">
        <option value="">全部资源</option>
        <option v-for="space in scheduleResources" :key="space.id" :value="space.id">
          {{ space.name }}{{ resourceDetails.get(space.id) ? ` · ${resourceDetails.get(space.id)}` : "" }}{{ space.enabled ? "" : "（已停用）" }}
        </option>
      </select></label
    >
    <button
      class="button secondary"
      :disabled="exporting"
      @click="exportSchedules('xlsx')"
    >
      <AppIcon name="download" :size="16" />{{ exporting ? "导出中…" : "导出 Excel" }}
    </button>
    <button
      class="button secondary"
      :disabled="exporting"
      @click="exportSchedules('csv')"
    >
      <AppIcon name="download" :size="16" />导出 CSV
    </button>
    <span v-if="exportError" class="error-message" role="alert">{{
      exportError
    }}</span>
  </div>
  <div v-if="loading" class="panel empty-state" role="status">正在读取时段安排…</div>
  <div v-else-if="loadError" class="panel empty-state" role="alert">
    <p>{{ loadError }}</p>
    <button class="button secondary" @click="refresh">重新加载</button>
  </div>
  <p v-else-if="!records.length" class="panel empty-state">
    当前筛选条件下没有时段安排。
  </p>
  <div v-else class="table-wrap panel" role="region" aria-label="时段安排列表" tabindex="0">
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
            <strong>{{ record.resourceName }}</strong>
            <small v-if="resourceDetails.get(record.resourceId)">
              {{ resourceDetails.get(record.resourceId) }}
            </small>
          </td>
          <td>
            <span class="type-tag" :class="record.type.toLowerCase()">{{
              typeLabels[record.type]
            }}</span>
          </td>
          <td class="tabular">{{ scheduleTime(record) }}</td>
          <td>{{ record.note }}</td>
          <td v-if="canWrite" class="table-actions">
            <span
              v-if="record.type === 'DISABLED' || record.type === 'EXTERNAL'"
              class="muted"
              >只读记录</span
            >
            <button
              v-if="record.type !== 'DISABLED' && record.type !== 'EXTERNAL'"
              class="button secondary"
              @click="openEdit(record)"
            >
              编辑
            </button>
            <button
              v-if="record.type !== 'DISABLED' && record.type !== 'EXTERNAL'"
              class="button danger"
              @click="remove(record)"
            >
              删除
            </button>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <section class="admin-rules">
    <div>
      <AppIcon name="classroom" :size="23" />
      <h3>教学优先</h3>
      <p>课表导入仅替换教学安排，保留考试、活动和其他占用。</p>
    </div>
    <div>
      <AppIcon name="sport" :size="23" />
      <h3>场馆统筹</h3>
      <p>体育课选教学占用，比赛和训练可选活动占用。</p>
    </div>
    <div>
      <AppIcon name="shield" :size="23" />
      <h3>冲突校验</h3>
      <p>占用不能与有效预约或其他占用重叠。</p>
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
      <p v-if="isDemo" class="muted form-description">
        仅更新本次页面内的演示数据，刷新后重置。
      </p>
      <label class="form-field"
        >预约资源
        <select v-model="formResource" class="input" :disabled="!!editingId">
          <option v-for="space in formResources" :key="space.id" :value="space.id">
            {{ space.name }}{{ resourceDetails.get(space.id) ? ` · ${resourceDetails.get(space.id)}` : "" }}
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
            <option v-for="key in editableTypes" :key="key" :value="key">{{ typeLabels[key] }}</option>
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
        >{{ formType === "OPEN" ? "备注" : "占用说明"
        }}<input
          v-model="formNote"
          class="input"
          maxlength="200"
          :placeholder="placeholders[formType]"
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

  <ScheduleImportDialog ref="importDialog" @imported="refresh" />
</template>

<style scoped>
#schedule-form-title {
  margin-top: 15px;
  font-size: clamp(26px, 3vw, 30px);
  line-height: 1.25;
}

.disable-result {
  padding: 14px 18px;
  line-height: 1.7;
}
</style>
