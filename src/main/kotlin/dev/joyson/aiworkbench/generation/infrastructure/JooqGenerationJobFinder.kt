package dev.joyson.aiworkbench.generation.infrastructure

import dev.joyson.aiworkbench.generation.domain.GenerationJobFinder
import dev.joyson.aiworkbench.generation.domain.JobFilter
import dev.joyson.jooq.tables.references.GENERATION_JOBS
import dev.joyson.jooq.tables.references.GENERATION_TEMPLATES
import org.jooq.Condition
import org.jooq.DSLContext
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Slice
import org.springframework.data.domain.SliceImpl
import org.springframework.stereotype.Repository
import java.util.UUID

/** [GenerationJobFinder] 의 구현. 조건을 있는 것만 이어 붙인다. */
@Repository
class JooqGenerationJobFinder(
    private val dsl: DSLContext,
) : GenerationJobFinder {

    /** 다음 쪽이 있는지는 한 건 더 읽어서 안다. 개수를 세는 쿼리를 따로 두지 않는다. */
    override fun findAllOwned(workspaceUuid: UUID, filter: JobFilter, pageable: Pageable): Slice<Long> {
        val ids = dsl.select(GENERATION_JOBS.ID)
            .from(GENERATION_JOBS)
            // 템플릿을 지웠으면 이어지는 행이 없다. 작업은 그대로 남고 작업 이름으로만 찾힌다.
            .leftJoin(GENERATION_TEMPLATES).on(GENERATION_TEMPLATES.UUID.eq(GENERATION_JOBS.TEMPLATE_UUID))
            .where(conditionOf(workspaceUuid, filter))
            .orderBy(GENERATION_JOBS.ID.desc())
            .limit(pageable.pageSize + 1)
            .offset(pageable.offset)
            .fetch { it.value1()!! }
        return SliceImpl(ids.take(pageable.pageSize), pageable, ids.size > pageable.pageSize)
    }

    private fun conditionOf(workspaceUuid: UUID, filter: JobFilter): Condition {
        var condition = GENERATION_JOBS.WORKSPACE_UUID.eq(workspaceUuid)
        filter.templateUuid?.let { condition = condition.and(GENERATION_JOBS.TEMPLATE_UUID.eq(it)) }
        filter.query?.let { query ->
            val pattern = "%${escapeLike(query)}%"
            condition = condition.and(
                GENERATION_JOBS.NAME.likeIgnoreCase(pattern, ESCAPE)
                    .or(GENERATION_TEMPLATES.NAME.likeIgnoreCase(pattern, ESCAPE)),
            )
        }
        return condition
    }

    /** 사용자가 친 `%` · `_` 는 글자다. 와일드카드로 두면 `_` 하나가 모든 이름에 걸린다. */
    private fun escapeLike(text: String): String =
        text.replace("$ESCAPE", "$ESCAPE$ESCAPE").replace("%", "$ESCAPE%").replace("_", "${ESCAPE}_")

    private companion object {
        const val ESCAPE = '!'
    }
}
