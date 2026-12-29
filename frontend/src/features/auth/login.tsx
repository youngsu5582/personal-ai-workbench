import { useEffect, useState } from "react";
import { Sparkles } from "lucide-react";
import { LOGIN_URL } from "../../shared/session";
import { Button } from "../../shared/ui/button";

/**
 * 로그인 화면. 로그인은 콘솔 백엔드가 인가 서버 · Google 과 주고받고, 끝나면 리프레시 쿠키가 생긴 채 `/` 로 돌아온다.
 * 돌아온 뒤에는 앱이 갱신을 불러 접근 토큰을 받으므로 이 화면은 토큰을 다루지 않는다.
 */
export function Login({ error }: { error?: string }) {
  // 콜백이 실패하면 `/?login=failed` 로 돌아온다. 한 번 보여 주고 주소에서 지운다.
  const [failed] = useState(() => new URLSearchParams(location.search).get("login") === "failed");
  useEffect(() => {
    if (failed) history.replaceState(null, "", location.pathname);
  }, [failed]);
  const message = failed ? "로그인하지 못했어요. 다시 시도해 주세요." : error;
  return (
    <div className="grid min-h-screen place-items-center bg-background px-4 text-foreground">
      <div className="flex w-full max-w-sm flex-col items-center gap-5 rounded-xl border border-border bg-surface px-8 py-10 text-center">
        <span className="grid size-10 place-items-center rounded-lg bg-primary text-primary-foreground"><Sparkles className="size-5" aria-hidden="true" /></span>
        <div className="flex flex-col gap-1.5">
          <h1 className="m-0 text-xl font-semibold tracking-[-0.01em] text-foreground">Workbench에 오신 것을 환영해요</h1>
          <p className="m-0 text-[13px] text-muted-foreground">로그인하고 나만의 AI 작업을 시작해 보세요.</p>
        </div>
        <Button asChild variant="primary" className="w-full no-underline"><a href={LOGIN_URL}>Google로 로그인</a></Button>
        {message && <p role="alert" className="m-0 w-full rounded-md bg-danger-soft px-3 py-2 text-[13px] text-danger">{message}</p>}
        <p className="m-0 text-xs text-subtle-foreground">한 번 로그인하면 이 브라우저에서 로그인이 유지돼요.</p>
      </div>
    </div>
  );
}
