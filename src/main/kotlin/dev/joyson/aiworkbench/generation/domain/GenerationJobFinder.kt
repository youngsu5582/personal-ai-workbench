package dev.joyson.aiworkbench.generation.domain

import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Slice
import java.util.UUID

/**
 * 작업 목록을 거르는 조건. 둘 다 `null` 이면 서비스의 모든 작업이다.
 *
 * [query] 는 작업 이름과 지금의 템플릿 이름에서 대소문자 없이 부분 일치로 찾는다. 프롬프트 원문은 보지 않는다 —
 * 글 본문이 통째로 들어 있어, 언급만 한 다른 글의 작업까지 걸린다.
 */
data class JobFilter(
    val query: String? = null,
    val templateUuid: UUID? = null,
)

/**
 * 작업을 **서비스 범위 안에서** 걸러 찾는다. 구현은 infrastructure 의 `JooqGenerationJobFinder` 다.
 *
 * 조건이 저마다 있을 수도 없을 수도 있고 템플릿 이름을 보려면 템플릿 테이블을 잇는다.
 * 메서드 이름으로 만드는 파생 쿼리는 조합마다 메서드가 하나씩 늘어 손으로 짠다.
 */
interface GenerationJobFinder {

    /** 최신 접수순으로 나누어 찾는다. 고른 순서만 정하고, 엔티티는 부르는 쪽이 식별자로 읽는다. */
    fun findAllOwned(workspaceUuid: UUID, filter: JobFilter, pageable: Pageable): Slice<Long>
}
