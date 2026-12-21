package dev.joyson.aiworkbench.console.domain

import java.io.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 인가 요청 하나를 시작할 때 만드는 두 난수. 콜백이 올 때까지 그 브라우저의 세션에 둔다.
 *
 * - [state]: 콜백이 이 브라우저가 시작한 인가 요청의 응답인지 가린다. 남이 시작한 인가의 코드를 이 브라우저에 밀어 넣는 것을 막는다.
 * - [codeVerifier]: PKCE 의 원문. 인가 요청에는 해시([codeChallenge])만 싣고, 토큰 교환에서 원문을 낸다.
 *   인가 코드가 가로채여도 원문을 모르면 토큰으로 바꿀 수 없다.
 *
 * 세션에 두므로 직렬화할 수 있어야 한다.
 */
data class LoginAttempt(val state: String, val codeVerifier: String) : Serializable {

    /** S256 — 원문의 SHA-256 을 패딩 없는 base64url 로 적는다 (RFC 7636 §4.2). */
    val codeChallenge: String
        get() = BASE64_URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray()))

    /** 콜백이 가져온 state 가 이 시도의 것인지. 비교에 걸린 시간으로 값을 알아내지 못하게 고정 시간에 비교한다. */
    fun matches(state: String?): Boolean =
        state != null && MessageDigest.isEqual(this.state.toByteArray(), state.toByteArray())

    /** 값이 로그에 찍히지 않게 한다. 둘 다 콜백이 오기 전까지 이 브라우저만 알아야 하는 값이다. */
    override fun toString(): String = "LoginAttempt(***)"

    companion object {
        fun start(): LoginAttempt = LoginAttempt(state = random(), codeVerifier = random())

        /** 32바이트를 base64url 로 적으면 43자다. RFC 7636 이 code_verifier 에 요구하는 최소 길이가 43자다. */
        private fun random(): String = BASE64_URL.encodeToString(ByteArray(RANDOM_BYTES).also(RANDOM::nextBytes))

        private const val RANDOM_BYTES = 32
        private val RANDOM = SecureRandom()
        private val BASE64_URL = Base64.getUrlEncoder().withoutPadding()
    }
}
