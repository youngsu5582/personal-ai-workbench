package dev.joyson.aiworkbench.console.application

import dev.joyson.aiworkbench.console.domain.AuthorizationServer
import dev.joyson.aiworkbench.console.domain.LoginAttempt
import dev.joyson.aiworkbench.console.domain.SessionTokens
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.net.URI

/**
 * 콘솔의 로그인 · 갱신 · 로그아웃. 콘솔 백엔드가 인가 서버의 클라이언트로서 하는 일이다.
 *
 * 브라우저는 OAuth 를 모른다. 인가 코드를 토큰으로 바꾸는 일과 리프레시 토큰은 여기서 끝나고,
 * 브라우저는 쿠키와 접근 토큰만 받는다.
 */
@Service
class ConsoleSessionService(
    private val authorizationServer: AuthorizationServer,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 새 인가 요청을 시작한다. 돌려준 시도는 콜백이 올 때까지 그 브라우저의 세션에 둔다. */
    fun start(): LoginAttempt = LoginAttempt.start()

    fun authorizationRequestUri(attempt: LoginAttempt): URI = authorizationServer.authorizationRequestUri(attempt)

    /**
     * 인가 서버가 돌려보낸 콜백을 마무리한다. 토큰을 받지 못하면 `null` 이다.
     *
     * [attempt] 는 이 브라우저가 시작한 시도다. 없으면 시작하지 않은 콜백이거나 세션이 끝난 뒤에 온 것이다.
     * state 가 맞지 않는 콜백의 코드는 인가 서버에 내지 않는다 — 남이 시작한 인가일 수 있다.
     */
    fun complete(attempt: LoginAttempt?, state: String?, code: String?, error: String?): SessionTokens? {
        val failure = when {
            error != null -> "인가 서버가 오류로 돌려보냈다: $error"
            attempt == null -> "시작한 로그인이 없다"
            !attempt.matches(state) -> "state 가 시작한 로그인과 다르다"
            code == null -> "인가 코드가 없다"
            else -> null
        }
        if (failure != null) {
            log.info("콘솔 로그인을 마치지 못했다: {}", failure)
            return null
        }
        return authorizationServer.exchange(checkNotNull(code), checkNotNull(attempt).codeVerifier)
            .also { if (it == null) log.info("콘솔 로그인을 마치지 못했다: 인가 서버가 인가 코드를 받지 않았다") }
    }

    /** 쿠키의 리프레시 토큰으로 새 쌍을 받는다. 회전되었거나 폐기 · 만료된 토큰이면 `null` 이다. */
    fun refresh(refreshToken: String): SessionTokens? = authorizationServer.refresh(refreshToken)

    /** 리프레시 토큰을 폐기한다. 이미 나간 접근 토큰은 만료될 때까지 유효하다. */
    fun logout(refreshToken: String) = authorizationServer.revoke(refreshToken)
}
