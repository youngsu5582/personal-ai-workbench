import { useState, type ReactNode } from "react";
import { Activity, CheckCircle2, CircleDollarSign, Cpu, TriangleAlert, XCircle } from "lucide-react";
import { request, type Usage } from "../../api";
import { useLoad } from "../../shared/console-utils";
import { Avatar } from "../../shared/ui/avatar";
import { Segmented } from "../../shared/ui/segmented";
import { Badge, Card } from "../../shared/ui/surface";

/**
 * 서버 금액은 소수 여덟 자리 문자열(`"11.19000000"`)이다. 끝의 0 만 지우고 두 자리는 남긴다.
 * 반올림하지 않는다 — 호출당 $0.00019 같은 값이 $0.00 으로 보이면 안 되고, 숫자로 바꾸면 부동소수를 거친다.
 */
export function money(value: string | null) {
  if (value === null) return "—";
  const [whole, fraction = ""] = value.split(".");
  return `$${whole}.${fraction.replace(/0+$/, "").padEnd(2, "0")}`;
}

function Metric({ icon: Icon, label, value, unit, caption }: { icon: typeof Activity; label: string; value: string | number; unit?: string; caption: string }) {
  return <div className="flex min-w-0 flex-col gap-2 rounded-lg border border-border bg-surface p-4">
    <span className="flex items-center gap-1.5 text-xs text-muted-foreground"><Icon className="size-3.5" aria-hidden="true" />{label}</span>
    <strong className="text-2xl font-semibold tracking-[-0.02em] text-foreground tabular-nums">{value}{unit && <small className="ml-0.5 text-[13px] font-normal text-muted-foreground">{unit}</small>}</strong>
    <span className="text-xs text-subtle-foreground">{caption}</span>
  </div>;
}

export function UsagePanel({
  token,
  workspace,
}: {
  token: string;
  workspace: string;
}) {
  const [total, setTotal] = useState(false);
  const { value, error } = useLoad(
    () =>
      request<Usage>(
        token,
        total ? "/api/usage/total" : "/api/usage",
        total ? undefined : workspace,
      ),
    [token, workspace, total],
  );
  return (
    <Card className="flex flex-col gap-5 p-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex flex-col gap-1">
          <span className="text-[11px] font-semibold uppercase tracking-[0.08em] text-accent">Usage overview</span>
          <h2 className="m-0 text-base font-semibold tracking-normal text-foreground">이번 달 사용량</h2>
          <p className="m-0 text-[13px] text-muted-foreground">모델별 호출과 비용을 한눈에 살펴보세요.</p>
        </div>
        <Badge shape="pill" className="gap-1.5 py-0.5"><Activity className="size-3" aria-hidden="true" />이번 달 · UTC</Badge>
      </div>
      <UsageScope total={total} onChange={setTotal} />
      <UsageLoadState ready={value !== null} error={error}>
        {value && <>
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <Metric icon={CircleDollarSign} label="총 비용" value={money(value.costUsd)} caption={value.costComplete ? "비용 집계 완료" : "일부 호출 비용 미확정"} />
            <Metric icon={Activity} label="전체 호출" value={value.calls} unit="건" caption="선택한 범위의 전체 호출" />
            <Metric icon={CheckCircle2} label="성공" value={value.succeededCalls} unit="건" caption="정상 처리된 호출" />
            <Metric icon={XCircle} label="실패" value={value.failedCalls} unit="건" caption="실패한 호출" />
          </div>
          {!value.costComplete && <CostWarning />}
          <ModelUsage usage={value} />
        </>}
      </UsageLoadState>
    </Card>
  );
}

export function UsageScope({ total, onChange, className }: { total: boolean; onChange: (total: boolean) => void; className?: string }) {
  return <Segmented label="사용량 범위" value={total ? "total" : "current"} onChange={v => onChange(v === "total")} className={className ?? "w-56"}
    options={[{ value: "current", label: "현재 서비스" }, { value: "total", label: "전체 서비스" }]} />;
}

export function UsageLoadState({ ready, error, children }: { ready: boolean; error: string; children: ReactNode }) {
  return error ? (
    <p role="alert" className="m-0 rounded-md bg-danger-soft px-3 py-2 text-[13px] text-danger">{error}</p>
  ) : ready ? children : <UsageLoading />;
}

export function UsageLoading() {
  return <p className="m-0 text-[13px] text-muted-foreground">사용량을 불러오는 중이에요…</p>;
}

export function CostWarning() {
  return <p className="m-0 flex items-start gap-2 rounded-md bg-warning-soft px-3 py-2 text-[13px] text-warning">
    <TriangleAlert className="mt-0.5 size-3.5 shrink-0" aria-hidden="true" />
    아직 비용이 확인되지 않은 호출이 있어요. 표시된 금액은 확인된 비용의 합계예요.
  </p>;
}

/** 서버가 보내는 십진 금액을 정렬할 때도 자리수를 보존한다. */
function compareCost(a: string, b: string) {
  const [aWhole, aFraction = ""] = a.split(".");
  const [bWhole, bFraction = ""] = b.split(".");
  const scale = Math.max(aFraction.length, bFraction.length);
  const left = BigInt(aWhole + aFraction.padEnd(scale, "0"));
  const right = BigInt(bWhole + bFraction.padEnd(scale, "0"));
  return left < right ? -1 : left > right ? 1 : 0;
}

function compareModels(a: Usage["byModel"][number], b: Usage["byModel"][number]) {
  if (a.costUsd === null) return b.costUsd === null ? b.calls - a.calls : 1;
  if (b.costUsd === null) return -1;
  return compareCost(b.costUsd, a.costUsd);
}

function CostShare({ cost, total }: { cost: string; total: string }) {
  const totalCost = parseFloat(total);
  const share = totalCost === 0 ? 0 : (parseFloat(cost) / totalCost) * 100;
  return <div className="col-span-2 flex flex-col gap-1 sm:col-span-1 sm:w-32 lg:w-40">
    <div className="h-1.5 overflow-hidden rounded-full bg-muted" aria-hidden="true">
      <div className="h-full bg-accent" style={{ width: `${share}%` }} />
    </div>
    <span className="text-[11px] text-subtle-foreground">비용의 {Math.round(share)}%</span>
  </div>;
}

export function ModelUsage({ usage, detailed = false }: { usage: Usage; detailed?: boolean }) {
  const models = detailed ? [...usage.byModel].sort(compareModels) : usage.byModel;
  return <div className="flex flex-col gap-3">
    <div className="flex items-end justify-between gap-3">
      <div className="flex flex-col gap-0.5">
        <h3 className="m-0 text-sm font-semibold text-foreground">모델별 사용량</h3>
        <p className="m-0 text-xs text-muted-foreground">
          {detailed ? "비용 비중이 큰 순서예요." : "호출에 사용한 제공자와 모델을 확인하세요."}
        </p>
      </div>
      <span className="text-xs text-subtle-foreground">{models.length}개 모델</span>
    </div>
    {models.length === 0 ? (
      <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed border-border px-4 py-8 text-center">
        <Cpu className="size-5 text-subtle-foreground" aria-hidden="true" />
        <p className="m-0 text-[13px] text-muted-foreground">이 기간에 기록된 모델 사용량이 없어요.</p>
      </div>
    ) : (
      <div className="flex flex-col divide-y divide-border overflow-hidden rounded-lg border border-border">
        {models.map(model => (
          <div className={detailed
            ? "grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-2 px-3 py-3 sm:grid-cols-[minmax(0,1fr)_8rem_minmax(6rem,auto)] sm:px-4 lg:grid-cols-[minmax(0,1fr)_10rem_minmax(6rem,auto)]"
            : "flex items-center gap-3 px-4 py-3"} key={model.provider + ":" + model.model}>
            <div className="flex min-w-0 flex-1 items-center gap-3">
              <Avatar label={model.provider} seed={model.provider.toLowerCase()} />
              <div className="flex min-w-0 flex-1 flex-col">
                <strong className="text-[13px] font-medium text-foreground">{model.provider.toLowerCase() === "openai" ? "OpenAI" : model.provider}</strong>
                <span className="truncate font-mono text-[11px] text-muted-foreground">{model.model}</span>
              </div>
            </div>
            <div className={detailed ? "col-start-2 row-start-1 flex flex-col items-end sm:col-start-3" : "flex flex-col items-end"}>
              <strong className="text-right text-[13px] font-semibold text-foreground tabular-nums">{money(model.costUsd)}</strong>
              <span className="text-right text-[11px] text-subtle-foreground">
                {detailed ? `${model.calls}건 · 실패 ${model.failedCalls}` : `${model.calls}건 호출`}
              </span>
            </div>
            {detailed && model.costUsd !== null && usage.costUsd !== null && <CostShare cost={model.costUsd} total={usage.costUsd} />}
          </div>
        ))}
      </div>
    )}
  </div>;
}
