package dev.joyson.aiworkbench.generation.application

import dev.joyson.aiworkbench.generation.domain.FileMetadata
import dev.joyson.aiworkbench.generation.domain.GeneratedFile
import dev.joyson.aiworkbench.generation.domain.DecisionAnswer
import dev.joyson.aiworkbench.generation.domain.GeneratedDecision
import dev.joyson.aiworkbench.generation.domain.GeneratedText
import dev.joyson.aiworkbench.generation.domain.downloadFileNameOf
import dev.joyson.aiworkbench.generation.domain.previewFileNameOf
import dev.joyson.aiworkbench.generation.domain.GenerationJob
import dev.joyson.aiworkbench.generation.domain.GenerationJobProgress
import dev.joyson.aiworkbench.generation.domain.GenerationJobTask
import dev.joyson.aiworkbench.generation.domain.JobLifecycle
import dev.joyson.aiworkbench.generation.domain.TaskStatus
import dev.joyson.aiworkbench.generation.domain.option.FileSource
import dev.joyson.aiworkbench.generation.domain.option.GenerationOption
import dev.joyson.aiworkbench.storage.PresignedUrlIssuer
import java.time.Instant
import java.util.*

data class JobListView(val items: List<GenerationJobView>, val hasNext: Boolean)

data class GenerationJobView(
    val uuid: UUID,
    val status: JobLifecycle,
    val model: String,
    val option: GenerationOption,
    val createdAt: Instant,
    val taskCount: Int,
    val progress: GenerationJobProgress,
    /**
     * 결과물을 **자리째** 보여준다.
     *
     * 파일만 평평하게 담으면 실패한 자리가 목록에서 사라져, 4장 중 어느 것이 실패했는지
     * 받는 쪽이 알 수 없다. 집계([progress])는 "끝났나" 를, 이 목록은 "무엇이 나왔나" 를 답한다.
     */
    val tasks: List<GenerationJobTaskView>,
    /** 요청이 참조한 파일. [option] 에 적힌 순서 그대로고, 참조가 없는 종류면 빈 목록이다. */
    val inputs: List<InputFileView> = emptyList(),
    /** 템플릿의 작업 이름 틀을 채운 이름. 틀이 없거나 직접 요청이면 `null`. */
    val name: String? = null,
    /** 템플릿으로 접수했으면 그 템플릿. 직접 요청이면 `null`. */
    val template: TemplateRefView? = null,
)

/** 작업이 온 템플릿. [name] 은 지금의 템플릿 이름이고, 템플릿을 지웠으면 `null` 이다. */
data class TemplateRefView(val uuid: UUID, val name: String?)

/**
 * 요청이 참조한 파일 하나. 참조([source])는 저장된 그대로고, 그릴 주소만 조회할 때 붙인다.
 *
 * 주소를 요청에 저장하지 않는 이유: 서명 주소는 곧 만료되고 그 자체가 읽기 권한이다.
 * 보관소 키는 그 파일을 가진 모듈의 사정이라, 저장하면 키 규칙이 바뀔 때 고칠 수 없는 사본이 남는다.
 */
data class InputFileView(
    val source: FileSource,
    /** 바로 그릴 주소. 서명할 수 없거나 찾지 못하면 `null`. 수명이 짧다. */
    val previewUrl: String?,
    /** 파일의 형식. 이미지로 그릴지 오디오로 그릴지 가른다. 찾지 못한 참조는 `null`. */
    val mimeType: String? = null,
)

/**
 * 결과물은 종류마다 자기 목록에 온다. 이미지 Task 는 [files] 만, 글 Task 는 [texts] 만, 판정 Task 는 [decisions] 만 차고
 * 나머지는 빈 목록이다 —
 * null 이 아니라 빈 목록이어서 "해당 없음" 과 "아직 없음" 을 받는 쪽이 가를 필요가 없다.
 */
data class GenerationJobTaskView(
    val sequence: Int,
    val status: TaskStatus,
    val failureReason: String?,
    val files: List<GeneratedFileView>,
    val texts: List<GeneratedTextView> = emptyList(),
    val decisions: List<GeneratedDecisionView> = emptyList(),
    val startedAt: Instant? = null,
    val finishedAt: Instant? = null,
)

/** 판정 한 번의 답들. 답은 [DecisionAnswer.name] 으로 질문을 가리킨다. */
data class GeneratedDecisionView(
    val answers: List<DecisionAnswer>,
)

/**
 * 글 한 편. 모델이 낸 원문 그대로다.
 *
 * 구조화된 답을 여기서 객체로 읽지 않는다. 읽는 것은 내보내는 모양의 일이라 web 계층이 한다.
 */
data class GeneratedTextView(
    val content: String,
)

/**
 * 파일 하나.
 *
 * 목록에 순서를 뜻하는 값이 없다. 같은 Task 가 낸 파일들은 **줄 세울 것이 아니라 이름 붙일 것**이고,
 * 지금은 한 장뿐이다. 변형(썸네일 등)이 생기면 번호가 아니라 종류로 구분한다.
 */
data class GeneratedFileView(
    val sha256: String,
    val metadata: FileMetadata,
    /**
     * 보관소에서 **바로** 받아갈 수 있는 주소. 서명할 수 없는 보관소면 `null`.
     *
     * 우리 경로(`/api/files/{sha256}`)는 web 계층이 만들지만 이 값은 여기서 만든다.
     * **우리 라우팅이 아니라 보관소가 정한 주소**이기 때문이다 — web 은 저 호스트를 알지 못하고,
     * 만들려면 보관소 키가 필요한데 그건 이 계층의 사실이다.
     *
     * 수명이 짧다. 받는 쪽은 이것으로 **그리고**, 오래 살아야 하는 링크(저장·북마크)에는
     * web 이 만드는 우리 경로를 쓴다.
     */
    val previewUrl: String?,
    /** [previewUrl] 과 같은 파일을 **저장하게** 하는 주소. 서명할 수 없는 보관소면 `null`. 수명도 같다. */
    val downloadUrl: String?,
    /** 대신 그릴 그림들. 크기 순이다. 없으면 빈 목록이고, 받는 쪽은 원본으로 그린다. */
    val previews: List<PreviewView> = emptyList(),
)

/** 대신 그릴 그림 하나. [previewUrl] 은 원본의 것과 같은 규칙으로 서명한다 — 서명할 수 없으면 `null`. */
data class PreviewView(
    /** 짧은 변(px). */
    val size: Int,
    val width: Int,
    val height: Int,
    val previewUrl: String?,
)

data class OwnedFileListView(val items: List<OwnedFileView>, val hasNext: Boolean)

/** 라이브러리 항목 하나. 결과 파일과, 그 파일을 만든 작업을 알아볼 만큼의 정보. */
data class OwnedFileView(
    val file: GeneratedFileView,
    val createdAt: Instant,
    val job: FileJobView,
)

/** 결과 파일 옆에 보일 작업 정보. 항목마다 작업 상세를 다시 묻지 않게 요청 내용을 함께 싣는다. */
data class FileJobView(
    val uuid: UUID,
    val model: String,
    val option: GenerationOption,
)

/**
 * Entity → 공개 View 매핑.
 *
 * 리포지토리에 의존하지 않는 **순수 함수**다. 그래서 읽기·쓰기 어느 쪽에서 써도
 * 숨은 쿼리가 따라붙지 않고, 스프링 없이 테스트할 수 있다.
 * 매핑 함수가 조회를 하기 시작하면 호출자가 비용을 볼 수 없게 된다.
 *
 * [presignedUrlIssuer] 를 **인자로** 받는 것도 같은 이유다. 서명은 로컬 계산이라 쿼리가 아니지만,
 * 숨겨 두면 이 함수가 무엇에 의존하는지 호출부에서 안 보인다. 없으면 `null` 을 넘긴다.
 */
internal fun GeneratedFile.toView(presignedUrlIssuer: PresignedUrlIssuer?): GeneratedFileView =
    GeneratedFileView(
        sha256 = sha256,
        metadata = metadata,
        previewUrl = presignedUrlIssuer
            ?.issue(storageKey, downloadFileNameOf(sha256, metadata.mimeType))
            ?.toString(),
        downloadUrl = presignedUrlIssuer
            ?.issueDownload(storageKey, downloadFileNameOf(sha256, metadata.mimeType))
            ?.toString(),
        previews = previews?.bySize.orEmpty().toSortedMap().map { (size, preview) ->
            PreviewView(
                size = size,
                width = preview.width,
                height = preview.height,
                previewUrl = presignedUrlIssuer?.issue(preview.storageKey, previewFileNameOf(sha256, size, preview.mimeType))?.toString(),
            )
        },
    )

internal fun GeneratedText.toView(): GeneratedTextView = GeneratedTextView(content = content)

internal fun GeneratedDecision.toView(): GeneratedDecisionView = GeneratedDecisionView(answers = answers)

internal fun GenerationJobTask.toView(
    files: List<GeneratedFile>,
    presignedUrlIssuer: PresignedUrlIssuer?,
    texts: List<GeneratedText> = emptyList(),
    decisions: List<GeneratedDecision> = emptyList(),
): GenerationJobTaskView =
    GenerationJobTaskView(
        sequence = sequence,
        status = status,
        failureReason = failureReason,
        files = files.map { it.toView(presignedUrlIssuer) },
        texts = texts.map { it.toView() },
        decisions = decisions.map { it.toView() },
        startedAt = startedAt,
        finishedAt = finishedAt,
    )

internal fun GenerationJob.toView(
    progress: GenerationJobProgress,
    tasks: List<GenerationJobTaskView> = emptyList(),
    inputs: List<InputFileView> = emptyList(),
    templateName: String? = null,
): GenerationJobView = GenerationJobView(
    uuid = uuid,
    status = status,
    model = model,
    option = option,
    createdAt = createdAt,
    taskCount = taskCount,
    progress = progress,
    tasks = tasks,
    inputs = inputs,
    name = name,
    template = templateUuid?.let { TemplateRefView(it, templateName) },
)
