package dev.joyson.aiworkbench.console.api

import dev.joyson.aiworkbench.console.config.ConsoleProperties
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * 리프레시 토큰을 담는 쿠키. 굽는 곳과 지우는 곳이 같은 값을 쓰도록 한곳에 둔다.
 *
 * 브라우저는 이름 · 경로 · 도메인이 **모두** 같아야 기존 쿠키를 덮거나 지운다.
 * 한쪽만 바뀌면 지웠다고 생각한 쿠키가 남는다.
 */
@Component
class RefreshCookie(
    private val properties: ConsoleProperties,
) {
    fun issue(refreshToken: String): ResponseCookie =
        base(refreshToken).maxAge(properties.refreshCookie.ttl).build()

    fun expire(): ResponseCookie =
        base(EMPTY).maxAge(Duration.ZERO).build()

    private fun base(value: String) = ResponseCookie.from(NAME, value)
        // 스크립트가 읽지 못한다. 페이지에 악성 스크립트가 돌아도 리프레시 토큰을 빼 가 탭 밖에서 쓰지는 못한다.
        .httpOnly(true)
        .secure(properties.refreshCookie.secure)
        // 다른 사이트에서 시작한 요청에는 어떤 경우에도 싣지 않는다. 갱신 · 로그아웃에 CSRF 토큰을 두지 않는 근거다.
        .sameSite(SAME_SITE_STRICT)
        // 콘솔 세션 엔드포인트에만 실린다. `/api` 요청과 정적 파일에는 가지 않는다.
        .path(ConsoleSessionController.PATH)

    companion object {
        const val NAME = "wb_refresh"
        private const val SAME_SITE_STRICT = "Strict"
        private const val EMPTY = ""
    }
}
