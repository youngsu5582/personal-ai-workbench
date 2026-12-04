export type JobType = "text-generate" | "image-generate" | "decision" | "audio-generate";
export type FileSource = { type: "uploaded" | "generated"; sha256: string };
export type ImageSize =
  | { type: "ratio"; ratio: string; resolution: string }
  | { type: "pixels"; width: number; height: number };
export type TemplateOption = {
  type: JobType;
  instructions?: string;
  prompt?: string;
  size?: ImageSize;
  quality?: string;
  sources?: FileSource[];
  /** 글: 고정 첨부. 실행 때 받는 파일은 이 뒤에 붙는다. */
  attachments?: FileSource[];
  questions?: unknown[];
  /** TTS: 음성으로 바꿀 글 · 목소리 · 말투. 글과 말투에 변수를 둘 수 있다. */
  text?: string;
  voice?: string;
  style?: string;
};
export type Template = {
  uuid: string;
  serviceUuid: string;
  name: string;
  type: JobType;
  option: TemplateOption;
  variables: string[];
  /** 실행할 때 받을 파일 수. 이미지 생성 · 판정은 이미지, 글은 첨부(이미지 · 오디오)다. */
  inputFileCount: number;
  /** 실행 요청이 모델을 주지 않을 때 쓰는 모델. */
  model: string | null;
  /** 작업 이름의 틀. 실행할 때 채운 이름이 작업 내역의 제목이 된다. */
  jobName?: string | null;
  createdAt: string;
};

export const TYPE_LABEL: Record<JobType, string> = { "text-generate": "글", "image-generate": "이미지", decision: "판정", "audio-generate": "음성" };
/** 디자인 방향의 유형별 보조 색. 텍스트는 인디고, 이미지는 코랄, 판정은 보라, 음성은 청록이다. 값은 `Badge` 의 tone 이름이다. */
export const TYPE_TONE = { "text-generate": "text", "image-generate": "image", decision: "decision", "audio-generate": "audio" } as const satisfies Record<JobType, string>;
/** 유형 아이콘 칸의 배경 · 글자색. */
export const TYPE_TILE: Record<JobType, string> = {
  "text-generate": "bg-tone-text-soft text-tone-text",
  "image-generate": "bg-tone-image-soft text-tone-image",
  decision: "bg-tone-decision-soft text-tone-decision",
  "audio-generate": "bg-tone-audio-soft text-tone-audio",
};

export const RATIOS = ["1:1", "4:3", "3:4", "3:2", "2:3", "16:9", "9:16"];
export const RESOLUTIONS = ["1k", "2k", "4k"];
export const QUALITIES: [string, string][] = [
  ["auto", "자동"], ["low", "낮음"], ["medium", "보통"], ["high", "높음"], ["xhigh", "매우 높음"], ["max", "최고"],
];
/** 서버의 `ImageOption.MAX_SOURCES` 와 같아야 한다. 고정 참조와 실행 입력을 합친 수다. */
export const MAX_IMAGES = 1;
/** 서버의 `TextGenerateOption.MAX_ATTACHMENTS` 와 같아야 한다. 고정 첨부와 실행 입력을 합친 수다. */
export const MAX_ATTACHMENTS = 1;
/** 글 템플릿이 실행 때 받는 파일. 작업실의 첨부와 같은 목록이고, 실제로 받는지는 모델이 정한다. */
export const ATTACHMENT_ACCEPT = "image/png,image/jpeg,image/webp,audio/wav,audio/mpeg,audio/ogg,audio/flac,audio/mp4,audio/aac,.m4a,.mp3,.wav,.ogg,.flac,.aac";

/** 서버와 같은 규칙이다. 이름은 영문자 또는 밑줄로 시작하고 영문자·숫자·밑줄만 쓴다. */
const VARIABLE = /\{\{([a-zA-Z_][a-zA-Z0-9_]*)}}/g;
export const isVariableName = (name: string) => /^[a-zA-Z_][a-zA-Z0-9_]*$/.test(name);

/**
 * 입력한 변수 값. 비어 있으면 빈 문자열이다.
 * 변수 이름이 `__proto__` · `constructor` 일 수 있어, 객체가 물려받은 속성은 읽지 않고 직접 넣은 값만 본다.
 */
export const valueOf = (values: Record<string, string>, key: string) => Object.hasOwn(values, key) ? values[key] : "";

export type Segment = { text: string; variable?: string };
/** 글을 일반 글과 `{{변수}}` 조각으로 나눈다. 강조 표시와 미리보기가 같은 규칙을 쓴다. */
export function segments(text: string): Segment[] {
  const parts: Segment[] = [];
  let last = 0;
  for (const match of text.matchAll(VARIABLE)) {
    const start = match.index ?? 0;
    if (start > last) parts.push({ text: text.slice(last, start) });
    parts.push({ text: match[0], variable: match[1] });
    last = start + match[0].length;
  }
  if (last < text.length) parts.push({ text: text.slice(last) });
  return parts;
}

/** 처음 나온 순서의 변수 이름. 서버 응답의 `variables` 와 같은 순서다(지시문 → 프롬프트). */
export const variableNames = (...texts: (string | undefined)[]) =>
  [...new Set(texts.flatMap(text => Array.from((text ?? "").matchAll(VARIABLE), match => match[1])))];

export const sizeLabel = (size?: ImageSize) =>
  !size ? "" : size.type === "ratio" ? `${size.ratio} · ${size.resolution}` : `${size.width}×${size.height}px`;
export const qualityLabel = (quality?: string) => QUALITIES.find(([value]) => value === quality)?.[1] ?? "자동";
export const summary = (t: Template) => t.option.instructions ?? t.option.prompt ?? t.option.text ?? `판정 질문 ${t.option.questions?.length ?? 0}개`;
