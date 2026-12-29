import { expect, test, type Page, type Route } from "@playwright/test";

/**
 * 콘솔의 로그인 세션 — 화면을 열 때 갱신으로 로그인을 잇고, API 가 401 이면 한 번 갱신하고, 로그아웃은 콘솔 백엔드에 맡긴다.
 * 서버는 흉내만 낸다. 쿠키 · 토큰 회전 같은 서버 동작은 ConsoleSessionTest 와 scripts/console-session.cjs 가 본다.
 */

const services = [{ uuid: "workspace-a", name: "첫 서비스", isDefault: true }];

/** 로그인한 뒤 대시보드가 부르는 API. [services] 를 바꿔 끼우면 그 응답을 쓴다. */
async function consoleApis(page: Page, onServices: (route: Route) => unknown = route => route.fulfill({ json: services })) {
  await page.route("**/api/services", onServices);
  await page.route("**/api/usage**", route => route.fulfill({ json: {
    calls: 0, succeededCalls: 0, failedCalls: 0, costUsd: "0.00", costComplete: true, byModel: [],
  } }));
  await page.route("**/api/jobs?**", route => route.fulfill({ json: { items: [], hasNext: false } }));
  await page.route("**/api/models?**", route => route.fulfill({ json: { models: [] } }));
  await page.route("**/api/templates", route => route.fulfill({ json: [] }));
}

/** 갱신 엔드포인트가 차례로 줄 답. 다 쓰면 마지막 답을 되풀이한다. 몇 번 불렸는지 돌려준다. */
async function refreshAnswers(page: Page, answers: Array<{ status: 200; token: string } | { status: 401 }>) {
  const calls = { count: 0 };
  await page.route("**/auth/session/refresh", route => {
    const answer = answers[Math.min(calls.count, answers.length - 1)];
    calls.count++;
    return answer.status === 200
      ? route.fulfill({ json: { accessToken: answer.token, tokenType: "Bearer", expiresIn: 900 } })
      : route.fulfill({ status: 401 });
  });
  return calls;
}

const loginHeading = (page: Page) => page.getByRole("heading", { name: "Workbench에 오신 것을 환영해요" });
const servicePicker = (page: Page) => page.getByRole("combobox", { name: "서비스 선택" });

test("로그인돼 있지 않으면 로그인 화면을 보이고, 로그인은 콘솔 백엔드에서 시작한다", async ({ page }) => {
  await refreshAnswers(page, [{ status: 401 }]);

  await page.goto("/");

  await expect(loginHeading(page)).toBeVisible();
  await expect(page.getByRole("link", { name: "Google로 로그인" })).toHaveAttribute("href", "/auth/session/login");
});

test("로그인에 실패해 돌아오면 알리고 주소에서 지운다", async ({ page }) => {
  await refreshAnswers(page, [{ status: 401 }]);

  await page.goto("/?login=failed");

  await expect(page.getByRole("alert")).toContainText("로그인하지 못했어요");
  await expect(page).toHaveURL(/\/$/);
});

test("리프레시 쿠키가 있으면 새로고침해도 로그인이 이어진다", async ({ page }) => {
  const refresh = await refreshAnswers(page, [{ status: 200, token: "t1" }]);
  await consoleApis(page);

  await page.goto("/");
  await expect(servicePicker(page)).toContainText("첫 서비스");
  await page.reload();

  await expect(servicePicker(page)).toContainText("첫 서비스");
  await expect(loginHeading(page)).toHaveCount(0);
  expect(refresh.count).toBe(2);
});

test("갱신이 401 이면 잠깐 뒤 한 번 더 해 본다 — 다른 탭이 같은 쿠키로 먼저 갱신한 경우", async ({ page }) => {
  const refresh = await refreshAnswers(page, [{ status: 401 }, { status: 200, token: "t1" }]);
  await consoleApis(page);

  await page.goto("/");

  await expect(servicePicker(page)).toContainText("첫 서비스");
  expect(refresh.count).toBe(2);
});

test("API 가 401 이면 갱신해 받은 새 토큰으로 다시 보낸다", async ({ page }) => {
  await refreshAnswers(page, [{ status: 200, token: "expired" }, { status: 200, token: "fresh" }]);
  const sent: string[] = [];
  await consoleApis(page, route => {
    const authorization = route.request().headers()["authorization"];
    sent.push(authorization);
    return authorization === "Bearer fresh" ? route.fulfill({ json: services }) : route.fulfill({ status: 401 });
  });

  await page.goto("/");

  await expect(servicePicker(page)).toContainText("첫 서비스");
  expect(sent[0]).toBe("Bearer expired");
  expect(sent).toContain("Bearer fresh");
});

test("갱신해도 401 이면 로그인 화면으로 돌아간다", async ({ page }) => {
  await refreshAnswers(page, [{ status: 200, token: "t1" }, { status: 401 }]);
  await consoleApis(page, route => route.fulfill({ status: 401 }));

  await page.goto("/");

  await expect(loginHeading(page)).toBeVisible();
});

test("로그아웃하면 콘솔 백엔드에 폐기를 맡기고 로그인 화면으로 간다", async ({ page }) => {
  await refreshAnswers(page, [{ status: 200, token: "t1" }]);
  await consoleApis(page);
  let loggedOut = false;
  await page.route("**/auth/session/logout", route => {
    loggedOut = route.request().method() === "POST";
    return route.fulfill({ status: 204 });
  });
  await page.goto("/");
  await expect(servicePicker(page)).toContainText("첫 서비스");

  await page.getByRole("navigation", { name: "주 메뉴" }).getByRole("button", { name: "설정" }).click();
  await page.getByRole("button", { name: "로그아웃" }).click();

  await expect(loginHeading(page)).toBeVisible();
  expect(loggedOut).toBe(true);
});
