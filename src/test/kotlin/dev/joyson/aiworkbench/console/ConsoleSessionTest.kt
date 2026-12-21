package dev.joyson.aiworkbench.console

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jwt.SignedJWT
import dev.joyson.aiworkbench.IntegrationTest
import dev.joyson.aiworkbench.console.api.RefreshCookie
import dev.joyson.aiworkbench.console.config.ConsoleProperties
import dev.joyson.aiworkbench.googleLogin
import jakarta.servlet.http.Cookie
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.web.util.UriComponentsBuilder
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 콘솔 백엔드의 로그인 · 갱신 · 로그아웃을 브라우저 쪽에서 본다.
 *
 * 콘솔 백엔드가 인가 서버에 보내는 요청은 실제 인가 서버를 지난다(`SharedTestConfig`). Google 은 거치지 않는다 —
 * 인가 요청은 로그인을 마친 사용자로 보낸다.
 */
class ConsoleSessionTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val properties: ConsoleProperties,
) : IntegrationTest() {

    private val json = JsonMapper.builder().build()
    private val userUuid = UUID.randomUUID()

    private fun locationOf(result: ResultActionsDsl): String =
        assertNotNull(result.andExpect { status { isFound() } }.andReturn().response.getHeader(HttpHeaders.LOCATION))

    private fun queryOf(location: String): Map<String, String> =
        UriComponentsBuilder.fromUriString(location).build().queryParams.toSingleValueMap()
            .mapValues { (_, value) -> URLDecoder.decode(value, Charsets.UTF_8) }

    /** 로그인을 시작하고, 로그인을 마친 사용자로 인가 요청을 따라가 인가 서버가 돌려보낸 콜백 주소를 받는다. */
    private fun authorizedCallback(session: MockHttpSession): URI {
        val authorize = locationOf(mockMvc.get("/auth/session/login") { this.session = session })
        val callback = locationOf(
            mockMvc.get(URI.create(authorize)) {
                this.session = session
                accept = MediaType.TEXT_HTML
                with(authentication(googleLogin(userUuid)))
            },
        )
        return URI.create(callback)
    }

    /** 로그인을 끝까지 마치고 콜백의 응답을 돌려준다. */
    private fun login(session: MockHttpSession = MockHttpSession()): MockHttpServletResponse =
        mockMvc.get(authorizedCallback(session)) { this.session = session }.andReturn().response

    private fun refreshTokenOf(response: MockHttpServletResponse): String =
        assertNotNull(response.getCookie(RefreshCookie.NAME), "리프레시 쿠키를 굽지 않았다").value

    private fun refresh(refreshToken: String?): ResultActionsDsl = mockMvc.post("/auth/session/refresh") {
        if (refreshToken != null) cookie(Cookie(RefreshCookie.NAME, refreshToken))
    }

    private fun assertCookieCleared(response: MockHttpServletResponse) {
        val cookie = assertNotNull(response.getCookie(RefreshCookie.NAME), "쿠키를 지우지 않았다")
        assertEquals(0, cookie.maxAge)
        assertEquals("/auth/session", cookie.path)
    }

    @Test
    fun `로그인을 시작하면 S256 code_challenge 와 state 를 실어 인가 엔드포인트로 보낸다`() {
        val location = locationOf(mockMvc.get("/auth/session/login"))

        assertTrue(location.startsWith("/oauth2/authorize?"), "Location=$location")
        val query = queryOf(location)
        assertEquals("code", query["response_type"])
        assertEquals(properties.client.id, query["client_id"])
        assertEquals(properties.client.redirectUri, query["redirect_uri"])
        assertEquals("S256", query["code_challenge_method"])
        // SHA-256 을 패딩 없는 base64url 로 적으면 43자다.
        assertEquals(43, query["code_challenge"]?.length)
        assertNotNull(query["state"])
    }

    @Test
    fun `로그인을 시작할 때마다 state 와 code_challenge 가 새로 만들어진다`() {
        val first = queryOf(locationOf(mockMvc.get("/auth/session/login")))
        val second = queryOf(locationOf(mockMvc.get("/auth/session/login")))

        assertNotEquals(first["state"], second["state"])
        assertNotEquals(first["code_challenge"], second["code_challenge"])
    }

    @Test
    fun `콜백은 리프레시 토큰을 HttpOnly · Secure · SameSite=Strict 쿠키로 굽고 콘솔로 돌려보낸다`() {
        val session = MockHttpSession()
        val response = login(session)

        assertEquals(302, response.status)
        assertEquals("/", response.getHeader(HttpHeaders.LOCATION))
        val cookie = assertNotNull(response.getCookie(RefreshCookie.NAME))
        assertTrue(cookie.isHttpOnly)
        assertTrue(cookie.secure)
        assertEquals("Strict", cookie.getAttribute("SameSite"))
        assertEquals("/auth/session", cookie.path)
        assertEquals(properties.refreshCookie.ttl.seconds, cookie.maxAge.toLong())
        assertTrue(session.isInvalid, "로그인 세션이 남았다")
    }

    @Test
    fun `쿠키로 갱신하면 접근 토큰을 본문으로 주고 리프레시 쿠키를 회전한다`() {
        val refreshToken = refreshTokenOf(login())

        val response = refresh(refreshToken).andExpect { status { isOk() } }.andReturn().response

        val body = json.readTree(response.contentAsString)
        val jwt = SignedJWT.parse(body["accessToken"].asString())
        assertEquals(JWSAlgorithm.RS256, jwt.header.algorithm)
        assertEquals(userUuid.toString(), jwt.jwtClaimsSet.subject)
        assertEquals("Bearer", body["tokenType"].asString())
        assertTrue(body["expiresIn"].asLong() > 0)
        assertNull(body["refreshToken"], "리프레시 토큰이 본문에 실렸다")
        assertNotEquals(refreshToken, refreshTokenOf(response))
        assertTrue(response.getHeader(HttpHeaders.CACHE_CONTROL).orEmpty().contains("no-store"), "토큰 응답이 캐시될 수 있다")
    }

    @Test
    fun `회전된 옛 쿠키로 갱신하면 401 이고 쿠키는 건드리지 않는다`() {
        // 탭 둘이 같은 쿠키로 동시에 갱신해 한쪽이 진 경우와 같다. 진 쪽이 쿠키를 지우면 이긴 탭의 새 쿠키까지 지워진다.
        val old = refreshTokenOf(login())
        refresh(old).andExpect { status { isOk() } }

        val response = refresh(old).andExpect { status { isUnauthorized() } }.andReturn().response

        assertNull(response.getCookie(RefreshCookie.NAME), "진 갱신이 쿠키를 바꿨다")
    }

    @Test
    fun `쿠키 없이 갱신하면 401 이다`() {
        refresh(null).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `로그아웃하면 리프레시 토큰을 폐기하고 쿠키를 지운다`() {
        val refreshToken = refreshTokenOf(login())

        val response = mockMvc.post("/auth/session/logout") { cookie(Cookie(RefreshCookie.NAME, refreshToken)) }
            .andExpect { status { isNoContent() } }.andReturn().response

        assertCookieCleared(response)
        refresh(refreshToken).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `쿠키 없이 로그아웃해도 204 다`() {
        mockMvc.post("/auth/session/logout").andExpect { status { isNoContent() } }
    }

    @Test
    fun `state 가 다른 콜백은 쿠키를 굽지 않고 실패로 돌려보낸다`() {
        val session = MockHttpSession()
        val callback = authorizedCallback(session)
        val forged = UriComponentsBuilder.fromUri(callback).replaceQueryParam("state", "someone-else").build().toUri()

        val response = mockMvc.get(forged) { this.session = session }.andReturn().response

        assertEquals("/?login=failed", response.getHeader(HttpHeaders.LOCATION))
        assertNull(response.getCookie(RefreshCookie.NAME))
    }

    @Test
    fun `로그인을 시작하지 않은 브라우저의 콜백은 실패로 돌려보낸다`() {
        val callback = authorizedCallback(MockHttpSession())

        // 인가 코드와 state 는 진짜지만 시작한 세션이 없다.
        val response = mockMvc.get(callback).andReturn().response

        assertEquals("/?login=failed", response.getHeader(HttpHeaders.LOCATION))
        assertNull(response.getCookie(RefreshCookie.NAME))
    }

    @Test
    fun `인가 서버가 오류로 돌려보내면 실패로 돌려보낸다`() {
        val session = MockHttpSession()
        val state = queryOf(locationOf(mockMvc.get("/auth/session/login") { this.session = session }))["state"]

        val response = mockMvc.get("/auth/session/callback?error=access_denied&state={state}", state) { this.session = session }
            .andReturn().response

        assertEquals("/?login=failed", response.getHeader(HttpHeaders.LOCATION))
        assertNull(response.getCookie(RefreshCookie.NAME))
    }
}
