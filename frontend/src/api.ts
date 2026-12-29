import { currentAccessToken, refreshSession } from "./shared/session";
export type Service = { uuid: string; name: string; isDefault: boolean };
export type Key = {
  uuid: string;
  name: string;
  keyHint: string;
  createdAt: string;
  expiresAt: string | null;
  revokedAt: string | null;
};
export type Usage = {
  calls: number;
  succeededCalls: number;
  failedCalls: number;
  costUsd: string | null;
  costComplete: boolean;
  byModel: {
    provider: string;
    model: string;
    calls: number;
    succeededCalls: number;
    failedCalls: number;
    costKnownCalls: number;
    costUsd: string | null;
  }[];
};
export type DailyUsage = {
  from: string;
  to: string;
  zone: string;
  /** 지원하는 단위는 "day"다. */
  unit: string;
  /** 호출이 있었던 날만 날짜순으로 받는다. */
  buckets: {
    start: string;
    calls: number;
    succeededCalls: number;
    failedCalls: number;
    /** 아는 비용만 더한 값이다. 하나도 모르면 null이다. */
    costUsd: string | null;
    costKnownCalls: number;
    costComplete: boolean;
  }[];
};
/** 판정의 근거 하나. 글이거나, 파일을 가리키는 참조다. */
export type DecisionEvidence =
  | { type: "text"; text: string }
  | { type: "image"; source: { type: string; sha256: string } };
/** 요청이 참조한 파일. 올린 파일은 `url` 이 없고, 서명할 수 없으면 `previewUrl` 이 없다. */
export type JobInput = {
  source: { type: string; sha256: string };
  url: string | null;
  previewUrl: string | null;
  /** 파일의 형식. 이미지로 그릴지 오디오로 그릴지 가른다. 찾지 못한 참조는 null. */
  mimeType: string | null;
};
/** 목록 항목과 상세가 같은 모양이다. */
export type Job = {
  uuid: string;
  status: string;
  type: string;
  model: string;
  createdAt: string;
  taskCount: number;
  option: {
    type: string;
    prompt?: string;
    instructions?: string;
    /** 글의 모양. `json-schema` 면 `schema` 가 JSON Schema 원문 문자열이다. */
    output?: { type: string; schema?: string };
    input?: DecisionEvidence[];
    questions?: { name: string; instructions: string }[];
    /** TTS(`audio-generate`)의 글 · 목소리 · 말투. */
    text?: string;
    voice?: string;
    style?: string;
  };
  inputs: JobInput[];
  progress: { total: number; succeeded: number; failed: number };
  tasks: {
    status: string;
    failureReason: string | null;
    /** 마지막 시도가 집힌 시각과 끝난 시각. 시각을 남기기 전에 끝난 결과는 둘 다 없다. */
    startedAt?: string | null;
    finishedAt?: string | null;
    /**
     * 그릴지 재생할지는 `mimeType` 으로 가른다. 이미지는 가로 · 세로, 오디오는 재생 길이(초)가 있다.
     * `previews` 는 대신 그릴 작은 그림들이다. 크기(짧은 변) 순이고, 없으면 원본으로 그린다 — [previewAtLeast].
     */
    files: { url: string; previewUrl: string | null; downloadUrl?: string | null; sha256: string; mimeType: string; fileSize?: number; width?: number; height?: number; durationSeconds?: number;
      previews?: Preview[] }[];
    texts: { content: unknown }[];
    decisions: { answers: unknown[] }[];
  }[];
  /** 템플릿의 작업 이름 틀을 실행 변수로 채운 이름. 틀이 없거나 직접 요청이면 `null`. */
  name?: string | null;
  /** 템플릿으로 접수했으면 그 템플릿. `name` 은 지금의 템플릿 이름이고, 템플릿을 지웠으면 `null` 이다. */
  template?: { uuid: string; name: string | null } | null;
};
export type JobList = { items: Job[]; hasNext: boolean };
/** 결과 파일 하나. 작업 상세의 결과 파일과 같은 모양이다. */
export type GeneratedFile = Job["tasks"][number]["files"][number];
/** 대신 그릴 그림 하나. `size` 는 짧은 변(px)이고 `url` 은 파일 아래 크기 경로다. */
export type Preview = { size: number; url: string; previewUrl: string | null; width: number; height: number };
/**
 * 짧은 변이 [shortEdge] 이상인 미리보기 중 가장 작은 것. 없으면 `undefined` 라 원본으로 그린다.
 * 칸의 CSS 크기에 화면 밀도(보통 2)를 곱해 넘긴다 — 더 작은 것을 고르면 흐려진다.
 */
export function previewAtLeast(file: GeneratedFile, shortEdge: number): Preview | undefined {
  return (file.previews ?? []).filter(p => p.size >= shortEdge).sort((a, b) => a.size - b.size)[0];
}
/** 라이브러리가 가르는 종류. 서버의 `kind` 값과 같다. */
export type FileKind = "image" | "audio";
/** 라이브러리 항목 — 결과 파일과 그것을 만든 작업. `prompt` 는 이미지면 프롬프트, TTS 면 읽은 글이다. */
export type LibraryItem = {
  file: GeneratedFile;
  createdAt: string;
  job: { uuid: string; type: string; model: string; prompt: string | null };
};
export type LibraryList = { items: LibraryItem[]; hasNext: boolean };
export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}
/**
 * `workspace` 를 넘기지 않으면 계정 범위 요청이다.
 * 넘겼는데 비어 있으면 거절한다 — 헤더 없이 나가면 서버가 기본 서비스로 처리해, 고르지 않은 서비스의 데이터가 보인다.
 */
export async function request<T>(
  token: string,
  path: string,
  workspace?: string,
  options: RequestInit = {},
): Promise<T> {
  if (workspace === "") throw new Error("서비스를 고르기 전에는 이 요청을 보낼 수 없어요.");
  const send = (accessToken: string) => {
    const headers = new Headers(options.headers);
    headers.set("Authorization", `Bearer ${accessToken}`);
    if (workspace) headers.set("X-Workspace-Id", workspace);
    if (options.body) headers.set("Content-Type", "application/json");
    return fetch(path, { ...options, headers });
  };
  let response = await send(currentAccessToken(token));
  if (response.status === 401) {
    // 접근 토큰이 만료됐을 수 있다. 한 번 갱신해 새 토큰으로 다시 보낸다.
    const session = await refreshSession();
    if (session) response = await send(session.accessToken);
  }
  if (!response.ok) {
    // 갱신해도 401 이면 로그인이 끝난 것이다. 앱이 로그인 화면으로 돌아간다.
    if (response.status === 401)
      window.dispatchEvent(new Event("workbench:unauthorized"));
    let message = `요청에 실패했어요 (${response.status})`;
    try {
      const body = await response.json();
      message = body.detail || body.message || message;
    } catch {
      /* 응답 본문이 없을 수 있다. */
    }
    throw new ApiError(response.status, message);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}
/**
 * 서버가 받는 형식 표기로 맞춘다. 브라우저는 같은 파일을 `audio/x-m4a` · `audio/x-wav` 처럼 다른 이름으로 알려 주거나,
 * 운영체제에 따라 비워 두기도 한다. 서버는 정확한 표기만 받고 앞부분 바이트로 다시 확인하므로, 여기서는 이름만 맞춘다.
 */
const CONTENT_TYPE_ALIASES: Record<string, string> = {
  "audio/x-m4a": "audio/mp4",
  "audio/m4a": "audio/mp4",
  "audio/x-wav": "audio/wav",
  "audio/wave": "audio/wav",
  "audio/mp3": "audio/mpeg",
  "audio/x-flac": "audio/flac",
  "audio/x-aac": "audio/aac",
  "image/jpg": "image/jpeg",
};
const CONTENT_TYPE_BY_EXTENSION: Record<string, string> = {
  m4a: "audio/mp4", mp3: "audio/mpeg", wav: "audio/wav", ogg: "audio/ogg", flac: "audio/flac", aac: "audio/aac",
  png: "image/png", jpg: "image/jpeg", jpeg: "image/jpeg", webp: "image/webp",
};
export function contentTypeOf(file: File): string {
  const extension = file.name.split(".").pop()?.toLowerCase() ?? "";
  return CONTENT_TYPE_ALIASES[file.type] ?? (file.type || CONTENT_TYPE_BY_EXTENSION[extension] || "");
}

export async function upload(
  token: string,
  workspace: string,
  file: File,
): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    await file.arrayBuffer(),
  );
  const sha256 = Array.from(new Uint8Array(digest), (x) =>
    x.toString(16).padStart(2, "0"),
  ).join("");
  // 서버 · 보관소의 원문 오류 대신 사용자가 할 수 있는 일을 알려 준다. 원인은 상태 코드로 가른다.
  const issued = await request<{
    sha256: string;
    uploadRequired: boolean;
    url: string | null;
    headers: Record<string, string>;
  }>(token, "/api/uploads", workspace, {
    method: "POST",
    body: JSON.stringify({
      contentType: contentTypeOf(file),
      contentLength: file.size,
      sha256,
    }),
  }).catch((e: unknown) => {
    if (e instanceof ApiError && e.status === 501)
      throw new ApiError(501, "이 서버의 보관소는 아직 브라우저 업로드를 받지 않아요. 보관소 설정을 확인해 주세요.");
    if (e instanceof ApiError && e.status === 400)
      throw new ApiError(400, `이 파일은 올릴 수 없어요. 이미지(PNG · JPG · WEBP)나 오디오(WAV · MP3 · OGG · FLAC · M4A · AAC), 15MB 이하인지 확인해 주세요. (${e.message})`);
    throw e;
  });
  if (issued.uploadRequired) {
    if (!issued.url) throw new Error("업로드 주소를 받지 못했어요. 잠시 뒤 다시 시도해 주세요.");
    const headers = new Headers(issued.headers);
    headers.delete("Content-Length");
    // 보관소는 다른 출처라, 닿지 못하거나 CORS 가 막으면 fetch 가 상태 코드 없이 실패한다.
    const response = await fetch(issued.url, {
      method: "PUT",
      headers,
      body: file,
    }).catch(() => {
      throw new Error("보관소에 파일을 보내지 못했어요. 네트워크나 보관소 설정(CORS)을 확인해 주세요.");
    });
    if (!response.ok)
      throw new Error(`보관소가 파일을 받지 않았어요 (${response.status}). 잠시 뒤 다시 시도해 주세요.`);
  }
  return issued.sha256;
}
