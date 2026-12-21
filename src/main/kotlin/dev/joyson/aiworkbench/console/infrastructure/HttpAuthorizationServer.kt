package dev.joyson.aiworkbench.console.infrastructure

import com.fasterxml.jackson.annotation.JsonProperty
import dev.joyson.aiworkbench.console.domain.AuthorizationServer
import dev.joyson.aiworkbench.console.domain.LoginAttempt
import dev.joyson.aiworkbench.console.domain.SessionTokens
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI
import java.net.URLEncoder
import java.util.Base64

/**
 * 인가 서버의 엔드포인트를 HTTP 로 부른다. 같은 앱 안에 있어도 그렇다 — 인가 서버를 떼어 내면 [restClient] 의 주소만 바뀐다.
 *
 * 인가 서버에 하는 부탁은 셋이고, 모두 콘솔 클라이언트의 아이디 · 비밀값을 Basic 헤더에 실어 보낸다(기밀 클라이언트 인증).
 *
 * | 부탁 | 엔드포인트 | 보내는 것 |
 * |---|---|---|
 * | [exchange] 인가 코드 → 토큰 | 토큰 | `grant_type=authorization_code` · 코드 · PKCE 원문 |
 * | [refresh] 리프레시 토큰 → 새 토큰 | 토큰 | `grant_type=refresh_token` · 리프레시 토큰 |
 * | [revoke] 리프레시 토큰 폐기 | 폐기 | 리프레시 토큰 |
 *
 * 인가 엔드포인트는 서버가 부르지 않고 브라우저가 가는 곳이라 상대 경로로 둔다.
 * 인가 서버를 떼어 내도 같은 호스트에서 인가 경로만 옮기기로 했다(ADR 0005).
 * 경로는 인가 서버 메타데이터의 값과 같다. 다르면 콘솔 로그인 테스트가 깨진다.
 */
class HttpAuthorizationServer(
    /** 토큰 · 폐기 엔드포인트를 부르는 클라이언트. 서버끼리 부르는 주소를 갖는다. */
    private val restClient: RestClient,
    private val clientId: String,
    clientSecret: String,
    private val redirectUri: String,
) : AuthorizationServer {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 기밀 클라이언트의 인증(`client_secret_basic`). 아이디와 비밀값은 Basic 헤더에 넣기 전에 form 인코딩한다(RFC 6749 §2.3.1).
     * 서버가 꺼낸 값을 디코드하므로, 인코딩하지 않으면 `+` · `%` 가 든 비밀값이 다른 값으로 읽힌다.
     */
    private val basicAuthorization = "Basic " + Base64.getEncoder()
        .encodeToString("${formEncode(clientId)}:${formEncode(clientSecret)}".toByteArray())

    // ── 브라우저를 보낼 주소 ──────────────────────────────────────────────

    override fun authorizationRequestUri(attempt: LoginAttempt): URI =
        UriComponentsBuilder.fromPath(AUTHORIZATION_PATH)
            .queryParam("response_type", "code")
            .queryParam("client_id", clientId)
            .queryParam("redirect_uri", redirectUri)
            .queryParam("state", attempt.state)
            .queryParam("code_challenge", attempt.codeChallenge)
            .queryParam("code_challenge_method", "S256")
            .encode().build().toUri()

    // ── 인가 서버에 하는 부탁 셋 ─────────────────────────────────────────

    override fun exchange(code: String, codeVerifier: String): SessionTokens? {
        log.debug("인가 코드를 토큰으로 바꿔 달라고 한다")
        val reply = callTokenEndpoint(
            "grant_type" to "authorization_code",
            "code" to code,
            // 인가 요청에 실었던 값과 글자까지 같아야 한다.
            "redirect_uri" to redirectUri,
            // 인가 요청에는 해시(code_challenge)만 실었다. 여기서 원문을 내야 인가 서버가 같은 브라우저인지 확인한다.
            "code_verifier" to codeVerifier,
        )
        return tokensOf(reply)
    }

    override fun refresh(refreshToken: String): SessionTokens? {
        log.debug("리프레시 토큰으로 새 토큰을 달라고 한다")
        val reply = callTokenEndpoint(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
        )
        return tokensOf(reply)
    }

    override fun revoke(refreshToken: String) {
        log.debug("리프레시 토큰을 폐기해 달라고 한다")
        val reply = callRevocationEndpoint(
            "token" to refreshToken,
            "token_type_hint" to "refresh_token",
        )

        // 폐기 엔드포인트는 모르는 토큰에도 200 으로 답한다(RFC 7009 §2.2).
        // 그러니 200 이 아니면 토큰 문제가 아니라 비밀값이 틀렸거나 인가 서버의 문제다.
        if (!reply.isSuccess) {
            throw IllegalStateException("인가 서버가 폐기 요청에 ${reply.status} 로 답했다: ${reply.error}")
        }
        log.debug("폐기했다")
    }

    // ── 토큰 엔드포인트의 답 읽기 ─────────────────────────────────────────

    /**
     * 토큰 엔드포인트의 답을 세 갈래로 나눈다.
     *
     * - 성공 → 새 토큰 쌍
     * - `invalid_grant` → `null`. 이미 쓴 코드 · 회전된 리프레시 토큰 · 폐기된 토큰이다. 다시 로그인하면 된다.
     * - 그 밖 → 예외. 토큰이 아니라 비밀값이 틀렸거나 인가 서버의 문제다.
     */
    private fun tokensOf(reply: Reply): SessionTokens? {
        if (reply.isSuccess) {
            val body = checkNotNull(reply.tokens) { "인가 서버의 토큰 응답이 비어 있다" }
            // 콘솔 클라이언트는 리프레시 토큰을 받고 쓸 때마다 회전한다. 없으면 인가 서버의 클라이언트 등록이 다르다.
            val refreshToken = checkNotNull(body.refreshToken) { "인가 서버가 리프레시 토큰을 주지 않았다" }
            log.debug("새 토큰을 받았다 (접근 토큰 수명 {}초)", body.expiresIn)
            return SessionTokens(accessToken = body.accessToken, refreshToken = refreshToken, expiresIn = body.expiresIn)
        }

        if (reply.status == HttpStatus.BAD_REQUEST.value() && reply.error == INVALID_GRANT) {
            log.debug("인가 서버가 받아 주지 않았다 (invalid_grant) — 다시 로그인해야 한다")
            return null
        }

        throw IllegalStateException("인가 서버가 토큰 요청에 ${reply.status} 로 답했다: ${reply.error}")
    }

    // ── 전송 ─────────────────────────────────────────────────────────────

    /** 토큰 엔드포인트를 부른다. 성공하면 토큰 응답을 읽어 둔다. */
    private fun callTokenEndpoint(vararg params: Pair<String, String>): Reply =
        post(TOKEN_PATH, params).exchangeForRequiredValue { _, response ->
            if (response.statusCode.is2xxSuccessful) {
                Reply(response.statusCode.value(), tokens = response.bodyTo(TokenResponse::class.java))
            } else {
                Reply(response.statusCode.value(), error = errorOf(response))
            }
        }

    /** 폐기 엔드포인트를 부른다. 성공 응답에는 본문이 없다. */
    private fun callRevocationEndpoint(vararg params: Pair<String, String>): Reply =
        post(REVOCATION_PATH, params).exchangeForRequiredValue { _, response ->
            if (response.statusCode.is2xxSuccessful) {
                Reply(response.statusCode.value())
            } else {
                Reply(response.statusCode.value(), error = errorOf(response))
            }
        }

    /**
     * 인가 서버에 form 으로 POST 한다. 콘솔 클라이언트의 아이디 · 비밀값을 Basic 헤더에 싣는다.
     * 받은 응답은 위의 두 함수가 `exchange` 블록 안에서 읽는다 — 응답은 그 블록이 끝나면 닫힌다.
     */
    private fun post(path: String, params: Array<out Pair<String, String>>): RestClient.RequestHeadersSpec<*> {
        val form = LinkedMultiValueMap<String, String>()
        for ((name, value) in params) {
            form.add(name, value)
        }
        log.debug("인가 서버 {} 를 부른다", path)
        return restClient.post()
            .uri(path)
            .header(HttpHeaders.AUTHORIZATION, basicAuthorization)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(form)
    }

    /** 실패 응답의 `error` (RFC 6749 §5.2). 본문이 그 모양이 아니면 `null` 이다. */
    private fun errorOf(response: ConvertibleClientHttpResponse): String? =
        runCatching { response.bodyTo(TokenErrorResponse::class.java)?.error }.getOrNull()

    private fun formEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    companion object {
        const val AUTHORIZATION_PATH = "/oauth2/authorize"
        const val TOKEN_PATH = "/oauth2/token"
        const val REVOCATION_PATH = "/oauth2/revoke"

        private const val INVALID_GRANT = "invalid_grant"
    }
}

/**
 * 인가 서버가 한 답. 응답은 받은 자리에서만 읽을 수 있어서, 필요한 것을 이 값에 옮겨 담는다.
 *
 * 성공한 토큰 요청이면 [tokens] 가, 실패면 [error] 가 있다. 폐기 요청의 성공은 둘 다 없다.
 */
internal data class Reply(
    val status: Int,
    val tokens: TokenResponse? = null,
    val error: String? = null,
) {
    val isSuccess: Boolean
        get() = status in 200..299

    /** 토큰이 로그에 찍히지 않게 한다. */
    override fun toString(): String = "Reply(status=$status, error=$error)"
}

/** 토큰 응답(RFC 6749 §5.1) 중 콘솔이 쓰는 것. */
internal data class TokenResponse(
    @param:JsonProperty("access_token") val accessToken: String,
    @param:JsonProperty("refresh_token") val refreshToken: String?,
    @param:JsonProperty("expires_in") val expiresIn: Long,
) {
    /** 토큰이 로그에 찍히지 않게 한다. */
    override fun toString(): String = "TokenResponse(expiresIn=$expiresIn)"
}

/** 실패 응답(RFC 6749 §5.2) 중 콘솔이 쓰는 것. */
internal data class TokenErrorResponse(
    @param:JsonProperty("error") val error: String?,
)
