import { useEffect, useRef, useState } from "react";
import type { DailyUsage } from "../../api";
import { money } from "./usage";

type Day = DailyUsage["buckets"][number];

function costText(day: Day) {
  if (day.costComplete) return money(day.costUsd);
  return day.costUsd === null ? "미확정" : `${money(day.costUsd)} + 미확정`;
}

function dateParts(start: string) {
  return start.split("-").map(Number);
}

function dateText(start: string) {
  return dateParts(start).join(". ");
}

function tickStep(peak: number) {
  const target = Math.max(1, peak / 4);
  const magnitude = 10 ** Math.floor(Math.log10(target));
  const factor = [1, 2, 2.5, 5].find(value => value * magnitude >= target) ?? 10;
  return Math.ceil(factor * magnitude);
}

export function UsageChart({ days, period }: { days: Day[]; period: string }) {
  const container = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(640);
  const [activeIndex, setActiveIndex] = useState<number | null>(null);
  useEffect(() => {
    const element = container.current;
    if (!element) return;
    const observer = new ResizeObserver(([entry]) => setWidth(Math.max(1, entry.contentRect.width)));
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  const peak = days.reduce<Day | null>((highest, day) => !highest || day.calls > highest.calls ? day : highest, null);
  const step = tickStep(peak?.calls ?? 0);
  const ticks = [0, step, step * 2, step * 3, step * 4];
  const maximum = step * 4;
  const left = String(maximum).length * 7 + 12;
  const right = Math.max(left + 1, width - 8);
  const top = 12;
  const height = width < 480 ? 196 : 264;
  const bottom = height - 24;
  const slot = (right - left) / Math.max(days.length, 1);
  const barWidth = slot * 0.66;
  const x = (index: number) => left + (index + 0.5) * slot;
  const pixels = (calls: number) => calls / maximum * (bottom - top);
  const labelCount = Math.min(days.length, 6);
  const labelIndices = Array.from({ length: labelCount }, (_, i) =>
    labelCount === 1 ? 0 : Math.round(i * (days.length - 1) / (labelCount - 1)));
  const tooltipWidth = Math.min(208, width);
  const active = activeIndex === null ? null : days[activeIndex];
  const [, peakMonth, peakDay] = peak ? dateParts(peak.start) : [];
  const peakText = peak && peak.calls > 0
    ? `최대 ${peakMonth}월 ${peakDay}일 ${peak.calls}건`
    : "호출 없음";

  return <section className="flex flex-col gap-3">
    <div className="flex flex-wrap items-end justify-between gap-2">
      <div className="flex flex-col gap-0.5">
        <h3 className="m-0 text-sm font-semibold text-foreground">일별 호출</h3>
        <p className="m-0 text-xs text-muted-foreground">성공과 실패를 쌓아서 보여요.</p>
      </div>
      <div className="flex gap-3 text-xs text-muted-foreground">
        <span className="flex items-center gap-1.5"><span aria-hidden="true" className="size-2.5 rounded-xs bg-accent" />성공</span>
        <span className="flex items-center gap-1.5"><span aria-hidden="true" className="size-2.5 rounded-xs bg-danger" />실패</span>
      </div>
    </div>
    <div ref={container} className="relative min-w-0">
      <svg role="img" aria-label={`${period} 일별 호출, ${peakText}`} viewBox={`0 0 ${width} ${height}`} width="100%"
        className="block text-[11px] tabular-nums" onPointerLeave={() => setActiveIndex(null)}>
        {ticks.map(tick => {
          const y = bottom - pixels(tick);
          return <g key={tick}>
            <line x1={left} x2={right} y1={y} y2={y} className="stroke-border" strokeDasharray={tick === 0 ? undefined : "2 4"} />
            <text x={left - 6} y={y} dominantBaseline="middle" textAnchor="end" className="fill-subtle-foreground">{tick}</text>
          </g>;
        })}
        {days.map((day, index) => {
          const center = x(index);
          const selected = activeIndex === index;
          const successHeight = pixels(day.succeededCalls);
          const failureHeight = pixels(day.failedCalls);
          return <g key={day.start} data-day={day.start} onPointerEnter={() => setActiveIndex(index)}>
            {selected && <rect x={center - slot / 2} y={top} width={slot} height={bottom - top} className="fill-muted" />}
            <g opacity={activeIndex === null || selected ? 1 : 0.5}>
              {successHeight > 0 && <rect x={center - barWidth / 2} y={bottom - successHeight}
                width={barWidth} height={successHeight} rx={1} className="fill-accent" />}
              {failureHeight > 0 && <rect x={center - barWidth / 2} y={bottom - successHeight - failureHeight}
                width={barWidth} height={failureHeight} rx={1} className="fill-danger" />}
            </g>
            <rect x={center - slot / 2} y={top} width={slot} height={bottom - top} fill="transparent" />
          </g>;
        })}
        {labelIndices.map(index => {
          const [, month, day] = dateParts(days[index].start);
          const labelX = Math.max(16, Math.min(width - 16, x(index)));
          return <text key={index} x={labelX} y={bottom + 16} textAnchor="middle" className="fill-subtle-foreground">{month}/{day}</text>;
        })}
      </svg>
      {active && activeIndex !== null && <div role="tooltip"
        className="pointer-events-none absolute top-1 z-10 flex flex-col gap-1 rounded-lg border border-border-strong bg-muted p-3 text-xs shadow-popover"
        style={{ width: tooltipWidth, left: Math.max(0, Math.min(width - tooltipWidth, x(activeIndex) + 8)) }}>
        <strong>{dateText(active.start)}</strong>
        <dl className="m-0 grid grid-cols-[auto_1fr] gap-x-2 gap-y-1 tabular-nums">
          <dt className="text-muted-foreground">성공</dt><dd className="m-0 text-right">{active.succeededCalls}건</dd>
          <dt className="text-muted-foreground">실패</dt><dd className="m-0 text-right text-danger">{active.failedCalls}건</dd>
          <dt className="border-t border-border-strong pt-1 text-muted-foreground">비용</dt>
          <dd className={`m-0 wrap-anywhere border-t border-border-strong pt-1 text-right ${active.costComplete ? "" : "text-warning"}`}>{costText(active)}</dd>
        </dl>
      </div>}
    </div>
    <div className="sr-only">
      <table>
        <caption>일별 호출 및 비용</caption>
        <thead><tr><th scope="col">날짜</th><th scope="col">성공</th><th scope="col">실패</th><th scope="col">비용</th></tr></thead>
        <tbody>{days.map(day => (
          <tr key={day.start}>
            <th scope="row">{dateText(day.start)}</th><td>{day.succeededCalls}건</td><td>{day.failedCalls}건</td><td>{costText(day)}</td>
          </tr>
        ))}</tbody>
      </table>
    </div>
  </section>;
}
