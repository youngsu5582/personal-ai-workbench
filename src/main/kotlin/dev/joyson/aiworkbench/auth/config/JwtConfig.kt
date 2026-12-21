package dev.joyson.aiworkbench.auth.config

import dev.joyson.aiworkbench.auth.AuthProperties
import dev.joyson.aiworkbench.auth.domain.AuthErrorCode
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.web.client.RestOperations
import org.springframework.web.client.RestTemplate
import java.net.http.HttpClient
import java.time.Duration

/**
 * API 가 사람의 접근 토큰을 검증하는 방법.
 *
 * 토큰은 인가 서버(`authserver`)가 RSA 개인키로 서명하고(RS256), API 는 인가 서버가 내보내는 공개키(JWKS)로만 검증한다.
 * 공개키는 같은 앱이어도 HTTP 로 받는다 — 인가 서버를 떼어 내거나 다른 리소스 서버(MCP 서버 등)가 검증해도 방법이 같다.
 * 처음 검증할 때 받아 두므로 요청마다 받지 않는다.
 *
 * 서비스 API 키는 이 길을 타지 않는다([SecurityConfig] 가 머리말로 가른다).
 */
@Configuration
class JwtConfig(
    private val properties: AuthProperties,
) {

    /** 공개키를 받아 오는 HTTP 클라이언트. 인가 서버는 같은 노드에 있어 오래 기다릴 이유가 없다. */
    @Bean
    fun jwkSetClient(): RestOperations {
        val httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
        return RestTemplate(JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(READ_TIMEOUT) })
    }

    @Bean
    fun jwtDecoder(jwkSetClient: RestOperations): JwtDecoder {
        val decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri)
            // 인가 서버가 서명하는 방식 하나만 받는다. 다른 알고리즘으로 서명한 토큰(옛 HS256 포함)은 거절된다.
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .restOperations(jwkSetClient)
            .build()

        // 서명만 맞으면 통과시키지 않는다.
        // 내 인가 서버가 발급했고(iss) 내 API 를 향한(aud) 토큰인지까지 본다. 만료(exp)는 기본 검증에 들어 있다.
        decoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefaultWithIssuer(properties.issuer),
                OAuth2TokenValidator { jwt ->
                    if (isForThisApi(jwt)) {
                        OAuth2TokenValidatorResult.success()
                    } else {
                        OAuth2TokenValidatorResult.failure(
                            OAuth2Error(AuthErrorCode.INVALID_AUDIENCE.code, AuthErrorCode.INVALID_AUDIENCE.message, null),
                        )
                    }
                },
            ),
        )
        return decoder
    }

    private fun isForThisApi(jwt: Jwt): Boolean = jwt.audience?.contains(properties.audience) == true

    private companion object {
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
