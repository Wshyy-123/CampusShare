<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import AppIcon from "../components/common/AppIcon.vue";
import { notify, useCampus } from "../composables/useCampus";
import type { ManagedResource, ResourceDraft } from "../services/types";

const { state, isDemo, loadManagedResources, saveResource } = useCampus();
const pageSize = 8;
const keyword = ref("");
const typeFilter = ref("");
const page = ref(1);
const items = ref<ManagedResource[]>([]);
const total = ref(0);
const loading = ref(false);
const failed = ref(false);
const dialog = ref<HTMLDialogElement | null>(null);
const editingId = ref<string | null>(null);
const submitting = ref(false);
const formError = ref("");
const form = reactive<ResourceDraft>({
  name: "",
  location: "",
  resourceType: "LIBRARY_SEAT",
  unitLabel: "",
  enabled: true,
  building: "",
  area: "",
  floor: null,
});
import { roomRules } from "../utils/librarySpaces";
const resourceTypes = [
  ...Object.entries(roomRules).map(([value,r])=>({value,label:r.label})),
  { value: "LIBRARY_SEAT", label: "图书馆座位" },
  { value: "CLASSROOM", label: "教室" },
  { value: "BADMINTON", label: "羽毛球场" },
  { value: "TABLE_TENNIS", label: "乒乓球台" },
  { value: "TENNIS", label: "网球场" },
];
const typeLabels = Object.fromEntries(
  resourceTypes.map((type) => [type.value, type.label]),
);
const pageCount = computed(() =>
  Math.max(1, Math.ceil(total.value / pageSize)),
);

async function refresh() {
  loading.value = true;
  failed.value = false;
  try {
    const result = await loadManagedResources({
      page: page.value,
      size: pageSize,
      keyword: keyword.value.trim() || undefined,
      resourceType: typeFilter.value || undefined,
    });
    if (!result) {
      failed.value = true;
      items.value = [];
      total.value = 0;
      return;
    }
    items.value = result.items;
    total.value = result.total;
    page.value = result.page;
  } finally {
    loading.value = false;
  }
}
function search() {
  page.value = 1;
  return refresh();
}
function turn(delta: number) {
  page.value = Math.min(pageCount.value, Math.max(1, page.value + delta));
  return refresh();
}
function openCreate() {
  editingId.value = null;
  Object.assign(form, {
    name: "",
    location: "",
    resourceType: "LIBRARY_SEAT",
    unitLabel: "",
    enabled: true,
    building: "",
    area: "",
    floor: null,
  });
  formError.value = "";
  dialog.value?.showModal();
}
function openEdit(item: ManagedResource) {
  editingId.value = item.id;
  Object.assign(form, {
    name: item.name,
    location: item.location,
    resourceType: item.resourceType,
    unitLabel: item.unitLabel,
    enabled: item.enabled,
    building: item.building ?? "",
    area: item.area ?? "",
    floor: item.floor ?? null,
  });
  formError.value = "";
  dialog.value?.showModal();
}
async function submit() {
  if (submitting.value) return;
  formError.value = "";
  if (!form.name.trim() || !form.location.trim() || !form.unitLabel.trim()) {
    formError.value = "请填写资源名称、位置和编号标签。";
    return;
  }
  submitting.value = true;
  try {
    const saved = await saveResource(editingId.value, {
      name: form.name.trim(),
      location: form.location.trim(),
      resourceType: form.resourceType,
      unitLabel: form.unitLabel.trim(),
      enabled: form.enabled,
      building: form.building?.trim() || undefined,
      area: form.area?.trim() || undefined,
      floor:
        form.floor === null ||
        form.floor === undefined ||
        Number.isNaN(Number(form.floor))
          ? null
          : Number(form.floor),
    });
    if (!saved) {
      formError.value = state.error || "保存未成功，请查看错误提示后重试。";
      return;
    }
    dialog.value?.close();
    notify(editingId.value ? "资源已更新。" : "资源已创建。");
    await refresh();
  } finally {
    submitting.value = false;
  }
}
onMounted(refresh);
</script>

<template>
  <div class="section-heading resource-list-actions">
    <button class="button primary" @click="openCreate">
      <AppIcon name="plus" :size="18" />新增资源
    </button>
  </div>
  <form class="admin-toolbar panel" @submit.prevent="search">
    <label
      >搜索资源<input
        v-model="keyword"
        class="input"
        type="search"
        placeholder="名称、位置或编号"
    /></label>
    <label
      >资源类型<select v-model="typeFilter" class="input">
        <option value="">全部类型</option>
        <option
          v-for="type in resourceTypes"
          :key="type.value"
          :value="type.value"
        >
          {{ type.label }}
        </option>
      </select></label
    >
    <button class="button secondary" type="submit" :disabled="loading">
      {{ loading ? "加载中…" : "查询" }}
    </button>
  </form>
  <div v-if="loading" class="panel empty-state" role="status">正在读取资源列表…</div>
  <p v-else-if="failed" class="panel empty-state" role="alert">
    资源列表加载失败，请检查登录状态或接口后重试。
  </p>
  <p v-else-if="!items.length" class="panel empty-state">
    没有匹配的资源。可新增一条，或调整筛选条件。
  </p>
  <div v-else class="table-wrap panel" role="region" aria-label="管理资源列表" tabindex="0">
    <table class="schedule-table">
      <thead>
        <tr>
          <th>资源 / 位置</th>
          <th>类型</th>
          <th>编号标签</th>
          <th>状态</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="item in items" :key="item.id">
          <td>
            <strong>{{ item.name }}</strong
            ><small>{{ item.location }}</small>
          </td>
          <td>{{ typeLabels[item.resourceType] ?? item.resourceType }}</td>
          <td class="tabular">{{ item.unitLabel }}</td>
          <td>
            <span
              class="badge"
              :class="item.enabled ? 'status-checked_in' : 'status-cancelled'"
              >{{ item.enabled ? "启用" : "已停用" }}</span
            >
          </td>
          <td class="table-actions">
            <button class="button secondary" @click="openEdit(item)">
              编辑
            </button>
            <RouterLink class="button secondary"
              :to="{ name: 'resource-management', query: { view: 'schedules', resourceId: item.id } }">
              查看时段
            </RouterLink>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <div class="pagination">
    <span class="muted"
      >共 {{ total }} 条 · 第 {{ page }} / {{ pageCount }} 页</span
    ><button
      class="button secondary"
      :disabled="loading || page <= 1"
      @click="turn(-1)"
    >
      上一页</button
    ><button
      class="button secondary"
      :disabled="loading || page >= pageCount"
      @click="turn(1)"
    >
      下一页
    </button>
  </div>
  <dialog ref="dialog" class="modal" aria-labelledby="resource-form-title">
    <form @submit.prevent="submit">
      <div class="modal-heading">
        <div>
          <span class="eyebrow">RESOURCE FORM</span>
          <h2 id="resource-form-title">
            {{ editingId ? "编辑资源" : "新增资源" }}
          </h2>
        </div>
        <button
          type="button"
          class="icon-button"
          aria-label="关闭表单"
          @click="dialog?.close()"
        >
          <AppIcon name="close" />
        </button>
      </div>
      <p v-if="isDemo" class="muted form-description">演示模式的改动在刷新后重置。</p>
      <label class="form-field"
        >资源名称<input
          v-model="form.name"
          class="input"
          maxlength="100"
          placeholder="例如：图书馆A区03座"
          required
      /></label>
      <label class="form-field"
        >位置<input
          v-model="form.location"
          class="input"
          maxlength="100"
          placeholder="例如：图书馆一楼"
          required
      /></label>
      <div class="form-columns">
        <label class="form-field"
          >资源类型<select v-model="form.resourceType" class="input">
            <option
              v-for="type in resourceTypes"
              :key="type.value"
              :value="type.value"
            >
              {{ type.label }}
            </option>
          </select></label
        ><label class="form-field"
          >编号标签<input
            v-model="form.unitLabel"
            class="input"
            maxlength="50"
            placeholder="例如：A-03"
            required
        /></label>
      </div>
      <div class="form-columns">
        <label class="form-field"
          >教学楼 / 场馆<input
            v-model="form.building"
            class="input"
            maxlength="50"
            placeholder="例如：一号教学楼"
        /></label>
        <label class="form-field"
          >区域<input
            v-model="form.area"
            class="input"
            maxlength="50"
            :list="form.resourceType === 'LIBRARY_SEAT' ? 'library-areas' : undefined"
            :placeholder="form.resourceType === 'LIBRARY_SEAT' ? '例如：综合阅览区' : '例如：东区'"
          />
          <datalist v-if="form.resourceType === 'LIBRARY_SEAT'" id="library-areas">
            <option value="综合阅览区" />
            <option value="人文社科阅览区" />
            <option value="自然科学阅览区" />
            <option value="报刊阅览区" />
            <option value="电子阅览区" />
          </datalist>
        </label>
        <label class="form-field"
          >楼层<input
            v-model.number="form.floor"
            class="input"
            type="number"
            min="1"
            placeholder="例如：2"
        /></label>
      </div>
      <label class="form-field">资源状态
        <select v-model="form.enabled" class="input">
          <option :value="true">启用资源</option>
          <option :value="false">停用资源</option>
        </select>
      </label>
      <details v-if="!isDemo" class="muted form-description">
        <summary>编号与停用规则</summary>
        <p>同一地点、同一类型的编号必须唯一，停用场地仍占用原编号。有预约历史的资源类型固定。</p>
        <p>有使用中预约的场地须等使用结束后停用。停用会取消尚未使用的有效预约，重新启用后需重新预约。</p>
      </details>
      <p v-if="formError" class="error-message" role="alert">{{ formError }}</p>
      <div class="modal-actions">
        <button class="button secondary" type="button" @click="dialog?.close()">
          取消</button
        ><button class="button primary" type="submit" :disabled="submitting">
          {{ submitting ? "提交中…" : editingId ? "保存修改" : "创建资源" }}
        </button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
.resource-list-actions {
  justify-content: flex-end;
}
</style>
