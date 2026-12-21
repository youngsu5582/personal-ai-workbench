package dev.joyson.aiworkbench

import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import dev.joyson.aiworkbench.authserver.config.SigningKey
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * API 테스트가 쓰는 사람의 접근 토큰.
 *
 * 인가 서버와 같은 서명 키([SigningKey])로 RS256 에 서명해, 인가 서버가 발급한 것과 모양이 같다(`kid` 포함).
 * API 테스트마다 로그인 흐름을 거치지 않으려는 것이다. 흐름 자체는 `AuthorizationCodeFlowTest` · `ConsoleSessionTest` 가 본다.
 */
class TestAccessTokens(
    signingKey: SigningKey,
    private val issuer: String,
    private val audience: String,
) {
    private val encoder = NimbusJwtEncoder(ImmutableJWKSet(JWKSet(signingKey.jwk)))

    /** [userUuid] 의 접근 토큰. 검증에서 걸리는 경우를 보려면 발급자 · 대상 · 만료를 바꿔 넣는다. */
    fun issue(
        userUuid: UUID,
        issuer: String = this.issuer,
        audience: String = this.audience,
        expiresAt: Instant = Instant.now().plus(LIFETIME),
    ): String {
        val claims = JwtClaimsSet.builder()
            .issuer(issuer)
            .audience(listOf(audience))
            .subject(userUuid.toString())
            .issuedAt(expiresAt.minus(LIFETIME))
            .expiresAt(expiresAt)
            .id(UUID.randomUUID().toString())
            .build()
        val header = JwsHeader.with(SignatureAlgorithm.RS256).build()
        return encoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
    }

    private companion object {
        val LIFETIME: Duration = Duration.ofMinutes(15)
    }
}
