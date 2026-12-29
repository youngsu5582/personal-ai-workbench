package dev.joyson.aiworkbench.auth

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import dev.joyson.aiworkbench.IntegrationTest
import dev.joyson.aiworkbench.TestAccessTokens
import dev.joyson.aiworkbench.user.RegisterIdentityCommand
import dev.joyson.aiworkbench.user.UserRegistry
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Instant
import java.util.Date
import java.util.UUID
import kotlin.test.Test

/**
 * API 가 사람의 접근 토큰을 어떻게 받는지 본다 — 인가 서버의 공개키(JWKS)로 서명을 검증하고, 발급자 · 대상 · 만료를 본다.
 *
 * 토큰은 [TestAccessTokens] 가 인가 서버와 같은 키로 만든다. 인가 서버가 실제로 발급한 토큰이 통하는 것은
 * `AuthorizationCodeFlowTest` 가 본다.
 */
class TokenAuthenticationTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val accessTokens: TestAccessTokens,
    private val userRegistry: UserRegistry,
    private val properties: AuthProperties,
) : IntegrationTest() {

    private fun registerUser() = userRegistry.resolveOrRegister(
        RegisterIdentityCommand.of(
            issuer = "https://accounts.google.com",
            subject = "sub-token-test",
            displayName = "Joyson",
            email = "joyson@example.com",
        ),
    )

    private fun me(token: String) = mockMvc.get("/api/me") { header("Authorization", "Bearer $token") }

    private fun claims(subject: UUID, expiresAt: Instant = Instant.now().plusSeconds(900)): JWTClaimsSet =
        JWTClaimsSet.Builder()
            .issuer(properties.issuer)
            .audience(properties.audience)
            .subject(subject.toString())
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(expiresAt))
            .build()

    @Test
    fun `토큰이 없으면 401 이다`() {
        mockMvc.get("/api/me").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `잘못된 토큰이면 401 이다`() {
        me("not-a-real-token").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `인가 서버의 키로 서명한 토큰으로 소유자를 해석한다`() {
        val user = registerUser()

        me(accessTokens.issue(user.uuid)).andExpect {
            status { isOk() }
            jsonPath("$.uuid") { value(user.uuid.toString()) }
            jsonPath("$.displayName") { value("Joyson") }
            jsonPath("$.active") { value(true) }
            jsonPath("$.identities[0].issuer") { value("https://accounts.google.com") }
        }
    }

    @Test
    fun `HS256 으로 서명한 옛 토큰은 401 이다`() {
        val user = registerUser()
        val old = SignedJWT(JWSHeader(JWSAlgorithm.HS256), claims(user.uuid))
        old.sign(MACSigner("old-hs256-secret-at-least-32-bytes-long".toByteArray()))

        me(old.serialize()).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `인가 서버가 아닌 키로 서명한 토큰은 401 이다`() {
        val user = registerUser()
        val stranger: RSAKey = RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyIDFromThumbprint(true).generate()
        val forged = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(stranger.keyID).build(), claims(user.uuid))
        forged.sign(RSASSASigner(stranger))

        me(forged.serialize()).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `다른 대상(aud)에게 발급한 토큰은 401 이다`() {
        val user = registerUser()

        me(accessTokens.issue(user.uuid, audience = "someone-else")).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `다른 발급자(iss)의 토큰은 401 이다`() {
        val user = registerUser()

        me(accessTokens.issue(user.uuid, issuer = "https://elsewhere.example")).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `만료된 토큰은 401 이다`() {
        val user = registerUser()
        // 검증은 시계가 조금 어긋나는 것을 봐준다. 그보다 충분히 지난 시각으로 만료시킨다.
        val expired = Instant.now().minusSeconds(600)

        me(accessTokens.issue(user.uuid, expiresAt = expired)).andExpect { status { isUnauthorized() } }
    }
}
