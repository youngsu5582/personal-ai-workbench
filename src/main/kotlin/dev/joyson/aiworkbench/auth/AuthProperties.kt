package dev.joyson.aiworkbench.auth

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "workbench.auth")
data class AuthProperties(
    /** API 가 받는 접근 토큰의 iss. 인가 서버의 발급자와 같다. Google 의 issuer 와 헷갈리면 안 된다 — 이건 내 서비스다. */
    val issuer: String = "https://workbench.local",
    /** 내 API 를 가리키는 audience. 다른 용도의 토큰이 흘러들어오는 걸 막는다. */
    val audience: String = "workbench-api",
    /**
     * 접근 토큰의 서명을 검증할 공개키(JWKS)를 받는 주소. 서버끼리 부르는 주소라 브라우저가 닿는 공개 주소와 다르다.
     * 같은 앱이면 자기 포트다. 인가 서버를 떼어 내면 이 값만 바뀐다.
     */
    val jwkSetUri: String,
    /**
     * 로그인을 허용할 이메일. 비어 있으면 전체 허용(로컬 개발 전용).
     * 외부에 노출한다면 반드시 채운다 — 아니면 구글 계정 아무나 내 Provider 크레딧을 쓴다.
     */
    val allowedEmails: List<String> = emptyList(),
)
