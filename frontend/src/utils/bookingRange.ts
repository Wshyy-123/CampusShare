import { hasStarted, isBookingDay } from "./bookingTime";

export function timeToHour(value: string): number {
  if (!/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(value)) return NaN;
  const [hour, minute] = value.split(":").map(Number);
  return hour + minute / 60;
}

export function validBookingRange(date: string, start: number, end: number, now = Date.now()): boolean {
  return Number.isFinite(start) && Number.isFinite(end) && start >= 0 && start < end && end <= 24
    && isBookingDay(date, now) && !hasStarted(date, start, now);
}
