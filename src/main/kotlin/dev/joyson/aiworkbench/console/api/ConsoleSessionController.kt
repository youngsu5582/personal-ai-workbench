package dev.joyson.aiworkbench.console.api

import dev.joyson.aiworkbench.console.application.ConsoleSessionService
import dev.joyson.aiworkbench.console.domain.LoginAttempt
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI

/**
 * 브라우저와 콘솔 백엔드 사이의 세션 엔드포인트. OAuth 가 정하지 않는 워크벤치 자체 계약이다.
 *
 * 브라우저는 처음 로그인한 뒤에도, 새로고침한 뒤에도 갱신을 불러 접근 토큰을 받는다.
 * 콜백은 접근 토큰을 넘기지 않는다 — 리다이렉트로 넘기려면 주소에 싣거나(기록에 남는다) 한 번짜리 쿠키를 또 둬야 한다.
 */
@RestController
@RequestMapping(ConsoleSessionController.PATH)
class ConsoleSessionController(
    private val consoleSessionService: ConsoleSessionService,
    private val refreshCookie: RefreshCookie,
) {

    /** 로그인을 시작한다. state 와 PKCE 원문을 세션에 두고 인가 엔드포인트로 보낸다. */
    @GetMapping("/login")
    fun login(request: HttpServletRequest): ResponseEntity<Void> {
        val attempt = consoleSessionService.start()
        request.getSession(true).setAttribute(ATTEMPT, attempt)
        return redirect(consoleSessionService.authorizationRequestUri(attempt))
    }

    /**
     * 인가 서버가 인가 코드를 들려 보내는 곳(redirect_uri). 코드를 토큰으로 바꿔 리프레시 토큰을 쿠키로 굽고 콘솔로 돌려보낸다.
     *
     * 성공하든 실패하든 세션을 지운다. 세션은 로그인 시작부터 여기까지만 쓴다 —
     * 인가 서버가 Google 로그인을 기억하던 것도 함께 지워지므로, 다음 로그인은 다시 Google 을 거친다.
     */
    @GetMapping("/callback")
    fun callback(
        request: HttpServletRequest,
        @RequestParam(required = false) code: String?,
        @RequestParam(required = false) state: String?,
        @RequestParam(required = false) error: String?,
    ): ResponseEntity<Void> {
        val session = request.getSession(false)
        // 한 번만 쓴다. 같은 콜백이 다시 와도 시도가 남아 있지 않다.
        val attempt = session?.getAttribute(ATTEMPT) as? LoginAttempt
        session?.invalidate()

        val tokens = consoleSessionService.complete(attempt, state, code, error)
            ?: return redirect(URI.create(LOGIN_FAILED))
        return ResponseEntity.status(HttpStatus.FOUND)
            .location(URI.create(CONSOLE))
            .header(HttpHeaders.SET_COOKIE, refreshCookie.issue(tokens.refreshToken).toString())
            .build()
    }

    /** 쿠키의 리프레시 토큰으로 새 접근 토큰을 받는다. 리프레시 토큰은 회전하므로 쿠키도 새 값으로 바뀐다. */
    @PostMapping("/refresh")
    fun refresh(@CookieValue(RefreshCookie.NAME, required = false) refreshToken: String?): ResponseEntity<SessionResponse> {
        val tokens = refreshToken?.takeIf { it.isNotBlank() }?.let(consoleSessionService::refresh)
            // 쿠키는 지우지 않는다. 탭 여럿이 같은 쿠키로 동시에 갱신하면 한 탭만 이기고 나머지는 여기로 온다.
            // 진 탭이 쿠키를 지우면, 응답이 늦게 도착한 쪽이 이긴 탭이 방금 받은 새 쿠키까지 지운다.
            // 쓸 수 없는 쿠키가 남아도 다음 로그인이 덮는다.
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, refreshCookie.issue(tokens.refreshToken).toString())
            .body(SessionResponse(accessToken = tokens.accessToken, expiresIn = tokens.expiresIn))
    }

    /** 리프레시 토큰을 폐기하고 쿠키를 지운다. 쿠키가 없어도 성공이다 — 이미 로그아웃된 상태다. */
    @PostMapping("/logout")
    fun logout(@CookieValue(RefreshCookie.NAME, required = false) refreshToken: String?): ResponseEntity<Void> {
        refreshToken?.takeIf { it.isNotBlank() }?.let(consoleSessionService::logout)
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, refreshCookie.expire().toString())
            .build()
    }

    private fun redirect(location: URI): ResponseEntity<Void> =
        ResponseEntity.status(HttpStatus.FOUND).location(location).build()

    companion object {
        /** 콘솔 세션 엔드포인트가 모인 경로. 리프레시 쿠키는 이 경로에만 실린다. */
        const val PATH = "/auth/session"

        /**
         * 세션에서 시도를 두는 칸의 이름. 세션은 Spring Security 도 함께 쓰는 Map 이라 짧은 이름은 부딪칠 수 있다.
         * 타입의 전체 이름을 쓰면 겹치지 않고, 타입을 옮기거나 바꾸면 이름도 따라간다.
         */
        private val ATTEMPT: String = LoginAttempt::class.java.name
        private const val CONSOLE = "/"
        private const val LOGIN_FAILED = "/?login=failed"
    }
}

/**
 * 갱신 응답. 토큰 응답(RFC 6749 §5.1)의 필드를 따르되 이름은 다른 API 처럼 camelCase 다.
 * 리프레시 토큰은 싣지 않는다 — 쿠키에만 있다.
 */
data class SessionResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long,
)
