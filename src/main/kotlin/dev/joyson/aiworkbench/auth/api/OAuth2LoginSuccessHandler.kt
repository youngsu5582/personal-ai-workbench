package dev.joyson.aiworkbench.auth.api

import dev.joyson.aiworkbench.authserver.AuthorizationServerPaths
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.AuthenticationSuccessHandler
import org.springframework.security.web.savedrequest.HttpSessionRequestCache
import org.springframework.security.web.savedrequest.SavedRequest
import org.springframework.stereotype.Component
import java.net.URI

/**
 * Google 로그인을 마친 뒤 갈 곳.
 *
 * 로그인은 대개 인가 엔드포인트로 가다가 시작된다 — 로그인하지 않은 브라우저를 인가 서버가 Google 로 보낸다.
 * 그 요청으로 돌려보내면 인가 서버가 이 로그인으로 인가 코드를 낸다. 그러려면 로그인한 세션이 남아 있어야 하므로 지우지 않는다.
 *
 * 그 밖에서 시작된 로그인(옛 로그인 주소로 바로 들어온 경우)은 콘솔로 보낸다. 콘솔이 다시 로그인을 시작하면
 * 세션이 남아 있어 Google 을 거치지 않고 인가 코드가 나온다.
 */
@Component
class OAuth2LoginSuccessHandler : AuthenticationSuccessHandler {

    private val requestCache = HttpSessionRequestCache()

    override fun onAuthenticationSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication,
    ) {
        val saved = requestCache.getRequest(request, response)
        if (saved != null && isAuthorizationRequest(saved)) {
            response.sendRedirect(saved.redirectUrl)
            return
        }
        response.sendRedirect(CONSOLE)
    }

    private fun isAuthorizationRequest(saved: SavedRequest): Boolean =
        URI.create(saved.redirectUrl).path == AuthorizationServerPaths.AUTHORIZATION

    private companion object {
        const val CONSOLE = "/"
    }
}
