package dev.joyson.aiworkbench.usage.application

import dev.joyson.aiworkbench.usage.domain.DailyUsageRow
import dev.joyson.aiworkbench.usage.domain.ProviderCallRepository
import dev.joyson.aiworkbench.usage.domain.ModelUsageRow
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * 지출을 모델별로 접어 보여준다.
 *
 * **비용을 모르는 호출이 몇 건인지 함께 낸다.** 비용은 폴러가 나중에 붙이고, 단가표에 없는 모델의 호출은
 * 끝내 모른다. 합계만 보여주면 그것이 "0 달러를 썼다" 고 읽힌다. 모르는 것을 0 으로 보여주는 것이 제일 나쁘다.
 */
@Service
class UsageService(
    private val repository: ProviderCallRepository,
) {

    @Transactional(readOnly = true)
    fun summarize(workspaceUuid: UUID, from: Instant, to: Instant): UsageSummaryView =
        summarizeRows(repository.summarizeByModel(workspaceUuid, from, to), from, to)

    @Transactional(readOnly = true)
    fun summarizeUser(ownerUuid: UUID, from: Instant, to: Instant): UsageSummaryView =
        summarizeRows(repository.summarizeByUser(ownerUuid, from, to), from, to)

    @Transactional(readOnly = true)
    fun daily(workspaceUuid: UUID, from: Instant, to: Instant, zone: ZoneId): List<DailyUsageView> =
        repository.summarizeDailyByWorkspace(workspaceUuid, from, to, zone.toPostgresZone()).map { it.toView() }

    @Transactional(readOnly = true)
    fun dailyUser(ownerUuid: UUID, from: Instant, to: Instant, zone: ZoneId): List<DailyUsageView> =
        repository.summarizeDailyByUser(ownerUuid, from, to, zone.toPostgresZone()).map { it.toView() }

    /**
     * PostgreSQL `AT TIME ZONE` 이 [zone] 과 같은 시각으로 읽는 이름.
     *
     * 지역 이름(`Asia/Seoul`)은 그대로 통한다. 고정 오프셋은 아니다 — PostgreSQL 은 `+09:00` · `UTC+09:00` 같은
     * 문자열을 POSIX 표기로 읽어 ISO-8601 과 부호가 반대(UTC−9)가 된다. 그래서 고정 오프셋은 [ZoneId.normalized] 로
     * 접은 뒤 부호를 뒤집어 넘긴다. `Etc/GMT-9` 처럼 이름이 붙은 고정 오프셋도 여기로 온다.
     */
    private fun ZoneId.toPostgresZone(): String {
        val offset = normalized() as? ZoneOffset ?: return id
        val seconds = -offset.totalSeconds
        if (seconds == 0) return "UTC"
        val sign = if (seconds < 0) "-" else "+"
        val abs = Math.abs(seconds)
        return "%s%02d:%02d:%02d".format(sign, abs / 3600, abs % 3600 / 60, abs % 60)
    }

    private fun DailyUsageRow.toView() = DailyUsageView(
        day = day,
        calls = calls,
        succeededCalls = succeededCalls,
        costKnownCalls = costKnownCalls,
        costUsd = costUsd,
    )

    private fun summarizeRows(results: List<ModelUsageRow>, from: Instant, to: Instant): UsageSummaryView {
        val rows = results.map {
            ModelUsageView(
                provider = it.provider,
                model = it.model,
                calls = it.calls,
                succeededCalls = it.succeededCalls,
                failedCalls = it.calls - it.succeededCalls,
                costKnownCalls = it.costKnownCalls,
                costUsd = it.costUsd,
            )
        }

        return UsageSummaryView(
            from = from,
            to = to,
            calls = rows.sumOf { it.calls },
            succeededCalls = rows.sumOf { it.succeededCalls },
            costKnownCalls = rows.sumOf { it.costKnownCalls },
            // 하나도 모르면 0 이 아니라 null 이다. 0 은 "안 썼다" 는 뜻이고 그건 거짓이다.
            costUsd = rows.mapNotNull { it.costUsd }.takeIf { it.isNotEmpty() }?.reduce(BigDecimal::add),
            byModel = rows,
        )
    }
}

data class UsageSummaryView(
    val from: Instant,
    val to: Instant,
    val calls: Long,
    val succeededCalls: Long,
    val costKnownCalls: Long,
    val costUsd: BigDecimal?,
    val byModel: List<ModelUsageView>,
) {
    /** 합계가 기간 전체를 말하는가. false 면 [costUsd] 는 아는 것만 더한 값이다. */
    val costComplete: Boolean get() = calls == costKnownCalls
}

data class ModelUsageView(
    val provider: String,
    val model: String,
    val calls: Long,
    val succeededCalls: Long,
    val failedCalls: Long,
    val costKnownCalls: Long,
    val costUsd: BigDecimal?,
)

/** 하루치 지출. 비용 규칙은 [UsageSummaryView] 와 같다. */
data class DailyUsageView(
    val day: LocalDate,
    val calls: Long,
    val succeededCalls: Long,
    val costKnownCalls: Long,
    val costUsd: BigDecimal?,
) {
    val failedCalls: Long get() = calls - succeededCalls

    /** 그날의 합계가 그날 전체를 말하는가. */
    val costComplete: Boolean get() = calls == costKnownCalls
}
