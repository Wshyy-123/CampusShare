import type { SpaceKind } from "../types/campus";

const readingAreas = new Map([
  ["综合阅览区", "reading"],
  ["人文社科阅览区", "study"],
  ["自然科学阅览区", "science"],
  ["电子阅览区", "digital"],
  ["报刊阅览区", "periodicals"],
]);

const venues = {
  CLASSROOM: ["classroom", "flatroom", "lecture", "classside"],
  DISCUSSION_ROOM: ["seminar"],
  BADMINTON: ["badminton", "racket"],
  TABLE_TENNIS: ["pingpong", "tablehall"],
  TENNIS: ["court", "tennis"],
} as const;

export function readingScene(area?: string) {
  return readingAreas.get(area ?? "") ?? "reading";
}

export function sceneUrl(scene: string, small = false) {
  return `/images/spaces/campus/${scene}${small ? "-small" : ""}.webp`;
}

// Use the room or court code, independent of list order, filters and pagination.
export function spaceScene(kind: SpaceKind, type?: string, code = "", area?: string) {
  if (kind === "LIBRARY_SEAT") return readingScene(area);
  const group = kind !== "SPORTS" ? kind
    : type === "TABLE_TENNIS" || type === "TENNIS" ? type : "BADMINTON";
  const choices = venues[group];
  let hash = 0;
  for (const ch of code) hash = (Math.imul(hash, 31) + ch.charCodeAt(0)) >>> 0;
  const index = ((hash ^ (hash >>> 24)) >>> 0) % choices.length;
  return choices[index]!;
}
