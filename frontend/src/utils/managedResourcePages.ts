import type { ManagedResource, ManagedResourcePage, ManagedResourceQuery } from "../services/types";

export async function loadAllManagedResources(
  loadPage: (query: ManagedResourceQuery) => Promise<ManagedResourcePage | undefined>,
): Promise<ManagedResource[]> {
  const result = new Map<string, ManagedResource>();
  for (let page = 1; ; page++) {
    const response = await loadPage({ page, size: 100 });
    if (!response || response.page !== page || response.size < 1)
      throw new Error("资源分页加载失败，请重新加载后重试。");
    for (const item of response.items) result.set(item.id, item);
    if (page * response.size >= response.total) {
      if (result.size !== response.total) throw new Error("资源列表发生变化，请重新加载后重试。");
      return [...result.values()];
    }
    if (!response.items.length) throw new Error("资源列表发生变化，请重新加载后重试。");
  }
}
