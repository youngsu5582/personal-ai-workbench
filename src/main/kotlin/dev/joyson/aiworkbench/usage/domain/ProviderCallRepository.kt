package dev.joyson.aiworkbench.usage.domain

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** 구현은 Spring Data 가 만든다. */
interface ProviderCallRepository : Repository<ProviderCall, Long> {

    fun save(call: ProviderCall): ProviderCall

    fun findById(id: Long): ProviderCall?

    /**
     * 아직 비용 행이 없는 호출. 오래된 것부터.
     *
     * 봤지만 비용을 정하지 못한 호출은 여기 오지 않는다 — usd 가 null 인 비용 행이 이미 있다.
     * 그래서 미등록 모델의 호출이 쌓여도 매번 다시 집히지 않고, 새 호출을 가로막지 않는다.
     */
    @Query(
        """
        select c.id from ProviderCall c
        where not exists (select 1 from ProviderCallCost k where k.call = c)
        order by c.id asc
        """,
    )
    fun findUnpricedIds(page: Pageable): List<Long>

    /**
     * 기간 안의 지출을 모델별로 접는다. [from] 은 포함하고 [to] 는 포함하지 않는다.
     *
     * 세는 일을 DB 에 시킨다 — 행을 다 끌어와 메모리에서 접으면 `usageRaw` 까지 딸려 온다.
     * 집계에 쓰지도 않을 JSON 을 행마다 역직렬화할 이유가 없다.
     *
     * `count` 로만 세고 `sum(정수)` 를 쓰지 않는다. `count` 는 어떤 DB 에서도 bigint 를 돌려주지만
     * 정수 리터럴의 합은 타입이 방언마다 갈려, 프로젝션이 런타임에 어긋난다.
     *
     * 비용은 left join 한다. 비용 행이 아직 없는 호출도 [ModelUsageRow.calls] 에 들어가야 한다.
     * `count(k.usd)` 는 **null 이 아닌 행만** 센다 — 아직 안 본 호출도, 봤지만 모르는 호출도 빠진다.
     * 이 값이 [ModelUsageRow.calls] 보다 작으면 비용 합계가 전체를 말하지 않는다는 뜻이고,
     * 그 사실은 응답까지 그대로 올라가야 한다.
     *
     * 별칭 이름이 곧 [ModelUsageRow] 의 프로퍼티 이름이다.
     */
    @Query(
        """
        select c.provider as provider,
               c.model as model,
               count(c) as calls,
               count(case when c.succeeded = true then 1 else null end) as succeededCalls,
               count(k.usd) as costKnownCalls,
               sum(k.usd) as costUsd
        from ProviderCall c
        left join ProviderCallCost k on k.call = c
        where c.workspaceUuid = :workspace
          and c.calledAt >= :from
          and c.calledAt < :to
        group by c.provider, c.model
        order by c.model asc
        """,
    )
    fun summarizeByModel(
        @Param("workspace") workspace: UUID,
        @Param("from") from: Instant,
        @Param("to") to: Instant,
    ): List<ModelUsageRow>

    @Query(
        """
        select c.provider as provider,
               c.model as model,
               count(c) as calls,
               count(case when c.succeeded = true then 1 else null end) as succeededCalls,
               count(k.usd) as costKnownCalls,
               sum(k.usd) as costUsd
        from ProviderCall c
        left join ProviderCallCost k on k.call = c
        where c.ownerUserUuid = :owner
          and c.calledAt >= :from
          and c.calledAt < :to
        group by c.provider, c.model
        order by c.model asc
        """,
    )
    fun summarizeByUser(
        @Param("owner") owner: UUID,
        @Param("from") from: Instant,
        @Param("to") to: Instant,
    ): List<ModelUsageRow>

    /**
     * 기간 안의 지출을 [zone] 의 하루 단위로 접는다. [from] 은 포함하고 [to] 는 포함하지 않는다.
     *
     * 날짜를 DB 가 자른다. 시간 단위로 내보내 화면이 날짜로 다시 더하면 비용이 JS 부동소수를 거친다.
     *
     * native 인 이유는 `AT TIME ZONE` 이다 — HQL 에는 파라미터로 받은 시간대로 바꾸는 함수가 없다.
     * 그 밖에는 표준 SQL 만 쓴다.
     *
     * 날짜는 서브쿼리에서 한 번만 만든다. 같은 식을 `group by` 에 다시 쓰면 `:zone` 이
     * 두 개의 바인딩으로 나가 DB 가 select 의 식과 같은 것으로 보지 않는다.
     * WHERE 는 원래 컬럼만 써서 `(workspace_uuid, called_at)` 인덱스를 탄다.
     *
     * 호출이 없던 날은 행이 없다. 별칭은 따옴표로 대소문자를 지킨다 — 곧 [DailyUsageRow] 의 프로퍼티 이름이다.
     */
    @Query(
        """
        select t.day as "day",
               count(*) as "calls",
               count(case when t.succeeded then 1 end) as "succeededCalls",
               count(t.usd) as "costKnownCalls",
               sum(t.usd) as "costUsd"
        from (
            select cast(c.called_at at time zone :zone as date) as day,
                   c.succeeded as succeeded,
                   k.usd as usd
            from provider_calls c
            left join provider_call_costs k on k.provider_call_id = c.id
            where c.workspace_uuid = :workspace
              and c.called_at >= :from
              and c.called_at < :to
        ) t
        group by t.day
        order by t.day
        """,
        nativeQuery = true,
    )
    fun summarizeDailyByWorkspace(
        @Param("workspace") workspace: UUID,
        @Param("from") from: Instant,
        @Param("to") to: Instant,
        @Param("zone") zone: String,
    ): List<DailyUsageRow>

    /** [summarizeDailyByWorkspace] 를 서비스가 아니라 사용자 범위로. */
    @Query(
        """
        select t.day as "day",
               count(*) as "calls",
               count(case when t.succeeded then 1 end) as "succeededCalls",
               count(t.usd) as "costKnownCalls",
               sum(t.usd) as "costUsd"
        from (
            select cast(c.called_at at time zone :zone as date) as day,
                   c.succeeded as succeeded,
                   k.usd as usd
            from provider_calls c
            left join provider_call_costs k on k.provider_call_id = c.id
            where c.owner_user_uuid = :owner
              and c.called_at >= :from
              and c.called_at < :to
        ) t
        group by t.day
        order by t.day
        """,
        nativeQuery = true,
    )
    fun summarizeDailyByUser(
        @Param("owner") owner: UUID,
        @Param("from") from: Instant,
        @Param("to") to: Instant,
        @Param("zone") zone: String,
    ): List<DailyUsageRow>
}

/** [ProviderCallRepository.summarizeDailyByWorkspace] 의 한 줄. */
interface DailyUsageRow {
    /** 요청한 시간대의 날짜. */
    val day: LocalDate
    val calls: Long
    val succeededCalls: Long

    /** 비용을 아는 호출 수. [calls] 보다 작으면 [costUsd] 는 전체가 아니다. */
    val costKnownCalls: Long

    /** 아는 것만 더한 값. 하나도 모르면 null 이다. */
    val costUsd: BigDecimal?
}

/** [ProviderCallRepository.summarizeByModel] 의 한 줄. */
interface ModelUsageRow {
    val provider: String
    val model: String
    val calls: Long
    val succeededCalls: Long

    /** 비용을 아는 호출 수. [calls] 보다 작으면 [costUsd] 는 전체가 아니다. */
    val costKnownCalls: Long

    /** 아는 것만 더한 값. 하나도 모르면 null 이다. */
    val costUsd: BigDecimal?
}
