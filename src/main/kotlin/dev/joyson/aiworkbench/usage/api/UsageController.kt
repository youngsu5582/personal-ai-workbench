package dev.joyson.aiworkbench.usage.api

import dev.joyson.aiworkbench.ownership.WorkspaceContext
import dev.joyson.aiworkbench.ownership.OwnerContext
import com.fasterxml.jackson.annotation.JsonValue
import dev.joyson.aiworkbench.usage.application.DailyUsageView
import dev.joyson.aiworkbench.usage.application.UsageService
import dev.joyson.aiworkbench.usage.application.UsageSummaryView
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * 내 지출.
 *
 * usage 모듈이 자기 API 를 직접 낸다. generation 을 거치면 생성 흐름이 자기 관심사도 아닌
 * 조회를 들고 있게 되고, 그러려고 usage 가 View 타입을 공개해야 한다.
 *
 * 서비스 합계와 사용자 전체 합계 모두 인증된 범위에서만 조회한다.
 */
@RestController
class UsageController(
    private val usageService: UsageService,
) {

    /**
     * 기본 구간은 **이번 달**이다. "이번 달 얼마 썼나" 가 이 화면의 주된 질문이라
     * 파라미터 없이 부르는 것이 그 질문이어야 한다.
     */
    @GetMapping("/api/usage")
    fun summary(
        scope: WorkspaceContext,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
        from: Instant?,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
        to: Instant?,
    ): ResponseEntity<UsageSummaryResponse> {
        val end = to ?: Instant.now()
        val start = from ?: startOfMonth(end)
        if (!start.isBefore(end)) {
            // 빈 결과와 구분되어야 한다 — 0 건인 것과 물음이 말이 안 되는 것은 다르다.
            return ResponseEntity.badRequest().build()
        }

        return ResponseEntity.ok(usageService.summarize(scope.workspaceUuid, start, end).toResponse())
    }

    /** 전체 서비스 합계는 서비스 선택이 아니라 인증된 사용자 범위로 구한다. */
    @GetMapping("/api/usage/total")
    fun total(
        owner: OwnerContext,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
        from: Instant?,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
        to: Instant?,
    ): ResponseEntity<UsageSummaryResponse> {
        val end = to ?: Instant.now()
        val start = from ?: startOfMonth(end)
        if (!start.isBefore(end)) return ResponseEntity.badRequest().build()
        return ResponseEntity.ok(usageService.summarizeUser(owner.uuid, start, end).toResponse())
    }

    /**
     * 하루 단위 지출. 막대그래프의 재료다.
     *
     * 날짜는 [zone] 으로 자른다 — 서울에서 아침에 부른 호출이 UTC 로 전날에 들어가면 그래프가 보는 사람의 하루와 어긋난다.
     * 합계 API 와 달리 구간에 기본값이 없다. "이번 달" 의 시작이 [zone] 마다 달라서다.
     */
    @GetMapping("/api/usage/daily")
    fun daily(
        scope: WorkspaceContext,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant,
        @RequestParam zone: ZoneId,
    ): ResponseEntity<DailyUsageResponse> {
        if (!isDailyRange(from, to)) return ResponseEntity.badRequest().build()
        val days = usageService.daily(scope.workspaceUuid, from, to, zone)
        return ResponseEntity.ok(DailyUsageResponse.of(from, to, zone, days))
    }

    @GetMapping("/api/usage/total/daily")
    fun totalDaily(
        owner: OwnerContext,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant,
        @RequestParam zone: ZoneId,
    ): ResponseEntity<DailyUsageResponse> {
        if (!isDailyRange(from, to)) return ResponseEntity.badRequest().build()
        val days = usageService.dailyUser(owner.uuid, from, to, zone)
        return ResponseEntity.ok(DailyUsageResponse.of(from, to, zone, days))
    }

    /**
     * 하루 단위로 읽을 수 있는 길이만 받는다. 90 일 막대가 화면에서 읽히는 한계이고,
     * 남는 이틀은 시간대 경계에 걸친 구간을 위한 것이다. 더 긴 구간은 더 큰 단위로 묶어야 한다.
     */
    private fun isDailyRange(from: Instant, to: Instant): Boolean =
        from.isBefore(to) && Duration.between(from, to) <= MAX_DAILY_RANGE

    private fun startOfMonth(at: Instant): Instant =
        at.atOffset(ZoneOffset.UTC).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS).toInstant()

    private companion object {
        val MAX_DAILY_RANGE: Duration = Duration.ofDays(92)
    }
}

/**
 * 묶음 단위를 응답에 적는다. 지금은 하루뿐이지만, 긴 구간을 더 큰 단위로 묶게 되어도
 * [buckets] 와 [BucketUsageResponse.start] 의 이름이 그대로 맞는다.
 */
data class DailyUsageResponse(
    val from: Instant,
    val to: Instant,
    val zone: String,
    val unit: UsageBucketUnit,
    /** 호출이 있던 묶음만, 시작일 순서로. 빈 날을 0 건으로 채우는 것은 화면의 일이다. */
    val buckets: List<BucketUsageResponse>,
) {
    companion object {
        fun of(from: Instant, to: Instant, zone: ZoneId, days: List<DailyUsageView>) = DailyUsageResponse(
            from = from,
            to = to,
            zone = zone.id,
            unit = UsageBucketUnit.DAY,
            buckets = days.map {
                BucketUsageResponse(
                    start = it.day,
                    calls = it.calls,
                    succeededCalls = it.succeededCalls,
                    failedCalls = it.failedCalls,
                    costUsd = it.costUsd?.toPlainString(),
                    costKnownCalls = it.costKnownCalls,
                    costComplete = it.costComplete,
                )
            },
        )
    }
}

enum class UsageBucketUnit(@get:JsonValue val value: String) {
    DAY("day"),
}

/** 금액과 [costComplete] 의 뜻은 [UsageSummaryResponse] 와 같다. */
data class BucketUsageResponse(
    /** [DailyUsageResponse.zone] 기준으로 이 묶음이 시작하는 날. */
    val start: LocalDate,
    val calls: Long,
    val succeededCalls: Long,
    val failedCalls: Long,
    val costUsd: String?,
    val costKnownCalls: Long,
    val costComplete: Boolean,
)

/**
 * [costComplete] 를 빼지 않는다.
 *
 * 비용이 아직 안 붙었거나 단가표에 없는 호출이 있으면 [costUsd] 는 null 이거나 일부만 더한 값이다.
 * 이 플래그가 없으면 화면이 그것을 "0 달러 썼다" 로 읽는다.
 */
data class UsageSummaryResponse(
    val from: Instant,
    val to: Instant,
    val calls: Long,
    val succeededCalls: Long,
    val failedCalls: Long,
    val costUsd: String?,
    val costKnownCalls: Long,
    val costComplete: Boolean,
    val byModel: List<ModelUsageResponse>,
)

data class ModelUsageResponse(
    val provider: String,
    val model: String,
    val calls: Long,
    val succeededCalls: Long,
    val failedCalls: Long,
    val costUsd: String?,
    val costKnownCalls: Long,
)

/**
 * 금액을 문자열로 내보낸다.
 *
 * JSON number 로 내면 자바스크립트가 배정도 부동소수로 받는데, 0.00000019 같은 값이 섞이면
 * 더하는 쪽에서 눈에 안 띄게 어긋난다. 저장할 때 반올림하지 않은 이유와 같다.
 */
private fun UsageSummaryView.toResponse() = UsageSummaryResponse(
    from = from,
    to = to,
    calls = calls,
    succeededCalls = succeededCalls,
    failedCalls = calls - succeededCalls,
    costUsd = costUsd?.toPlainString(),
    costKnownCalls = costKnownCalls,
    costComplete = costComplete,
    byModel = byModel.map {
        ModelUsageResponse(
            provider = it.provider,
            model = it.model,
            calls = it.calls,
            succeededCalls = it.succeededCalls,
            failedCalls = it.failedCalls,
            costUsd = it.costUsd?.toPlainString(),
            costKnownCalls = it.costKnownCalls,
        )
    },
)
