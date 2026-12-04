package dev.joyson.aiworkbench.usage

import dev.joyson.aiworkbench.IntegrationTest
import dev.joyson.aiworkbench.auth.application.TokenService
import dev.joyson.aiworkbench.usage.application.ProviderCallPricingWorker
import dev.joyson.aiworkbench.usage.domain.ModelPriceBook
import dev.joyson.aiworkbench.usage.domain.PriceRates
import dev.joyson.aiworkbench.user.RegisterIdentityCommand
import dev.joyson.aiworkbench.user.UserRegistry
import dev.joyson.aiworkbench.workspace.WorkspaceRegistry
import dev.joyson.aiworkbench.workspace.application.WorkspaceService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test

/**
 * 지출 조회가 무엇을 말하고 무엇을 말하지 않는지 고정한다.
 *
 * 가장 중요한 것은 **모르는 것을 0 으로 말하지 않는 것**이다. 비용은 폴러가 나중에 붙이고 단가표에 없는 모델은
 * 끝내 비어 있는데, 합계만 내보내면 화면이 그것을 "이번 달 0 달러 썼다" 로 읽는다. 그건 거짓이고,
 * 거짓인 줄 모르는 채로 한도를 정하는 근거가 된다.
 */
class UsageApiTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val tokenService: TokenService,
    private val userRegistry: UserRegistry,
    private val workspaces: WorkspaceRegistry,
    private val recorder: ProviderCallRecorder,
    private val worker: ProviderCallPricingWorker,
    private val books: ModelPriceBookTestRepository,
    private val workspaceService: WorkspaceService,
) : IntegrationTest() {

    /** 폴러가 한 주기에 하는 일. */
    private fun priceAll() = worker.unpriced(100).forEach(worker::price)

    private class Owner(val uuid: UUID, val token: String)

    private fun owner(subject: String): Owner {
        val user = userRegistry.resolveOrRegister(
            RegisterIdentityCommand.of(
                issuer = "https://accounts.google.com",
                subject = subject,
                displayName = subject,
                email = "$subject@example.com",
            ),
        )
        return Owner(user.uuid, tokenService.issueAccessToken(user.uuid, user.displayName).accessToken)
    }

    private fun record(
        ownerUuid: UUID,
        model: String = "gpt-image-2",
        succeeded: Boolean = true,
        reportedUsd: BigDecimal? = null,
        usageRaw: Map<String, Any?>? = null,
        calledAt: Instant = Instant.now(),
        workspaceUuid: UUID = requireNotNull(workspaces.findDefaultUuid(ownerUuid)),
    ) = recorder.record(
        RecordProviderCallCommand(
            taskUuid = UUID.randomUUID(),
            jobUuid = UUID.randomUUID(),
            ownerUserUuid = ownerUuid,
            workspaceUuid = workspaceUuid,
            provider = "openai",
            model = model,
            succeeded = succeeded,
            latencyMs = 1_000,
            usageRaw = usageRaw,
            reportedAmount = reportedUsd,
            reportedUnit = reportedUsd?.let { ReportedUnit.USD },
            calledAt = calledAt,
        ),
    )

    /** 아직 안 본 호출과, 봤지만 단가표에 없는 호출 — 둘 다 모르는 것이다. */
    @Test
    fun `비용을 모르면 0 이 아니라 모른다고 말한다`() {
        val me = owner("usage-unknown")
        record(me.uuid)
        record(me.uuid, succeeded = false)

        for (pass in listOf("폴러가 돌기 전", "폴러가 지나간 뒤")) {
            if (pass == "폴러가 지나간 뒤") priceAll()

            mockMvc.get("/api/usage") { header("Authorization", "Bearer ${me.token}") }
                .andExpect {
                    status { isOk() }
                    jsonPath("$.calls") { value(2) }
                    jsonPath("$.succeededCalls") { value(1) }
                    jsonPath("$.failedCalls") { value(1) }
                    // 0 이 아니라 null 이다. 0 은 "안 썼다" 는 뜻이고 그건 거짓이다.
                    jsonPath("$.costUsd") { doesNotExist() }
                    jsonPath("$.costKnownCalls") { value(0) }
                    jsonPath("$.costComplete") { value(false) }
                }
        }
    }

    @Test
    fun `단가표에 있는 호출은 비용이 붙어 합계가 완전해진다`() {
        val me = owner("usage-priced")
        books.save(
            ModelPriceBook(
                provider = "openai",
                model = "gpt-image-2",
                effectiveFrom = Instant.parse("2026-01-01T00:00:00Z"),
                sourceUrl = "https://example.com",
                rates = PriceRates(mapOf("output_tokens" to BigDecimal("30"))),
            ),
        )
        record(me.uuid, usageRaw = mapOf("output_tokens" to 1000))
        record(me.uuid, usageRaw = mapOf("output_tokens" to 1000))

        priceAll()

        mockMvc.get("/api/usage") { header("Authorization", "Bearer ${me.token}") }
            .andExpect {
                status { isOk() }
                jsonPath("$.calls") { value(2) }
                jsonPath("$.costKnownCalls") { value(2) }
                jsonPath("$.costComplete") { value(true) }
                // 1000 × 30 / 1M × 2
                jsonPath("$.costUsd") { value("0.06000000") }
            }
    }

    /** 일부만 아는 경우가 가장 위험하다 — 합계는 그럴듯한데 전체가 아니다. */
    @Test
    fun `일부만 아는 합계는 완전하지 않다고 말한다`() {
        val me = owner("usage-partial")
        record(me.uuid, reportedUsd = BigDecimal("0.19"))
        record(me.uuid)
        priceAll()

        mockMvc.get("/api/usage") { header("Authorization", "Bearer ${me.token}") }
            .andExpect {
                status { isOk() }
                jsonPath("$.calls") { value(2) }
                jsonPath("$.costKnownCalls") { value(1) }
                jsonPath("$.costComplete") { value(false) }
                jsonPath("$.costUsd") { value("0.19000000") }
            }
    }

    @Test
    fun `모델별로 나눠 보여준다`() {
        val me = owner("usage-by-model")
        record(me.uuid, model = "gpt-image-2")
        record(me.uuid, model = "gpt-image-2")
        record(me.uuid, model = "gpt-image-2.5-flare")

        mockMvc.get("/api/usage") { header("Authorization", "Bearer ${me.token}") }
            .andExpect {
                status { isOk() }
                jsonPath("$.byModel.length()") { value(2) }
                jsonPath("$.byModel[0].model") { value("gpt-image-2") }
                jsonPath("$.byModel[0].calls") { value(2) }
                jsonPath("$.byModel[1].model") { value("gpt-image-2.5-flare") }
                jsonPath("$.byModel[1].calls") { value(1) }
            }
    }

    /** 소유자는 요청이 아니라 토큰에서 나온다. 남의 지출은 조회할 방법 자체가 없어야 한다. */
    @Test
    fun `남의 지출은 보이지 않는다`() {
        val me = owner("usage-mine")
        val other = owner("usage-other")
        record(other.uuid)

        mockMvc.get("/api/usage") { header("Authorization", "Bearer ${me.token}") }
            .andExpect {
                status { isOk() }
                jsonPath("$.calls") { value(0) }
            }
    }

    @Test
    fun `구간 밖의 지출은 세지 않는다`() {
        val me = owner("usage-window")
        val now = Instant.now()
        record(me.uuid, calledAt = now.minus(40, ChronoUnit.DAYS))
        record(me.uuid, calledAt = now.minus(1, ChronoUnit.HOURS))

        mockMvc.get("/api/usage") {
            header("Authorization", "Bearer ${me.token}")
            param("from", now.minus(7, ChronoUnit.DAYS).toString())
            param("to", now.toString())
        }.andExpect {
            status { isOk() }
            jsonPath("$.calls") { value(1) }
        }
    }

    /** 0 건인 것과 물음이 말이 안 되는 것은 다르다. */
    @Test
    fun `거꾸로 된 구간은 거절한다`() {
        val me = owner("usage-bad-range")
        val now = Instant.now()

        mockMvc.get("/api/usage") {
            header("Authorization", "Bearer ${me.token}")
            param("from", now.toString())
            param("to", now.minus(1, ChronoUnit.DAYS).toString())
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `로그인하지 않으면 볼 수 없다`() {
        mockMvc.get("/api/usage").andExpect { status { isUnauthorized() } }
        mockMvc.get("/api/usage/daily") {
            param("from", "2026-12-01T00:00:00Z")
            param("to", "2026-12-02T00:00:00Z")
            param("zone", "UTC")
        }.andExpect { status { isUnauthorized() } }
    }

    private fun daily(token: String, from: String, to: String, zone: String, path: String = "/api/usage/daily", workspace: UUID? = null) =
        mockMvc.get(path) {
            header("Authorization", "Bearer $token")
            if (workspace != null) header("X-Workspace-Id", workspace.toString())
            param("from", from)
            param("to", to)
            param("zone", zone)
        }

    /** 서울 아침 8 시 반의 호출은 UTC 로는 전날 밤이다. 어느 날의 막대에 들어갈지는 보는 사람의 시간대가 정한다. */
    @Test
    fun `일별 사용량은 요청한 시간대의 날짜로 나눈다`() {
        val me = owner("usage-daily-zone")
        record(me.uuid, calledAt = Instant.parse("2026-12-02T10:00:00Z")) // 서울 12-02 19:00
        record(me.uuid, calledAt = Instant.parse("2026-12-02T23:30:00Z")) // 서울 12-03 08:30

        daily(me.token, "2026-12-01T00:00:00Z", "2026-12-04T00:00:00Z", "Asia/Seoul").andExpect {
            status { isOk() }
            jsonPath("$.zone") { value("Asia/Seoul") }
            jsonPath("$.unit") { value("day") }
            jsonPath("$.buckets.length()") { value(2) }
            jsonPath("$.buckets[0].start") { value("2026-12-02") }
            jsonPath("$.buckets[0].calls") { value(1) }
            jsonPath("$.buckets[1].start") { value("2026-12-03") }
            jsonPath("$.buckets[1].calls") { value(1) }
        }

        daily(me.token, "2026-12-01T00:00:00Z", "2026-12-04T00:00:00Z", "UTC").andExpect {
            status { isOk() }
            jsonPath("$.buckets.length()") { value(1) }
            jsonPath("$.buckets[0].start") { value("2026-12-02") }
            jsonPath("$.buckets[0].calls") { value(2) }
        }
    }

    /** PostgreSQL 은 `+09:00` 같은 문자열을 POSIX 표기로 읽어 부호가 반대다. 고정 오프셋도 지역 이름과 같은 날로 나뉘어야 한다. */
    @Test
    fun `고정 오프셋 시간대는 같은 오프셋의 지역 이름과 같은 날로 나눈다`() {
        val me = owner("usage-daily-offset")
        record(me.uuid, calledAt = Instant.parse("2026-12-02T10:00:00Z")) // +09:00 12-02 19:00
        record(me.uuid, calledAt = Instant.parse("2026-12-02T23:30:00Z")) // +09:00 12-03 08:30
        record(me.uuid, calledAt = Instant.parse("2026-12-03T04:00:00Z")) // -05:00 12-02 23:00

        for (zone in listOf("+09:00", "UTC+09:00", "Etc/GMT-9")) {
            daily(me.token, "2026-12-01T00:00:00Z", "2026-12-04T00:00:00Z", zone).andExpect {
                status { isOk() }
                jsonPath("$.zone") { value(zone) }
                jsonPath("$.buckets.length()") { value(2) }
                jsonPath("$.buckets[0].start") { value("2026-12-02") }
                jsonPath("$.buckets[0].calls") { value(1) }
                jsonPath("$.buckets[1].start") { value("2026-12-03") }
                jsonPath("$.buckets[1].calls") { value(2) }
            }
        }

        daily(me.token, "2026-12-01T00:00:00Z", "2026-12-04T00:00:00Z", "-05:00").andExpect {
            status { isOk() }
            jsonPath("$.buckets.length()") { value(1) }
            jsonPath("$.buckets[0].start") { value("2026-12-02") }
            jsonPath("$.buckets[0].calls") { value(3) }
        }
    }

    /** 호출이 없던 날은 오지 않는다 — 0 건으로 채우는 것은 화면의 일이다. */
    @Test
    fun `일별 사용량은 구간 안의 호출만 날짜순으로 낸다`() {
        val me = owner("usage-daily-window")
        record(me.uuid, calledAt = Instant.parse("2026-11-30T12:00:00Z"))
        record(me.uuid, calledAt = Instant.parse("2026-12-03T12:00:00Z"))
        record(me.uuid, calledAt = Instant.parse("2026-12-01T12:00:00Z"))
        record(me.uuid, calledAt = Instant.parse("2026-12-05T12:00:00Z"))

        daily(me.token, "2026-12-01T00:00:00Z", "2026-12-05T00:00:00Z", "UTC").andExpect {
            status { isOk() }
            jsonPath("$.buckets.length()") { value(2) }
            jsonPath("$.buckets[0].start") { value("2026-12-01") }
            jsonPath("$.buckets[1].start") { value("2026-12-03") }
        }
    }

    /** 합계와 같은 규칙이다 — 하루 단위에서도 모르는 것을 0 으로 말하지 않는다. */
    @Test
    fun `일별 사용량도 모르는 비용을 0 으로 말하지 않는다`() {
        val me = owner("usage-daily-cost")
        record(me.uuid, calledAt = Instant.parse("2026-12-01T01:00:00Z"), reportedUsd = BigDecimal("0.19"))
        record(me.uuid, calledAt = Instant.parse("2026-12-01T02:00:00Z"), succeeded = false)
        record(me.uuid, calledAt = Instant.parse("2026-12-02T01:00:00Z"))
        priceAll()

        daily(me.token, "2026-12-01T00:00:00Z", "2026-12-03T00:00:00Z", "UTC").andExpect {
            status { isOk() }
            jsonPath("$.buckets[0].calls") { value(2) }
            jsonPath("$.buckets[0].succeededCalls") { value(1) }
            jsonPath("$.buckets[0].failedCalls") { value(1) }
            jsonPath("$.buckets[0].costUsd") { value("0.19000000") }
            jsonPath("$.buckets[0].costKnownCalls") { value(1) }
            jsonPath("$.buckets[0].costComplete") { value(false) }
            jsonPath("$.buckets[1].costUsd") { doesNotExist() }
            jsonPath("$.buckets[1].costComplete") { value(false) }
        }
    }

    @Test
    fun `일별 사용량은 서비스별로, 전체는 사용자 범위로 센다`() {
        val me = owner("usage-daily-scope")
        val other = owner("usage-daily-scope-other")
        val second = workspaceService.create(me.uuid, "서비스 B").uuid
        val at = Instant.parse("2026-12-01T12:00:00Z")
        record(me.uuid, calledAt = at)
        record(me.uuid, calledAt = at, workspaceUuid = second)
        record(other.uuid, calledAt = at)
        val from = "2026-12-01T00:00:00Z"
        val to = "2026-12-02T00:00:00Z"

        daily(me.token, from, to, "UTC").andExpect { jsonPath("$.buckets[0].calls") { value(1) } }
        daily(me.token, from, to, "UTC", workspace = second).andExpect { jsonPath("$.buckets[0].calls") { value(1) } }
        daily(me.token, from, to, "UTC", path = "/api/usage/total/daily").andExpect { jsonPath("$.buckets[0].calls") { value(2) } }
    }

    /** 0 건인 것과 물음이 말이 안 되는 것은 다르다. */
    @Test
    fun `일별 사용량은 말이 안 되는 물음을 거절한다`() {
        val me = owner("usage-daily-bad")
        val paths = listOf("/api/usage/daily", "/api/usage/total/daily")
        for (path in paths) {
            daily(me.token, "2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "Mars/Olympus", path).andExpect { status { isBadRequest() } }
            daily(me.token, "2026-12-02T00:00:00Z", "2026-12-01T00:00:00Z", "UTC", path).andExpect { status { isBadRequest() } }
            daily(me.token, "2026-08-01T00:00:00Z", "2026-12-01T00:00:00Z", "UTC", path).andExpect { status { isBadRequest() } }
            mockMvc.get(path) { header("Authorization", "Bearer ${me.token}") }.andExpect { status { isBadRequest() } }
        }
        // 90 일 프리셋은 시간대 경계까지 포함해 받아야 한다.
        daily(me.token, "2026-09-02T15:00:00Z", "2026-12-02T15:00:00Z", "Asia/Seoul").andExpect { status { isOk() } }
    }
}
