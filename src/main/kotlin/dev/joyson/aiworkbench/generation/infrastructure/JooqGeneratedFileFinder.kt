package dev.joyson.aiworkbench.generation.infrastructure

import dev.joyson.jooq.tables.references.GENERATED_FILES
import dev.joyson.jooq.tables.references.GENERATION_JOBS
import dev.joyson.jooq.tables.references.GENERATION_JOB_TASKS
import dev.joyson.aiworkbench.generation.domain.FileKind
import dev.joyson.aiworkbench.generation.domain.FileLocation
import dev.joyson.aiworkbench.generation.domain.GeneratedFileFinder
import dev.joyson.aiworkbench.generation.domain.OwnedFileRef
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.impl.DSL
import org.jooq.impl.SQLDataType
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Slice
import org.springframework.data.domain.SliceImpl
import org.springframework.stereotype.Repository
import java.util.UUID

/**
 * [GeneratedFileFinder] 의 구현.
 *
 * JPA 리포지토리가 아니라 jOOQ 인 이유가 둘 있다.
 *
 * 하나는 `generated_files` 에 job 도 owner 도 없고 `task_id` 뿐이라, 소유자까지 가려면
 * 두 단계를 타고 올라가야 한다는 것이다. 모듈 안에서도 Aggregate 를 ID 로 참조하기로 했으므로
 * 연관관계가 없고, 그러면 메서드 이름으로 만드는 파생 쿼리가 닿지 못한다.
 *
 * 다른 하나는 `mimeType` 이 JSON 컬럼 안에 있다는 것이다. 엔티티로 읽으면 metadata 를 통째로
 * 역직렬화해야 하는데, 필요한 건 문자열 하나다. 여기서는 DB 가 꺼내 준다.
 */
@Repository
class JooqGeneratedFileFinder(
    private val dsl: DSLContext,
) : GeneratedFileFinder {

    /**
     * JSON 컬럼에서 형식만 꺼낸다.
     *
     * 생성된 코드는 이 컬럼을 `JSON` 으로 안다 — 스키마를 마이그레이션 SQL 에서 읽을 때
     * jOOQ 가 H2 로 해석하며 `jsonb` 를 `json` 으로 접기 때문이다. 그래서 타입 있는 헬퍼 대신
     * 식을 직접 적는다. `->>` 는 PostgreSQL 문법이고, 이 프로젝트는 PostgreSQL 만 쓴다.
     */
    private val mimeType: Field<String> =
        DSL.field("{0} ->> 'mimeType'", SQLDataType.VARCHAR, GENERATED_FILES.METADATA)

    override fun findOwned(sha256: String, workspaceUuid: UUID): FileLocation? =
        dsl.select(GENERATED_FILES.STORAGE_KEY, mimeType)
            .from(GENERATED_FILES)
            .join(GENERATION_JOB_TASKS).on(GENERATION_JOB_TASKS.ID.eq(GENERATED_FILES.TASK_ID))
            .join(GENERATION_JOBS).on(GENERATION_JOBS.ID.eq(GENERATION_JOB_TASKS.JOB_ID))
            .where(GENERATED_FILES.SHA256.eq(sha256))
            .and(GENERATION_JOBS.WORKSPACE_UUID.eq(workspaceUuid))
            // 같은 내용의 여러 생성 이력 중 하나만 필요하다. 인가는 모든 후보에 먼저 적용된다.
            .orderBy(GENERATED_FILES.ID)
            .limit(1)
            .fetchOne()
            ?.let { (storageKey, mimeType) ->
                FileLocation(storageKey = storageKey!!, mimeType = mimeType!!)
            }

    override fun findOwned(sha256s: Collection<String>, workspaceUuid: UUID): Map<String, FileLocation> {
        if (sha256s.isEmpty()) return emptyMap()
        return dsl.select(GENERATED_FILES.SHA256, GENERATED_FILES.STORAGE_KEY, mimeType)
            .from(GENERATED_FILES)
            .join(GENERATION_JOB_TASKS).on(GENERATION_JOB_TASKS.ID.eq(GENERATED_FILES.TASK_ID))
            .join(GENERATION_JOBS).on(GENERATION_JOBS.ID.eq(GENERATION_JOB_TASKS.JOB_ID))
            .where(GENERATED_FILES.SHA256.`in`(sha256s))
            .and(GENERATION_JOBS.WORKSPACE_UUID.eq(workspaceUuid))
            .orderBy(GENERATED_FILES.ID)
            .fetch()
            // 한 장 조회와 같은 행을 고른다 — 먼저 만들어진 것.
            .distinctBy { it.value1() }
            .associate { (sha256, storageKey, mimeType) ->
                sha256!! to FileLocation(storageKey = storageKey!!, mimeType = mimeType!!)
            }
    }

    /** `previews` 의 크기 칸에서 값 하나를 꺼낸다. 크기는 정수라 SQL 에 그대로 적는다. */
    private fun previewField(size: Int, name: String): Field<String> =
        DSL.field("{0} -> {1} ->> {2}", SQLDataType.VARCHAR, GENERATED_FILES.PREVIEWS, DSL.inline(size.toString()), DSL.inline(name))

    /** 같은 내용의 생성 이력 중 그 크기가 있는 것을 고른다. 칸이 생기기 전의 행 · 그 크기를 만들기 전의 행은 없다. */
    override fun findOwnedPreview(sha256: String, size: Int, workspaceUuid: UUID): FileLocation? {
        val storageKey = previewField(size, "storageKey")
        return dsl.select(storageKey, previewField(size, "mimeType"))
            .from(GENERATED_FILES)
            .join(GENERATION_JOB_TASKS).on(GENERATION_JOB_TASKS.ID.eq(GENERATED_FILES.TASK_ID))
            .join(GENERATION_JOBS).on(GENERATION_JOBS.ID.eq(GENERATION_JOB_TASKS.JOB_ID))
            .where(GENERATED_FILES.SHA256.eq(sha256))
            .and(GENERATION_JOBS.WORKSPACE_UUID.eq(workspaceUuid))
            .and(storageKey.isNotNull)
            .orderBy(GENERATED_FILES.ID)
            .limit(1)
            .fetchOne()
            ?.let { (key, mimeType) -> FileLocation(storageKey = key!!, mimeType = mimeType!!) }
    }

    /** 다음 쪽이 있는지는 한 건 더 읽어서 안다. 개수를 세는 쿼리를 따로 두지 않는다. */
    override fun findAllOwned(workspaceUuid: UUID, kind: FileKind, pageable: Pageable): Slice<OwnedFileRef> {
        val rows = dsl.select(GENERATED_FILES.ID, GENERATION_JOBS.ID)
            .from(GENERATED_FILES)
            .join(GENERATION_JOB_TASKS).on(GENERATION_JOB_TASKS.ID.eq(GENERATED_FILES.TASK_ID))
            .join(GENERATION_JOBS).on(GENERATION_JOBS.ID.eq(GENERATION_JOB_TASKS.JOB_ID))
            .where(GENERATION_JOBS.WORKSPACE_UUID.eq(workspaceUuid))
            .and(mimeType.startsWith(kind.mimeTypePrefix))
            .orderBy(GENERATED_FILES.ID.desc())
            .limit(pageable.pageSize + 1)
            .offset(pageable.offset)
            .fetch { (fileId, jobId) -> OwnedFileRef(fileId = fileId!!, jobId = jobId!!) }
        return SliceImpl(rows.take(pageable.pageSize), pageable, rows.size > pageable.pageSize)
    }
}
