// 콘솔 로그인 · 갱신 · 로그아웃을 실제 브라우저에서 따라가 본다.
//
//   (cd frontend && npm ci)        # Playwright 를 프런트의 의존성에서 빌려 쓴다
//   node scripts/console-session.cjs
//
// 서버는 8080 에 떠 있어야 한다 — Google 에 등록한 리디렉션 주소가 8080 뿐이다.
// 창이 뜨면 Google 로그인만 사람이 하고, 나머지는 스크립트가 확인한다.
// 로그아웃까지 하므로 끝나면 그 로그인은 쓸 수 없다.
//
// HttpOnly 는 쿠키 경로(/auth/session) 안의 페이지에서 본다. 경로 밖(/)에서는 HttpOnly 가 아니어도
// document.cookie 에 나타나지 않으므로 그곳에서 본 것은 아무것도 증명하지 않는다.
const path = require("path");
const { chromium } = require(require.resolve("playwright", { paths: [path.join(__dirname, "..", "frontend")] }));

const BASE = process.env.BASE_URL || "http://localhost:8080";
const COOKIE = "wb_refresh";
const results = [];
const check = (name, ok, detail = "") => {
  results.push({ name, ok });
  console.log(`${ok ? "✅" : "❌"} ${name}${detail ? "  — " + detail : ""}`);
};

const decodeJwt = (token) => {
  const [header, payload] = token.split(".").map((part) => JSON.parse(Buffer.from(part, "base64url").toString()));
  return { header, payload };
};

(async () => {
  // 자동화 표시를 끈 실제 Chrome 을 쓴다. Google 은 자동화 브라우저의 로그인을 막기도 한다.
  const browser = await chromium.launch({
    headless: false,
    channel: "chrome",
    ignoreDefaultArgs: ["--enable-automation"],
    args: ["--disable-blink-features=AutomationControlled"],
  });
  const context = await browser.newContext();
  const page = await context.newPage();

  const refreshCookie = async () =>
    (await context.cookies(`${BASE}/auth/session/refresh`)).find((c) => c.name === COOKIE);
  const refresh = () =>
    page.evaluate(async () => {
      const r = await fetch("/auth/session/refresh", { method: "POST" });
      return { status: r.status, body: r.status === 200 ? await r.json() : null, cacheControl: r.headers.get("cache-control") };
    });

  console.log("\n▶ 브라우저 창에서 Google 로그인을 마친다. (최대 5분 기다린다)\n");
  await page.goto(`${BASE}/auth/session/login`);
  await page.waitForURL((url) => url.origin === BASE && url.pathname === "/", { timeout: 5 * 60_000 });

  // 콜백
  check("콜백이 콘솔(/)로 돌려보냈다", new URL(page.url()).search === "", `URL=${page.url()}`);
  check("주소에 토큰이 실리지 않았다", !/token|code=/.test(page.url()));
  // 콘솔은 화면을 열 때 갱신을 불러 접근 토큰을 받는다. 로그인 화면 없이 서비스 선택이 보이면 그 길이 통한 것이다.
  const servicePicker = page.getByRole("combobox", { name: "서비스 선택" });
  const opened = await servicePicker.waitFor({ timeout: 15_000 }).then(() => true, () => false);
  check("콘솔이 로그인 화면 없이 열렸다", opened);
  await page.reload();
  const kept = await servicePicker.waitFor({ timeout: 15_000 }).then(() => true, () => false);
  check("새로고침해도 로그인이 유지된다", kept);

  // 쿠키 속성
  const first = await refreshCookie();
  check("리프레시 쿠키를 구웠다", !!first);
  if (!first) return finish(browser);
  check("HttpOnly", first.httpOnly === true);
  check("SameSite=Strict", first.sameSite === "Strict", `sameSite=${first.sameSite}`);
  check("Path=/auth/session", first.path === "/auth/session");
  const days = (first.expires - Date.now() / 1000) / 86400;
  check("지속 쿠키(14일)", days > 13.9 && days <= 14.01, `남은 일수=${days.toFixed(3)}`);
  console.log(`   Secure=${first.secure} (http 인 로컬은 false, 운영은 true)`);

  // 스크립트가 읽지 못한다
  await page.goto(`${BASE}/auth/session/not-a-page`);
  const visible = await page.evaluate(() => document.cookie);
  check("쿠키 경로 안의 페이지에서도 document.cookie 에 없다", !visible.includes(COOKIE), `document.cookie="${visible}"`);
  await page.goto(`${BASE}/`);

  // 갱신 — 회전
  const r1 = await refresh();
  check("갱신 1 → 200", r1.status === 200, `HTTP ${r1.status}`);
  const afterFirst = await refreshCookie();
  check("갱신 1 뒤 쿠키 값이 바뀌었다(회전)", !!afterFirst && afterFirst.value !== first.value);
  check("갱신 응답은 캐시하지 않는다", (r1.cacheControl || "").includes("no-store"), r1.cacheControl);
  if (r1.body) {
    const { header, payload } = decodeJwt(r1.body.accessToken);
    check("접근 토큰은 RS256", header.alg === "RS256", `alg=${header.alg} kid=${header.kid}`);
    console.log(`   sub=${payload.sub} aud=${payload.aud} iss=${payload.iss} 수명=${payload.exp - payload.iat}s expiresIn=${r1.body.expiresIn}`);
    check("본문에 리프레시 토큰이 없다", !("refreshToken" in r1.body) && !("refresh_token" in r1.body));
    const api = await page.evaluate(
      async (token) => (await fetch("/api/me", { headers: { Authorization: `Bearer ${token}` } })).status,
      r1.body.accessToken,
    );
    check("이 토큰으로 API 를 부를 수 있다 (/api/me)", api === 200, `HTTP ${api}`);
  }
  const r2 = await refresh();
  const afterSecond = await refreshCookie();
  check("갱신 2 → 200, 쿠키가 또 바뀌었다", r2.status === 200 && !!afterSecond && afterSecond.value !== afterFirst.value, `HTTP ${r2.status}`);
  if (!afterSecond) return finish(browser);

  // 회전된 옛 쿠키
  const current = afterSecond.value;
  await context.addCookies([{ ...afterSecond, value: first.value }]);
  const old = await refresh();
  check("회전된 옛 쿠키로 갱신 → 401", old.status === 401, `HTTP ${old.status}`);
  // 동시에 갱신해 진 탭이 이긴 탭의 새 쿠키를 지우지 않도록, 401 은 쿠키를 건드리지 않는다.
  check("그때 쿠키를 건드리지 않았다", (await refreshCookie())?.value === first.value);

  // 로그아웃 — 현재 쿠키를 되돌려 놓고 부른다
  await context.addCookies([{ ...afterSecond, value: current }]);
  const logout = await page.evaluate(async () => (await fetch("/auth/session/logout", { method: "POST" })).status);
  check("로그아웃 → 204", logout === 204, `HTTP ${logout}`);
  check("로그아웃이 쿠키를 지웠다", !(await refreshCookie()));
  await context.addCookies([{ ...afterSecond, value: current }]);
  const revoked = await refresh();
  check("폐기된 토큰으로 갱신 → 401", revoked.status === 401, `HTTP ${revoked.status}`);

  // 콜백이 세션을 지웠다면, 다시 인가 요청을 보낼 때 인가 코드가 아니라 Google 로그인으로 간다
  const start = await page.request.get(`${BASE}/auth/session/login`, { maxRedirects: 0 });
  const authorize = await page.request.get(`${BASE}${start.headers()["location"]}`, { maxRedirects: 0 });
  const next = authorize.headers()["location"] || "";
  check("로그인 세션이 남지 않았다(다시 로그인하면 Google 로 간다)", next.endsWith("/oauth2/authorization/google"), `→ ${next}`);

  await finish(browser);
})().catch((e) => {
  console.error("❌ 중단:", e.message);
  process.exit(1);
});

async function finish(browser) {
  const failed = results.filter((r) => !r.ok);
  console.log(`\n${results.length - failed.length}/${results.length} 통과${failed.length ? " — 실패: " + failed.map((f) => f.name).join(", ") : ""}`);
  await browser.close();
  process.exit(failed.length ? 1 : 0);
}
