package dev.joyson.aiworkbench.console.config

import dev.joyson.aiworkbench.console.api.ConsoleSessionController
import dev.joyson.aiworkbench.console.domain.AuthorizationServer
import dev.joyson.aiworkbench.console.infrastructure.HttpAuthorizationServer
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

@Configuration
@EnableConfigurationProperties(ConsoleProperties::class)
class ConsoleConfig {

    @Bean
    fun authorizationServer(properties: ConsoleProperties): AuthorizationServer {
        // 인가 서버는 같은 노드에 있고 토큰 발급은 DB 한 줄을 고치는 일이다. 오래 기다릴 이유가 없다.
        val httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
        val requestFactory = JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(READ_TIMEOUT) }
        val restClient = RestClient.builder()
            .baseUrl(properties.authorizationServerUri)
            .requestFactory(requestFactory)
            .build()
        return HttpAuthorizationServer(restClient, properties.client.id, properties.client.secret, properties.client.redirectUri)
    }

    /**
     * 콘솔 세션 엔드포인트의 체인. `auth` 모듈의 로그인 체인(남은 경로를 모두 받는다)보다 앞이어야 한다.
     * `/api` 체인과는 받는 경로가 겹치지 않는다.
     *
     * - 로그인 시작과 콜백은 로그인하지 않은 브라우저가 부른다. 콜백이 받는 state 가 요청 위조를 막는다.
     * - 갱신 · 로그아웃은 리프레시 쿠키로만 인증한다. 쿠키가 SameSite=Strict 라 다른 사이트에서 보낸 요청에는 실리지 않으므로,
     *   CSRF 토큰을 따로 두지 않는다.
     * - 세션은 로그인 시작부터 콜백까지만 쓴다. 콜백이 지운다.
     */
    @Bean
    @Order(1)
    fun consoleSessionSecurityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .securityMatcher("${ConsoleSessionController.PATH}/**")
            .csrf { it.disable() }
            .authorizeHttpRequests { it.anyRequest().permitAll() }
        return http.build()
    }

    private companion object {
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
