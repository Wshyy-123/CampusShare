<script setup lang="ts">
import { computed, ref } from "vue";
import QRCode from "qrcode";
import { useCampus } from "../composables/useCampus";
import { placeCodeUrl } from "../utils/placeCode";
import type { Space } from "../types/campus";

interface CodeCard {
  id: string;
  name: string;
  location: string;
  code: string;
  disabled: boolean;
  url: string;
  image: string;
}

const { state } = useCampus();
const selected = ref<Set<string>>(new Set());
const cards = ref<CodeCard[]>([]);
const generating = ref(false);
const error = ref("");

const candidates = computed<Space[]>(() =>
  state.resources.filter(
    (space) => space.kind === "SPORTS" || space.kind === "CLASSROOM",
  ),
);
const baseUrl =
  import.meta.env.VITE_PUBLIC_BASE_URL || window.location.origin;
const loopback = computed(() =>
  ["localhost", "127.0.0.1", "[::1]"].includes(new URL(baseUrl).hostname),
);
const selectedCount = computed(() => selected.value.size);
const allSelected = computed(
  () =>
    candidates.value.length > 0 &&
    candidates.value.every((space) => selected.value.has(space.id)),
);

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
  selected.value = new Set(candidates.value.map((space) => space.id));
}

function clearAll() {
  selected.value = new Set();
  cards.value = [];
}

async function generate() {
  if (selectedCount.value === 0) return;
  generating.value = true;
  error.value = "";
  try {
    const result: CodeCard[] = [];
    for (const space of candidates.value) {
      if (!selected.value.has(space.id)) continue;
      const url = placeCodeUrl(space.id, baseUrl);
      const image = await QRCode.toDataURL(url, { width: 512, margin: 1 });
      result.push({
        id: space.id,
        name: space.name,
        location: space.location,
        code: space.code,
        disabled: Boolean(space.disabled),
        url,
        image,
      });
    }
    cards.value = result;
  } catch (exception) {
    error.value =
      exception instanceof Error ? exception.message : "生成二维码失败";
  } finally {
    generating.value = false;
  }
}

function print() {
  if (cards.value.length === 0) return;
  window.print();
}
</script>

<template>
  <section class="page-intro no-print">
    <span class="eyebrow">ADMIN / 地点码</span>
    <h1>批量打印地点码<span class="heading-note">教室与体育场地</span></h1>
    <p>勾选资源后生成二维码打印页，二维码只包含地点链接，不含账户信息。</p>
  </section>

  <div class="panel no-print">
    <div class="inline-actions">
      <button class="button secondary" type="button" @click="selectAll">
        全选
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
        {{ generating ? "生成中…" : "生成打印页" }}
      </button>
      <button
        class="button"
        type="button"
        :disabled="cards.length === 0"
        @click="print"
      >
        打印
      </button>
    </div>
    <p v-if="loopback" class="error-message" role="alert">
      当前站点地址是 localhost/127.0.0.1，手机扫码无法访问；请配置
      VITE_PUBLIC_BASE_URL 为手机可访问的地址后再生成。
    </p>
    <p v-if="error" class="error-message" role="alert">{{ error }}</p>
  </div>

  <div class="panel no-print">
    <h2>选择资源</h2>
    <ul class="resource-list">
      <li v-for="space in candidates" :key="space.id">
        <label class="resource-item">
          <input
            type="checkbox"
            :checked="isSelected(space.id)"
            @change="toggle(space.id)"
          />
          <span class="name">{{ space.name }}</span>
          <span class="meta">{{ space.location }} · {{ space.code }}</span>
          <span v-if="space.disabled" class="tag">已停用</span>
        </label>
      </li>
    </ul>
    <p v-if="allSelected" class="muted">已全选 {{ candidates.length }} 个资源。</p>
  </div>

  <section v-if="cards.length" class="print-sheet" aria-label="地点码打印页">
    <article v-for="card in cards" :key="card.id" class="code-card">
      <img :src="card.image" :alt="`${card.name} 地点码`" />
      <h3>{{ card.name }}</h3>
      <p>{{ card.location }}</p>
      <p class="code">编号 {{ card.code }}</p>
      <p v-if="card.disabled" class="disabled">已停用</p>
      <p class="url">{{ card.url }}</p>
    </article>
  </section>
</template>

<style scoped>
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
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 8px;
}
.resource-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--border);
  border-radius: 10px;
  cursor: pointer;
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
    padding: 0;
    gap: 10mm;
  }
  .code-card {
    border: 1px solid #444;
  }
  @page {
    size: A4;
    margin: 10mm;
  }
}
@media (max-width: 720px) {
  .print-sheet {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
