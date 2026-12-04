import type { DailyUsage, Usage } from "../../api";
import { money } from "./usage";

function costNumber(cost: string | null) {
  return cost === null ? null : parseFloat(cost);
}

function changePercent(current: number | null, previous: number | null | undefined) {
  if (current === null || !previous) return null;
  const change = Math.round(((current - previous) / previous) * 100);
  return `${change > 0 ? "+" : ""}${change}%`;
}

function successRate(succeeded: number, calls: number) {
  return calls === 0 ? null : (succeeded / calls) * 100;
}

export function UsageMetrics({ current, previous, days }: {
  current: Usage;
  previous: Usage | null;
  days: DailyUsage["buckets"] | null;
}) {
  const rate = successRate(current.succeededCalls, current.calls);
  const costChange = current.costComplete && previous?.costComplete
    ? changePercent(costNumber(current.costUsd), costNumber(previous.costUsd))
    : null;

  return <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
    <Metric label="총 비용" value={money(current.costUsd)}
      caption={current.costComplete ? "비용 집계 완료" : "일부 호출 비용 미확정"}
      warning={!current.costComplete} change={costChange} tone="stroke-accent"
      trend={days?.map(day => day.costComplete ? costNumber(day.costUsd) : null)} />
    <Metric label="전체 호출" value={current.calls} unit="건" caption="선택한 기간의 전체 호출"
      change={changePercent(current.calls, previous?.calls)} tone="stroke-accent" trend={days?.map(day => day.calls)} />
    <Metric label="성공률" value={rate?.toFixed(1) ?? "—"} unit={rate === null ? undefined : "%"}
      caption={`성공 ${current.succeededCalls}건`} tone="stroke-success" trendMax={100}
      trend={days?.map(day => successRate(day.succeededCalls, day.calls))} />
    <Metric label="실패" value={current.failedCalls} unit="건" caption="실패한 호출"
      change={changePercent(current.failedCalls, previous?.failedCalls)} tone="stroke-danger" trend={days?.map(day => day.failedCalls)} />
  </div>;
}

function Metric({ label, value, unit, caption, warning, change, tone, trend, trendMax }: {
  label: string;
  value: string | number;
  unit?: string;
  caption: string;
  warning?: boolean;
  change?: string | null;
  tone: string;
  trend?: (number | null)[];
  trendMax?: number;
}) {
  return <div className="flex min-w-0 flex-col gap-2 rounded-lg border border-border bg-surface p-3 sm:p-4">
    <span className="text-xs text-muted-foreground">{label}</span>
    <div className="flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
      <strong className="min-w-0 wrap-anywhere text-2xl font-semibold tracking-tight text-foreground tabular-nums">
        {value}{unit && <small className="ml-0.5 text-[13px] font-normal text-muted-foreground">{unit}</small>}
      </strong>
      {change && <span className="text-[11px] text-muted-foreground tabular-nums">{change} 직전 같은 기간 대비</span>}
    </div>
    <span className={warning ? "text-xs text-warning" : "text-xs text-subtle-foreground"}>{caption}</span>
    {trend && <div className="mt-auto pt-1"><Sparkline values={trend} tone={tone} max={trendMax} /></div>}
  </div>;
}

function Sparkline({ values, tone, max }: { values: (number | null)[]; tone: string; max?: number }) {
  const width = 128;
  const ceiling = max ?? Math.max(0, ...values.map(value => value ?? 0));
  const segments: { x: number; y: number }[][] = [];
  let segment: { x: number; y: number }[] = [];
  values.forEach((value, index) => {
    if (value === null) {
      if (segment.length) segments.push(segment);
      segment = [];
      return;
    }
    const x = values.length === 1 ? width / 2 : 1 + index * (width - 2) / (values.length - 1);
    const y = 30 - (ceiling ? (value / ceiling) * 28 : 0);
    segment.push({ x, y });
  });
  if (segment.length) segments.push(segment);

  return <svg aria-hidden="true" viewBox={`0 0 ${width} 32`} preserveAspectRatio="none" className="block h-8 w-full max-w-32">
    {segments.map(points => {
      const [{ x, y }] = points;
      const coordinates = points.length === 1
        ? `${x - 0.5},${y} ${x + 0.5},${y}`
        : points.map(point => `${point.x},${point.y}`).join(" ");
      return <polyline key={x} points={coordinates} className={tone} fill="none" strokeWidth="1.4"
        strokeLinecap="round" strokeLinejoin="round" vectorEffect="non-scaling-stroke" />;
    })}
  </svg>;
}
