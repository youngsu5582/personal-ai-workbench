export type UsageRange = { from: Date; to: Date };
export type UsagePreset = "month" | "7" | "30" | "90";
export type UsageDateDraft = { start: string; end: string };

export function localDay(date: Date) {
  const year = String(date.getFullYear()).padStart(4, "0");
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function startOfDay(date: Date) {
  const midnight = new Date(date);
  midnight.setHours(0, 0, 0, 0);
  return midnight;
}

export function shiftDay(date: Date, days: number) {
  const shifted = new Date(date);
  shifted.setDate(shifted.getDate() + days);
  return startOfDay(shifted);
}

export function presetRange(preset: UsagePreset, now = new Date()): UsageRange {
  const offset = preset === "month" ? 1 - now.getDate() : 1 - Number(preset);
  const from = shiftDay(now, offset);
  // 월이 시작되는 바로 그 순간에도 서버가 받는 양의 길이를 보장한다.
  const to = new Date(Math.max(now.getTime(), from.getTime() + 1));
  return { from, to };
}

export function lastIncludedDate(to: Date) {
  return new Date(to.getTime() - 1);
}

export function rangeDraft({ from, to }: UsageRange): UsageDateDraft {
  return { start: localDay(from), end: localDay(lastIncludedDate(to)) };
}

export function validateDateDraft({ start, end }: UsageDateDraft, now = new Date()) {
  const from = new Date(`${start}T00:00:00`);
  const lastDay = new Date(`${end}T00:00:00`);
  if (!Number.isFinite(from.getTime()) || !Number.isFinite(lastDay.getTime())) return { range: null };
  if (from > lastDay) return { range: null, error: "시작일이 종료일보다 늦어요." };
  if (lastDay > shiftDay(from, 89)) return { range: null, error: "한 번에 90일까지 볼 수 있어요." };
  if (lastDay > startOfDay(now)) return { range: null, error: "종료일은 오늘까지만 선택할 수 있어요." };
  return { range: { from, to: shiftDay(lastDay, 1) } };
}

export function rangeQuery({ from, to }: UsageRange) {
  return new URLSearchParams({ from: from.toISOString(), to: to.toISOString() });
}
