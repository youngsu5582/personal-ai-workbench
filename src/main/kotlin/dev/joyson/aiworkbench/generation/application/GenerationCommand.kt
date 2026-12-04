package dev.joyson.aiworkbench.generation.application

import dev.joyson.aiworkbench.generation.domain.option.GenerationOption
import java.util.UUID

/**
 * 생성 요청의 입력. api 계층이 HTTP 요청을 이것으로 바꿔 넘긴다.
 */
class GenerationCommand(
    val option: GenerationOption,
    /** 무엇으로 만들 것인가. 접수 시점에 다룰 수 있는 모델인지 확인된 값이다. */
    val model: String,
    val taskCount: Int,
    /** 템플릿으로 접수할 때만 있다. 직접 요청은 `null` 이다. */
    val origin: TemplateOrigin? = null,
)

/** 작업이 어느 템플릿에서 왔고 무슨 이름을 받았는지. 이름은 템플릿의 작업 이름 틀을 실행 변수로 채운 것이고, 틀이 없으면 `null` 이다. */
data class TemplateOrigin(
    val templateUuid: UUID,
    val jobName: String?,
)
