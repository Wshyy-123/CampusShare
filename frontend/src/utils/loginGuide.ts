import { localDate } from "./presentation";

const dayMs = 24 * 60 * 60 * 1000;
const storageKey = (userId: string) => `campusshare:guide-until:${userId}`;

export function shouldShowGuide(userId: string, now = Date.now()): boolean {
  try {
    const until = Number(localStorage.getItem(storageKey(userId)));
    return !Number.isFinite(until) || until <= now;
  } catch {
    // Browsers can disable local storage. Login and dismissal must still work.
    return true;
  }
}

export function snoozeGuide(userId: string, period: "today" | "week", now = Date.now()): boolean {
  const until = period === "today"
    ? Date.parse(`${localDate(new Date(now))}T00:00:00+08:00`) + dayMs
    : now + 7 * dayMs;
  try {
    localStorage.setItem(storageKey(userId), String(until));
    return true;
  } catch {
    return false;
  }
}
