package dev.joyson.aiworkbench.generation.api

import dev.joyson.aiworkbench.generation.application.GenerationCommand
import dev.joyson.aiworkbench.generation.application.GenerationJobService
import dev.joyson.aiworkbench.generation.domain.GenerationJob
import dev.joyson.aiworkbench.generation.domain.JobFilter
import dev.joyson.aiworkbench.generation.domain.option.DecisionOption
import dev.joyson.aiworkbench.generation.domain.option.GenerationOption
import dev.joyson.aiworkbench.ownership.WorkspaceContext
import jakarta.validation.Valid
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.NotBlank
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import org.springframework.http.HttpStatus
import java.util.*

/** 검색어 길이의 상한. 작업 이름이 100자 남짓이라 그보다 긴 검색어는 맞을 수 없다. */
private const val MAX_QUERY_LENGTH = 100

@RestController
@RequestMapping("/api/jobs")
class GenerationJobController(
    private val generationJobService: GenerationJobService,
) {

    /**
     * 현재 서비스의 작업을 최신순으로 조회한다.
     *
     * [q] 는 작업 이름과 템플릿 이름에서 찾고(앞뒤 공백을 자르고 비면 주지 않은 것과 같다), [template] 은 그 템플릿에서 온 작업만 남긴다.
     */
    @GetMapping
    fun list(
        scope: WorkspaceContext,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) template: UUID?,
    ): GenerationJobListResponse {
        if (page < 0 || size !in 1..50 || page.toLong() * size > Int.MAX_VALUE) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "유효하지 않은 페이지 요청입니다.")
        }
        val query = q?.trim()?.takeIf { it.isNotEmpty() }
        if (query != null && query.length > MAX_QUERY_LENGTH) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어는 ${MAX_QUERY_LENGTH}자까지입니다.")
        }
        val result = generationJobService.listOwned(scope.workspaceUuid, page, size, JobFilter(query, template))
        return GenerationJobListResponse(result.items.map { it.toResponse() }, result.hasNext)
    }

    @PostMapping
    fun generate(scope: WorkspaceContext, @Valid @RequestBody request: GenerationRequest): ResponseEntity<GenerationResponse> {
        val job = generationJobService.submit(scope.owner.uuid, scope.workspaceUuid, request.toCommand())
        // 접수 확인이므로, 202 반환
        return ResponseEntity.accepted().body(GenerationResponse(job.uuid))
    }

    /**
     * 진행 상황을 묻는다. 클라이언트는 `status` 가 CLOSED 가 될 때까지 다시 묻는다.
     *
     * 남의 Job 도 404 다 — 403 은 "그 uuid 는 존재한다" 를 알려준다.
     */
    @GetMapping("/{uuid}")
    fun find(scope: WorkspaceContext, @PathVariable uuid: UUID): ResponseEntity<GenerationJobDetailResponse> =
        generationJobService.findOwned(uuid, scope.workspaceUuid)
            ?.let { ResponseEntity.ok(it.toResponse()) }
            ?: ResponseEntity.notFound().build()
}

/**
 * 생성 요청 본문.
 *
 * 제약을 여기 두는 이유는 응답 코드 때문이다.
 * 요청 바인딩 단계에서 걸리면 400 이지만, 서비스까지 들어가서 터지면 500 이 된다.
 * 도메인([GenerationJob])에도 같은 불변식이 있는데 그쪽은 최후 방어다 —
 * 거기서 터지면 요청이 아니라 우리 코드의 버그라는 뜻이다.
 *
 * 상한 4 는 `GenerationJob.MAX_TASK_COUNT` 와 같아야 한다.
 * 애노테이션 인자는 컴파일 타임 상수여야 해서 참조할 수 없고, 테스트가 대신 지킨다.
 */
data class GenerationRequest(
    @field:NotNull
    val option: GenerationOption?,
    @field:NotBlank
    val model: String?,
    @field:Min(1)
    @field:Max(4)
    val taskCount: Int,
) {
    /** 판정 호출 한 번이 질문을 모두 답한다. Task 를 늘리면 같은 호출을 그만큼 다시 낸다. 도메인에도 같은 불변식이 있다. */
    @get:AssertTrue(message = "판정은 taskCount 가 1이어야 한다")
    val isSingleTaskForDecision: Boolean get() = option !is DecisionOption || taskCount == 1

    fun toCommand(): GenerationCommand {
        return GenerationCommand(
            option = requireNotNull(option),
            model = requireNotNull(model),
            taskCount = taskCount,
        )
    }
}

data class GenerationResponse(
    val uuid: UUID
)
