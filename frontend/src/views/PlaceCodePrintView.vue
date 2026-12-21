<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import QRCode from "qrcode";
import AppIcon from "../components/common/AppIcon.vue";
import { useCampus } from "../composables/useCampus";
import { placeCodeUrl } from "../utils/placeCode";
import { loadAllManagedResources } from "../utils/managedResourcePages";

const categories = [
  { value: "CLASSROOM", label: "教室", icon: "classroom" },
  { value: "SPORTS", label: "体育场", icon: "sport" },
  { value: "QUIET_POD", label: "静音舱", icon: "headphones" },
] as const;
type Category = (typeof categories)[number]["value"];

interface ResourceItem {
  id: string;
  name: string;
  location: string;
  code: string;
  disabled: boolean;
  category: Category;
}

interface CodeCard extends ResourceItem {
  url: string;
  image: string;
}

const { state, isDemo, loadManagedResources } = useCampus();
const resources = ref<ResourceItem[]>([]);
const category = ref<Category>("CLASSROOM");
const items = computed(() => resources.value.filter((item) => item.category === category.value));
const loading = ref(false);
const loadError = ref("");
const selected = ref<Set<string>>(new Set());
const cards = ref<CodeCard[]>([]);
const generating = ref(false);
const error = ref("");
let selectionVersion = 0;
watch(selected, () => {
  selectionVersion++;
  cards.value = [];
  error.value = "";
}, { flush: "sync" });

const sportTypes = new Set(["BADMINTON", "TABLE_TENNIS", "TENNIS"]);
function codeCategory(type?: string): Category | undefined {
  if (type === "CLASSROOM" || type === "QUIET_POD") return type;
  if (type && sportTypes.has(type)) return "SPORTS";
}

// SSR/检查脚本没有 window，setup 阶段不能直接读 location；浏览器里再用真实 origin
const fallbackOrigin =
  typeof window === "undefined" ? "http://localhost" : window.location.origin;
const baseUrl = import.meta.env.VITE_PUBLIC_BASE_URL || fallbackOrigin;
const loopback = computed(() =>
  ["localhost", "127.0.0.1", "[::1]"].includes(new URL(baseUrl).hostname),
);
const selectedCount = computed(() => selected.value.size);
const allSelected = computed(
  () =>
    items.value.length > 0 &&
    items.value.every((item) => selected.value.has(item.id)),
);

async function load() {
  loading.value = true;
  loadError.value = "";
  try {
    if (isDemo) {
      resources.value = state.resources.flatMap((space) => {
        const category = codeCategory(space.resourceType) ??
          (space.kind === "SPORTS" || space.kind === "CLASSROOM" ? space.kind : undefined);
        return category ? [{
          id: space.id,
          name: space.name,
          location: space.location,
          code: space.code,
          disabled: Boolean(space.disabled),
          category,
        }] : [];
      });
      return;
    }
    // 管理端接口包含停用资源，保证停用场地也能打印地点码（扫码时后端再拒绝）
    const managed = await loadAllManagedResources(loadManagedResources);
    resources.value = managed.flatMap((resource) => {
      const category = codeCategory(resource.resourceType);
      return category ? [{
        id: resource.id,
        name: resource.name,
        location: resource.location,
        code: resource.unitLabel,
        disabled: !resource.enabled,
        category,
      }] : [];
    });
  } catch (exception) {
    loadError.value =
      exception instanceof Error ? exception.message : "资源加载失败";
  } finally {
    loading.value = false;
  }
}

onMounted(load);

function isSelected(id: string): boolean {
  return selected.value.has(id);
}

function toggle(id: string) {
  const next = new Set(selected.value);
  if (next.has(id)) next.delete(id);
  else next.add(id);
  selected.value = next;
}

function selectAll() {
  selected.value = new Set([...selected.value, ...items.value.map((item) => item.id)]);
}

function clearAll() {
  selected.value = new Set();
  cards.value = [];
}

async function generate() {
  if (selectedCount.value === 0 || generating.value) return;
  const version = selectionVersion;
  const selection = new Set(selected.value);
  generating.value = true;
  error.value = "";
  try {
    const result: CodeCard[] = [];
    const inPrintOrder = categories.flatMap(({value}) =>
      resources.value.filter((item) => item.category === value && selection.has(item.id))
    );
    for (const item of inPrintOrder) {
      const url = placeCodeUrl(item.id, baseUrl, item.category);
      const image = await QRCode.toDataURL(url, { width: 512, margin: 1 });
      if (version !== selectionVersion) return;
      result.push({ ...item, url, image });
    }
    if (version === selectionVersion) cards.value = result;
  } catch (exception) {
    if (version === selectionVersion) error.value =
      exception instanceof Error ? exception.message : "生成二维码失败";
  } finally {
    generating.value = false;
  }
}

function print() {
  if (generating.value || selectedCount.value === 0 || cards.value.length === 0) return;
  window.print();
}
</script>

<template>
  <h1 class="admin-page-title no-print">地点码打印</h1>

  <div class="category-tabs place-code-categories no-print" role="group" aria-label="地点码分类">
    <button v-for="item in categories" :key="item.value" type="button"
      :class="{ active: category === item.value }"
      :aria-pressed="category === item.value" @click="category = item.value">
      <AppIcon :name="item.icon" :size="16" />{{ item.label }}
    </button>
  </div>

  <div class="panel no-print place-code-panel place-code-toolbar">
    <div class="inline-actions">
      <button class="button secondary" type="button" :disabled="!items.length" @click="selectAll">
        全选本类
      </button>
      <button class="button secondary" type="button" @click="clearAll">
        清空
      </button>
      <span class="count-pill">已选 {{ selectedCount }} 个</span>
      <button
        class="button primary"
        type="button"
        :disabled="selectedCount === 0 || generating"
        @click="generate"
      >
        <AppIcon name="qr" :size="17" />{{ generating ? "生成中…" : "生成打印页" }}
      </button>
      <button
        class="button"
        type="button"
        :disabled="generating || selectedCount === 0 || cards.length === 0"
        @click="print"
      >
        <AppIcon name="printer" :size="17" />打印
      </button>
    </div>
    <p v-if="loopback" class="error-message" role="alert">
      当前站点地址是 localhost/127.0.0.1，手机扫码无法访问；请配置
      VITE_PUBLIC_BASE_URL 为手机可访问的地址后再生成。
    </p>
    <p v-if="loadError" class="error-message" role="alert">{{ loadError }}</p>
    <p v-if="error" class="error-message" role="alert">{{ error }}</p>
  </div>

  <div class="panel no-print place-code-panel">
    <h2>选择资源</h2>
    <p v-if="loading" class="muted" role="status">正在读取资源…</p>
    <p v-else-if="!loadError && !items.length" class="muted">此分类暂无可打印的资源。</p>
    <ul v-else-if="items.length" class="resource-list">
      <li v-for="item in items" :key="item.id">
        <label class="resource-item">
          <input
            type="checkbox"
            :checked="isSelected(item.id)"
            @change="toggle(item.id)"
          />
          <span class="resource-text">
            <span class="name">{{ item.name }}</span>
            <span class="meta">{{ item.location }}<template v-if="item.code"> · 编号标签：{{ item.code }}</template></span>
          </span>
          <span v-if="item.disabled" class="tag">已停用</span>
        </label>
      </li>
    </ul>
    <p v-if="allSelected && items.length" class="muted">
      已选中本类全部 {{ items.length }} 个资源。
    </p>
  </div>

  <section v-if="cards.length" class="print-sheet" aria-label="地点码打印页">
    <article v-for="card in cards" :key="card.id" class="code-card">
      <img :src="card.image" :alt="`${card.name} 地点码`" />
      <h3>{{ card.name }}</h3>
      <p class="place">地点：{{ card.location }}</p>
      <p v-if="card.code" class="code">编号标签：{{ card.code }}</p>
      <p v-if="card.disabled" class="disabled">已停用</p>
      <p class="url">{{ card.url }}</p>
    </article>
  </section>
</template>

<style scoped>
.place-code-categories {
  margin-bottom: 18px;
}
.place-code-panel {
  padding: clamp(16px, 2vw, 24px);
}
.place-code-toolbar {
  margin-bottom: 16px;
}
.place-code-toolbar .error-message {
  margin: 12px 0 0;
}
.place-code-panel h2 {
  margin: 0;
}
.inline-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}
.resource-list {
  list-style: none;
  margin: 12px 0 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 260px), 1fr));
  gap: 10px;
}
.resource-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  height: 100%;
  border: 1px solid var(--border);
  border-radius: 10px;
  cursor: pointer;
}
.resource-item input,
.resource-item .tag {
  flex-shrink: 0;
}
.resource-text {
  display: grid;
  flex: 1;
  min-width: 0;
  gap: 3px;
  overflow-wrap: anywhere;
}
.resource-item .name {
  font-weight: 600;
}
.resource-item .meta {
  color: var(--muted, #8b8b94);
  font-size: 13px;
}
.tag {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(239, 68, 68, 0.15);
  color: #fca5a5;
}
.print-sheet {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
  padding: 16px;
}
.code-card {
  break-inside: avoid;
  page-break-inside: avoid;
  border: 1px dashed #999;
  border-radius: 8px;
  padding: 12px;
  text-align: center;
}
.code-card img {
  width: 100%;
  max-width: 220px;
  height: auto;
}
.code-card h3 {
  margin: 8px 0 4px;
  font-size: 16px;
}
.code-card p {
  margin: 2px 0;
  font-size: 12px;
}
.code-card .disabled {
  color: #b91c1c;
  font-weight: 600;
}
.code-card .url {
  color: #666;
  word-break: break-all;
}
@media print {
  .no-print {
    display: none !important;
  }
  .print-sheet {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    padding: 0;
    gap: 8mm;
  }
  .code-card {
    border: 1px solid #444;
    padding: 3mm;
    min-width: 0;
    color: #111;
    background: #fff;
  }
  /* 两列为二维码保留实际55mm宽度，避免侧栏和三列布局压缩可扫描区域。 */
  .code-card h3 {
    color: #111;
    font-size: 12pt;
    line-height: 1.25;
    margin: 2mm 0 1mm;
    overflow-wrap: anywhere;
  }
  .code-card p {
    color: #111;
    font-size: 9pt;
    line-height: 1.3;
    margin: 1mm 0;
  }
  .code-card .url {
    font-size: 7.5pt;
  }
  .code-card img {
    width: 55mm;
    height: 55mm;
    max-width: 100%;
  }
  @page {
    size: A4;
    margin: 10mm;
  }
}
@media screen and (max-width: 720px) {
  .print-sheet {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
