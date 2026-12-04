package dev.joyson.aiworkbench.authserver

import dev.joyson.aiworkbench.IntegrationTest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** 리프레시 토큰의 폐기(RFC 7009). 로그아웃하면 콘솔 백엔드가 이 엔드포인트로 리프레시 토큰을 폐기한다. */
class TokenRevocationTest @Autowired constructor(
    mockMvc: MockMvc,
    properties: AuthserverProperties,
    private val jdbc: JdbcTemplate,
) : IntegrationTest() {

    private val userUuid = UUID.randomUUID()
    private val console = ConsoleClient(mockMvc, properties, userUuid)

    @Test
    fun `폐기한 리프레시 토큰으로는 더 갱신할 수 없다`() {
        val refreshToken = console.login()["refresh_token"].asString()

        console.revoke(refreshToken).andExpect { status { isOk() } }

        console.refresh(refreshToken).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_grant") }
        }
        assertEquals(
            true,
            jdbc.queryForObject("select refresh_token_invalidated from oauth2_authorization where principal_name = ?", Boolean::class.java, userUuid.toString()),
        )
    }

    @Test
    fun `모르는 토큰을 폐기해도 성공으로 답한다`() {
        // RFC 7009 — 없는 토큰이어도 200 이다. 있는지 없는지를 알려 주지 않는다.
        console.revoke("unknown-token").andExpect { status { isOk() } }
    }
}
