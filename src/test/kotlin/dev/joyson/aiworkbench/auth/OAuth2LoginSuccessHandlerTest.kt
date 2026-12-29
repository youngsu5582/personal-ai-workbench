package dev.joyson.aiworkbench.auth

import dev.joyson.aiworkbench.IntegrationTest
import dev.joyson.aiworkbench.auth.api.OAuth2LoginSuccessHandler
import dev.joyson.aiworkbench.googleLogin
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.web.savedrequest.HttpSessionRequestCache
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Google 로그인이 끝난 뒤 어디로 보내는지 본다.
 *
 * 로그인 처리는 토큰을 내주지 않는다. 토큰은 콘솔 백엔드가 인가 서버에서 받는다. 세션은 어느 경우에도 남긴다.
 */
class OAuth2LoginSuccessHandlerTest @Autowired constructor(
    private val handler: OAuth2LoginSuccessHandler,
) : IntegrationTest() {

    private val login = googleLogin(UUID.randomUUID())

    /** 로그인하러 가기 전에 [path] 로 왔던 요청을 세션에 남긴다. */
    private fun sessionAfterVisiting(path: String, query: String? = null): MockHttpSession {
        val visited = MockHttpServletRequest("GET", path).apply { queryString = query }
        HttpSessionRequestCache().saveRequest(visited, MockHttpServletResponse())
        return visited.session as MockHttpSession
    }

    private fun loginCallback(session: MockHttpSession): Pair<MockHttpServletResponse, MockHttpSession> {
        val request = MockHttpServletRequest("GET", "/login/oauth2/code/google").apply { setSession(session) }
        val response = MockHttpServletResponse()
        handler.onAuthenticationSuccess(request, response, login)
        return response to session
    }

    @Test
    fun `인가 엔드포인트로 가다가 로그인했으면 그 요청으로 돌려보내고 세션을 남긴다`() {
        val (response, session) = loginCallback(sessionAfterVisiting("/oauth2/authorize", "response_type=code&client_id=workbench-console"))

        val redirected = assertNotNull(response.redirectedUrl)
        assertTrue(redirected.contains("/oauth2/authorize?response_type=code&client_id=workbench-console"), "redirectedUrl=$redirected")
        assertFalse(session.isInvalid, "세션이 지워지면 인가 서버가 로그인한 사람을 알 수 없다")
        assertNull(response.getHeader(HttpHeaders.SET_COOKIE), "로그인 처리가 쿠키를 구웠다")
    }

    @Test
    fun `옛 로그인 주소로 바로 로그인했으면 콘솔로 보내고 세션을 남긴다`() {
        val (response, session) = loginCallback(MockHttpSession())

        assertEquals("/", response.redirectedUrl)
        assertNull(response.getHeader(HttpHeaders.SET_COOKIE), "로그인 처리가 쿠키를 구웠다")
        // 콘솔이 다시 로그인을 시작하면 이 세션으로 Google 을 거치지 않고 인가 코드가 나온다.
        assertFalse(session.isInvalid)
    }

    @Test
    fun `인가 엔드포인트가 아닌 곳으로 가다가 로그인했으면 콘솔로 보낸다`() {
        val (response, session) = loginCallback(sessionAfterVisiting("/somewhere"))

        assertEquals("/", response.redirectedUrl)
        assertFalse(session.isInvalid)
    }
}
