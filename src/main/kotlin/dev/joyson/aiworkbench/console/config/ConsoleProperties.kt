package dev.joyson.aiworkbench.console.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 콘솔 백엔드의 설정. 무엇에 대한 값인지 묶음으로 나눈다 — 콘솔 백엔드에 일이 늘면 묶음을 더한다.
 *
 * 같은 앱일 때는 설정에서 인가 서버와 `auth` 의 값을 가리켜 두 쪽이 갈라지지 않게 한다.
 */
@ConfigurationProperties(prefix = "workbench.console")
data class ConsoleProperties(
    /** 인가 서버에 등록된 콘솔 클라이언트. 인가 서버 쪽 등록(`authserver.console`)과 같은 값이어야 한다. */
    val client: Client,
    /**
     * 토큰 · 폐기 엔드포인트를 부르는 주소. 서버끼리 부르는 주소라 브라우저가 닿는 공개 주소와 다르다.
     * 같은 앱이면 자기 포트다 — 공개 주소로 부르면 바깥 입구를 한 바퀴 돌아 들어온다.
     */
    val authorizationServerUri: String,
    /** 리프레시 토큰을 담아 브라우저에 두는 쿠키. */
    val refreshCookie: Cookie,
) {
    data class Client(
        val id: String = "workbench-console",
        /** 토큰 · 폐기 엔드포인트에 내는 비밀값. */
        val secret: String,
        /** 인가 코드를 돌려받을 주소. 인가 요청과 토큰 교환에 같은 값을 낸다. */
        val redirectUri: String,
    )

    data class Cookie(
        /**
         * 쿠키의 수명. 리프레시 토큰의 수명과 같게 둔다.
         * 짧으면 살아 있는 토큰을 두고 다시 로그인하게 되고, 길면 쓸 수 없는 토큰을 들고 다닌다.
         */
        val ttl: Duration,
        /** 운영에서는 반드시 true (HTTPS 전용 쿠키). localhost 는 http 라 false 로 둔다. */
        val secure: Boolean,
    )
}
