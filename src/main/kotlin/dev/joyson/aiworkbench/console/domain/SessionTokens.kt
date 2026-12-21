package dev.joyson.aiworkbench.console.domain

/**
 * 인가 서버가 콘솔에 내준 토큰 한 쌍.
 *
 * 리프레시 토큰은 HttpOnly 쿠키로 가고, 접근 토큰은 갱신 응답의 본문으로 브라우저 메모리에 간다.
 * 회전하므로 리프레시 토큰은 받을 때마다 새 값이다.
 */
data class SessionTokens(
    val accessToken: String,
    val refreshToken: String,
    /** 접근 토큰이 만료되기까지 남은 초. */
    val expiresIn: Long,
) {
    override fun toString(): String = "SessionTokens(expiresIn=$expiresIn)"
}
