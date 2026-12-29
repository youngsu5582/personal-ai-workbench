/**
 * 콘솔의 로그인 세션.
 *
 * 브라우저는 OAuth 를 모른다. 콘솔 백엔드가 인가 서버와 코드 · 토큰을 주고받고, 리프레시 토큰은
 * 스크립트가 읽지 못하는 쿠키(`wb_refresh`, 경로 `/auth/session`)에만 둔다. 브라우저가 하는 일은 셋이다.
 *
 * - 로그인: {@link LOGIN_URL} 로 이동한다. 끝나면 쿠키가 생긴 채 `/` 로 돌아온다.
 * - 갱신: {@link refreshSession} 이 쿠키로 접근 토큰을 받는다. 처음 로그인한 뒤에도, 새로고침한 뒤에도 같은 길이다.
 * - 로그아웃: {@link logoutSession} 이 리프레시 토큰을 폐기하고 쿠키를 지운다.
 *
 * 접근 토큰은 메모리에만 둔다. 브라우저 저장소에 두지 않는다.
 *
 * 화면에 내려보내는 토큰은 로그인 동안 바꾸지 않는다 — 바꾸면 토큰에 기대는 목록들이 갱신 때마다 다시 불러온다.
 * 대신 요청을 보내는 곳이 {@link currentAccessToken} 으로 가장 최근 토큰을 쓴다.
 */
export type Session = { accessToken: string; expiresIn: number };

/** 로그인을 시작하는 주소. 콘솔 백엔드가 인가 서버로 보낸다. */
export const LOGIN_URL = "/auth/session/login";

/** 갱신이 401 이면 이만큼 기다렸다 한 번 더 한다. */
const RETRY_DELAY_MS = 400;

/** 새 토큰을 받으면 앱에 알리는 이벤트. 앱은 로그인 화면을 거두고 다음 갱신을 예약한다. */
export const SESSION_EVENT = "workbench:session";

let inFlight: Promise<Session | null> | null = null;
let latest: string | null = null;

/** 요청에 실을 접근 토큰. 갱신으로 받은 가장 최근 것이 있으면 그것을, 없으면 화면이 가진 것을 쓴다. */
export function currentAccessToken(fallback: string): string {
  return latest ?? fallback;
}

/** 로그인이 끝났을 때(로그아웃 · 갱신 실패) 메모리의 토큰을 버린다. */
export function forgetSession(): void {
  latest = null;
}

/**
 * 리프레시 쿠키로 새 접근 토큰을 받는다. 로그인돼 있지 않으면 `null` 이다.
 *
 * 같은 탭에서 여러 곳이 동시에 불러도 요청은 하나만 나간다 — 리프레시 토큰은 쓸 때마다 바뀌므로
 * 같은 쿠키로 두 번 보내면 하나는 진다.
 */
export function refreshSession(): Promise<Session | null> {
  inFlight ??= requestRefresh().finally(() => { inFlight = null; });
  return inFlight;
}

async function requestRefresh(): Promise<Session | null> {
  for (let attempt = 1; attempt <= 2; attempt++) {
    const response = await fetch("/auth/session/refresh", { method: "POST" });
    if (response.ok) {
      const session = await response.json() as Session;
      latest = session.accessToken;
      window.dispatchEvent(new CustomEvent<Session>(SESSION_EVENT, { detail: session }));
      return session;
    }
    if (response.status !== 401) throw new Error(`로그인 상태를 확인하지 못했어요 (${response.status})`);
    // 다른 탭이 같은 쿠키로 먼저 갱신했을 수 있다. 그 탭이 받은 새 쿠키가 이 브라우저에 자리 잡을 때까지 잠깐 기다렸다 한 번 더 한다.
    if (attempt === 1) await new Promise(resolve => setTimeout(resolve, RETRY_DELAY_MS));
  }
  return null;
}

/** 리프레시 토큰을 폐기하고 쿠키를 지운다. 이미 나간 접근 토큰은 만료될 때까지 유효하다. */
export async function logoutSession(): Promise<void> {
  forgetSession();
  await fetch("/auth/session/logout", { method: "POST" });
}

/**
 * 접근 토큰이 만료되기 전에 갱신할 시각(ms 뒤). 만료 1분 전이고, 수명이 아주 짧으면 절반이 지났을 때다.
 * 그 사이에 API 가 401 을 받아도 {@link refreshSession} 으로 한 번 더 받으므로 정확할 필요는 없다.
 */
export function refreshDelayMs(expiresIn: number): number {
  const seconds = expiresIn > 120 ? expiresIn - 60 : expiresIn / 2;
  return Math.max(seconds, 1) * 1000;
}
