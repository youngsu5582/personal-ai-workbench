import { useId, useState } from "react";
import { request, type Usage } from "../../api";
import { useLoad, type Context } from "../../shared/console-utils";
import { Button } from "../../shared/ui/button";
import { Input, Label } from "../../shared/ui/field";
import { Segmented } from "../../shared/ui/segmented";
import { Badge, Card } from "../../shared/ui/surface";
import { UsageScope, UsageSummary } from "./usage";
import {
  lastIncludedDate, localDay, presetRange, rangeDraft, rangeQuery, validateDateDraft,
  type UsageDateDraft, type UsagePreset, type UsageRange,
} from "./usage-range";

type Period = UsagePreset | "custom";
const periods = [
  { value: "month", label: "이번 달" },
  { value: "7", label: "7일" },
  { value: "30", label: "30일" },
  { value: "90", label: "90일" },
  { value: "custom", label: "직접 선택" },
] satisfies { value: Period; label: string }[];

function periodTitle(period: Period) {
  if (period === "month") return "이번 달 사용량";
  if (period === "custom") return "선택한 기간 사용량";
  return `최근 ${period}일 사용량`;
}

function monthDay(date: Date) {
  return `${date.getMonth() + 1}. ${date.getDate()}`;
}

export function UsagePage({ token, workspace }: Context) {
  const [selection, setSelection] = useState<{ period: Period; range: UsageRange }>(
    () => ({ period: "month", range: presetRange("month") }),
  );
  const [draft, setDraft] = useState<UsageDateDraft | null>(null);
  const [total, setTotal] = useState(false);
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const { period, range } = selection;
  const path = total ? "/api/usage/total" : "/api/usage";
  const query = rangeQuery(range).toString();
  const { value, error } = useLoad(
    () => request<Usage>(token, `${path}?${query}`, total ? undefined : workspace),
    [token, workspace, path, query],
  );

  function selectPeriod(next: Period) {
    if (next === "custom") {
      setDraft(rangeDraft(range));
      return;
    }
    setDraft(null);
    if (next !== period) setSelection({ period: next, range: presetRange(next) });
  }

  return <Card className="flex flex-col gap-5 p-4 sm:p-6">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div className="flex flex-col gap-1">
        <span className="text-[11px] font-semibold uppercase tracking-[0.08em] text-accent">Usage overview</span>
        <h2 className="m-0 text-base font-semibold tracking-normal text-foreground">{periodTitle(period)}</h2>
      </div>
      <Badge shape="pill" className="py-0.5">{monthDay(range.from)} – {monthDay(lastIncludedDate(range.to))} · {zone}</Badge>
    </div>
    <div className="flex flex-wrap items-end gap-3">
      <Segmented label="사용량 기간" value={draft ? "custom" : period} onChange={selectPeriod} options={periods}
        className="w-full max-w-[22rem] [&_button]:px-1 [&_button]:whitespace-nowrap" />
      {draft && <DateRangeForm draft={draft} onChange={setDraft} onApply={range => setSelection({ period: "custom", range })} />}
      <UsageScope total={total} onChange={setTotal} className="ml-auto w-56 max-w-full" />
    </div>
    <UsageSummary value={value} error={error} />
  </Card>;
}

function DateRangeForm({ draft, onChange, onApply }: {
  draft: UsageDateDraft;
  onChange: (draft: UsageDateDraft) => void;
  onApply: (range: UsageRange) => void;
}) {
  const id = useId();
  const { range, error } = validateDateDraft(draft);
  const today = localDay(new Date());
  const errorId = error ? `${id}-error` : undefined;

  return <form className="flex max-w-full flex-col gap-1.5" noValidate onSubmit={event => {
    event.preventDefault();
    if (range) onApply(range);
  }}>
    <div className="flex flex-wrap items-end gap-2">
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <Label htmlFor={`${id}-start`}>시작일</Label>
        <Input id={`${id}-start`} type="date" max={today} value={draft.start} aria-describedby={errorId}
          onChange={event => onChange({ ...draft, start: event.target.value })} />
      </div>
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <Label htmlFor={`${id}-end`}>종료일</Label>
        <Input id={`${id}-end`} type="date" max={today} value={draft.end} aria-describedby={errorId}
          onChange={event => onChange({ ...draft, end: event.target.value })} />
      </div>
      <Button variant="primary" type="submit" disabled={!range}>적용</Button>
    </div>
    {error && <p id={errorId} role="alert" className="m-0 text-xs text-danger">{error}</p>}
  </form>;
}
