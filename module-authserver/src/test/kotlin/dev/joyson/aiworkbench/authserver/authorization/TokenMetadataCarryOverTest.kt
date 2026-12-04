package dev.joyson.aiworkbench.authserver.authorization

import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.OAuth2RefreshToken
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 저장소가 읽은 토큰에 단 메타데이터가 라이브러리를 거쳐 `save` 까지 어떻게 오는지 본다.
 *
 * 라이브러리는 읽은 인가를 `OAuth2Authorization.from` 으로 다시 만들어 넘긴다. 메타데이터는 토큰 값이 아니라
 * **토큰 종류**에 붙어 다닌다 — 같은 종류의 새 토큰으로 바꾸면 옛 토큰의 메타데이터를 물려받는다.
 * 그래서 메타데이터에 무엇이 있다는 것만으로는 그 토큰이 읽은 토큰인지 알 수 없다.
 */
class TokenMetadataCarryOverTest {

    private val now = Instant.now()
    private val later = now.plusSeconds(3600)

    private val client = RegisteredClient.withId("client-id")
        .clientId("console")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
        .redirectUri("https://example.test/callback")
        .build()

    /** 저장소가 DB 에서 읽어 만든 것처럼, 토큰마다 표시 메타데이터를 단 인가. */
    private fun readAuthorization(): OAuth2Authorization = OAuth2Authorization.withRegisteredClient(client)
        .principalName("user")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .token(OAuth2AuthorizationCode("code-hash", now, later)) { it[MARK] = "code-hash" }
        .token(OAuth2RefreshToken("refresh-hash", now, later)) { it[MARK] = "refresh-hash" }
        .build()

    @Test
    fun `인가를 다시 만들어도 토큰의 메타데이터는 남는다`() {
        val rebuilt = OAuth2Authorization.from(readAuthorization()).build()

        assertEquals("code-hash", rebuilt.getToken(OAuth2AuthorizationCode::class.java)!!.getMetadata<String>(MARK))
        assertEquals("refresh-hash", rebuilt.refreshToken!!.getMetadata<String>(MARK))
    }

    @Test
    fun `토큰을 무효로 해도 메타데이터는 남고 무효 표시만 더해진다`() {
        val read = readAuthorization()
        val code = read.getToken(OAuth2AuthorizationCode::class.java)!!.token

        val changed = OAuth2Authorization.from(read).invalidate(code).build()

        val changedCode = changed.getToken(OAuth2AuthorizationCode::class.java)!!
        assertTrue(changedCode.isInvalidated)
        assertEquals("code-hash", changedCode.getMetadata<String>(MARK))
        assertEquals("refresh-hash", changed.refreshToken!!.getMetadata<String>(MARK))
    }

    @Test
    fun `같은 종류의 새 토큰으로 바꾸면 옛 토큰의 메타데이터를 물려받는다`() {
        val changed = OAuth2Authorization.from(readAuthorization())
            .refreshToken(OAuth2RefreshToken("new-raw-token", now, later))
            .build()

        val refresh = changed.refreshToken!!
        assertEquals("new-raw-token", refresh.token.tokenValue)
        // 값은 새 원문인데 메타데이터는 옛 토큰의 것이다. 메타데이터만 보고 "읽은 토큰" 이라고 판단하면 안 된다.
        assertEquals("refresh-hash", refresh.getMetadata<String>(MARK))
    }

    private companion object {
        const val MARK = "test.stored-hash"
    }
}
