package dev.joyson.aiworkbench.console.domain

import java.net.URI

/**
 * 콘솔 백엔드가 OAuth 클라이언트로서 부르는 인가 서버.
 *
 * 받아 주지 않은 토큰(이미 쓴 코드 · 회전된 리프레시 토큰 · 폐기된 토큰 — `invalid_grant`)은 예외가 아니라 `null` 이다.
 * 그때 무엇을 할지(다시 로그인)는 부르는 쪽이 정한다.
 * 비밀값이 틀렸거나 인가 서버가 답하지 않는 것은 설정 · 운영의 문제라 예외로 올린다.
 */
interface AuthorizationServer {

    /** 브라우저를 보낼 인가 요청의 주소. code_challenge 와 state 를 싣는다. */
    fun authorizationRequestUri(attempt: LoginAttempt): URI

    /** 인가 코드를 토큰으로 바꾼다. 인가 요청에 실은 challenge 의 원문을 함께 낸다. */
    fun exchange(code: String, codeVerifier: String): SessionTokens?

    /** 리프레시 토큰으로 새 토큰 쌍을 받는다. 낸 리프레시 토큰은 그 뒤로 쓸 수 없다. */
    fun refresh(refreshToken: String): SessionTokens?

    /** 리프레시 토큰을 폐기한다 (RFC 7009). 이미 쓸 수 없는 토큰이어도 성공으로 끝난다. */
    fun revoke(refreshToken: String)
}
