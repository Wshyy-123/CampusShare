export function placeCodeUrl(resourceId: string, origin: string, resourceType?: string): string {
  if (!/^[1-9][0-9]*$/.test(resourceId)) throw new Error("资源编号无效");
  const base = new URL(origin);
  if (
    !["http:", "https:"].includes(base.protocol) ||
    base.username ||
    base.password ||
    base.search ||
    base.hash
  )
    throw new Error("站点地址无效");
  if (!base.pathname.endsWith("/")) base.pathname += "/";
  if (resourceType === "QUIET_POD") {
    const url = new URL("resources", base);
    url.searchParams.set("kind", "DISCUSSION_ROOM");
    url.searchParams.set("booth", resourceId);
    return url.href;
  }
  return new URL(`places/${resourceId}`, base).href;
}
