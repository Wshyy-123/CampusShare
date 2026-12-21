import assert from "node:assert/strict";
import { readFile, writeFile, mkdir, unlink } from "node:fs/promises";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parse } from "@vue/compiler-sfc";
import { createServer } from "vite";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const probe = resolve(root, ".checks", `place-print-${process.pid}.ts`);
await mkdir(dirname(probe), { recursive: true });
const source = await readFile(resolve(root, "src/views/PlaceCodePrintView.vue"), "utf8");
// Execute the real component script with only its service and window mocked.
const script = parse(source).descriptor.scriptSetup.content
  .replace(/from "\.\.\/([^\"]+)"/g, 'from "/src/$1"')
  .replace('"/src/composables/useCampus"', '"virtual:print-check-service"');
await writeFile(probe, `${script}\nexport {load,category,items,selected,cards,toggle,selectAll,clearAll,generate,print,loadError};\n`);
const savedWindow = globalThis.window;
let prints = 0;
globalThis.window = { location: { origin: "http://campus.example" }, print() { prints++; } };
const requests = [];
const resources = Array.from({ length: 205 }, (_, index) => ({ id: String(9007199254740000n + BigInt(index)),
  name: `资源${index}`, location: "模拟楼", unitLabel: `C${index}`,
  resourceType: index < 130 ? "LIBRARY_SEAT" : "CLASSROOM", enabled: index !== 150 }));
const [sport, quietPod, groupPod] = ["BADMINTON", "QUIET_POD", "GROUP_POD"].map(
  (resourceType, i) => ({ ...resources[0], resourceType, id: String(9007199254740205n + BigInt(i)) }),
);
resources.push(sport, quietPod, groupPod);
let fail = false;
globalThis.__placePrintCheckService = { state: { resources: [] }, isDemo: false, loadManagedResources: async query => {
  requests.push(query);
  if (fail) return undefined;
  return { items: resources.slice((query.page - 1) * 100, query.page * 100), total: resources.length, page: query.page, size: 100 };
} };
const server = await createServer({
  // Keep SSR checks from invalidating the running development server cache.
  cacheDir: resolve(dirname(fileURLToPath(import.meta.url)), "../node_modules/.vite-checks", "check-place-print"), root, envDir: false, mode: "test", appType: "custom", server: { middlewareMode: true },
  plugins: [{ name: "print-check-service", resolveId(id) { if (id === "virtual:print-check-service") return "\0print-check-service"; },
    load(id) { if (id === "\0print-check-service") return "export const useCampus=()=>globalThis.__placePrintCheckService"; } }] });
try {
  const component = await server.ssrLoadModule(`/.checks/place-print-${process.pid}.ts`);
  await component.load();
  assert.deepEqual(requests.map(query => [query.page, query.size]), [[1,100],[2,100],[3,100]]);
  assert.equal(component.items.value.length, 75); // first 130 seats must not hide later classrooms
  assert.equal(component.items.value.find(item => item.code === "C150").disabled, true);
  const [a,b] = component.items.value.map(item => item.id);
  component.toggle(a); await component.generate();
  assert.equal(component.cards.value[0].id, a);
  assert.ok(component.cards.value[0].url.endsWith(`/places/${a}`));
  assert.ok(component.cards.value[0].image.startsWith("data:image/png;base64,"));
  component.toggle(a); component.print();
  assert.equal(component.selected.value.size, 0);
  assert.equal(component.cards.value.length, 0);
  assert.equal(prints, 0);
  component.toggle(a); await component.generate(); component.toggle(b);
  assert.equal(component.cards.value.length, 0); component.print(); assert.equal(prints, 0);
  await component.generate(); assert.equal(component.cards.value.length, 2);
  component.print(); assert.equal(prints, 1);
  const pending = component.generate(); component.toggle(a); await pending;
  assert.equal(component.cards.value.length, 0); // an old async generation cannot restore stale cards
  component.clearAll(); assert.equal(component.selected.value.size, 0);
  component.toggle(a);
  component.category.value = "SPORTS";
  assert.deepEqual(component.items.value.map(({ id }) => id), [sport.id]);
  component.selectAll();
  component.category.value = "QUIET_POD";
  assert.deepEqual(component.items.value.map(({ id }) => id), [quietPod.id]);
  component.selectAll();
  await component.generate();
  assert.deepEqual(component.cards.value.map(({ id }) => id), [a, sport.id, quietPod.id]);
  assert.ok(component.cards.value[1].url.endsWith(`/places/${sport.id}`));
  assert.equal(component.cards.value[2].url, `http://campus.example/resources?kind=DISCUSSION_ROOM&booth=${quietPod.id}`);
  fail = true; await component.load(); assert.match(component.loadError.value, /资源分页加载失败/);
  const { loadAllManagedResources } = await server.ssrLoadModule("/src/utils/managedResourcePages.ts");
  const all = await loadAllManagedResources(async ({page}) => ({ page, size: 2, total: 5,
    items: resources.slice((page-1)*2, Math.min(page*2, 5)) }));
  assert.equal(all.length, 5);
  await assert.rejects(loadAllManagedResources(async () => ({ page: 1, size: 100, total: 2, items: [] })), /发生变化/);
  console.log("PASS: print categories, cross-category selection, quiet pod route, opaque IDs, disabled resources and print guards");
} finally {
  await server.close(); await unlink(probe);
  if (savedWindow === undefined) delete globalThis.window; else globalThis.window = savedWindow;
  delete globalThis.__placePrintCheckService;
}
