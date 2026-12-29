package dev.joyson.aiworkbench

import dev.joyson.aiworkbench.auth.AuthProperties
import dev.joyson.aiworkbench.authserver.config.SigningKey
import dev.joyson.aiworkbench.console.config.ConsoleProperties
import dev.joyson.aiworkbench.console.domain.AuthorizationServer
import dev.joyson.aiworkbench.console.infrastructure.HttpAuthorizationServer
import dev.joyson.aiworkbench.provider.ExternalApiAudioProvider
import dev.joyson.aiworkbench.provider.ExternalApiAudioRequest
import dev.joyson.aiworkbench.provider.ExternalApiAudioResponse
import dev.joyson.aiworkbench.provider.ExternalApiDecisionProvider
import dev.joyson.aiworkbench.provider.ExternalApiDecisionRequest
import dev.joyson.aiworkbench.provider.ExternalApiDecisionResponse
import dev.joyson.aiworkbench.provider.ExternalApiGenerateRequest
import dev.joyson.aiworkbench.provider.ExternalApiGenerateResponse
import dev.joyson.aiworkbench.provider.ExternalApiProvider
import dev.joyson.aiworkbench.provider.ExternalApiTextProvider
import dev.joyson.aiworkbench.provider.ExternalApiTextRequest
import dev.joyson.aiworkbench.provider.ExternalApiTextResponse
import dev.joyson.aiworkbench.provider.ReasoningEffort
import dev.joyson.aiworkbench.provider.StopReason
import dev.joyson.aiworkbench.storage.FileStorage
import dev.joyson.aiworkbench.storage.PartialContent
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.client.ClientHttpRequestFactory
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.client.MockMvcClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestOperations
import org.springframework.web.client.RestTemplate

/**
 * 통합 테스트가 공유하는 바깥 세계.
 *
 * 여기에 담는 것은 **모든 테스트가 같은 값으로 써도 되는 것들**이다.
 * 테스트마다 다르게 세우면 설정이 갈리고, 설정이 갈리면 스프링 컨텍스트가 하나 더 뜬다.
 *
 * 나중에 MQ·Redis 가 붙어도 자리는 여기다 — 컨테이너를 하나 더 여는 것으로 끝나고,
 * 테스트 쪽은 아무것도 바뀌지 않는다.
 */
@TestConfiguration(proxyBeanMethods = false)
class SharedTestConfig {

    /**
     * 테스트 환경에는 API 키가 없어 Provider 빈이 하나도 없다. 그러면 어떤 모델도 접수되지 않는다.
     *
     * 결과를 바꿔 가며 봐야 하는 테스트(워커 재시도 등)는 이 빈을 쓰지 않고 자기 것을 직접 만든다 —
     * 컨텍스트에 손대지 않으므로 컨텍스트가 늘지 않는다.
     */
    @Bean
    fun fakeProvider(): ExternalApiProvider = object : ExternalApiProvider {
        override val name = FAKE_PROVIDER
        override val models = setOf(FAKE_MODEL)
        override fun generate(model: String, request: ExternalApiGenerateRequest) =
            ExternalApiGenerateResponse(result = emptyList())
    }

    /** 글 생성도 같은 이유로 하나 둔다. 이미지 모델과 이름이 달라야 "종류가 맞지 않는 모델" 을 볼 수 있다. */
    @Bean
    fun fakeTextProvider(): ExternalApiTextProvider = object : ExternalApiTextProvider {
        override val name = FAKE_PROVIDER
        override val models = setOf(FAKE_TEXT_MODEL)

        /** 하나를 빼 둔다. 표현하지 못하는 effort 를 접수가 거르는지 보려면 빠진 값이 있어야 한다. */
        override fun efforts(model: String) = ReasoningEffort.entries.toSet() - UNEXPRESSIBLE_EFFORT

        /** 이미지와 오디오를 받는다. 받지 않는 형식을 접수가 거르는지 보려면 업로드가 허용하는 것 중 하나를 빼야 한다. */
        override fun inputTypes(model: String) = setOf("image/png", "audio/wav")
        override fun generateText(model: String, request: ExternalApiTextRequest) =
            ExternalApiTextResponse(text = "", stopReason = StopReason.COMPLETED)
    }

    /** 판정도 같은 이유로 하나 둔다. */
    @Bean
    fun fakeDecisionProvider(): ExternalApiDecisionProvider = object : ExternalApiDecisionProvider {
        override val name = FAKE_PROVIDER
        override val models = setOf(FAKE_DECISION_MODEL)
        override fun decide(model: String, request: ExternalApiDecisionRequest) =
            ExternalApiDecisionResponse(answers = emptyList())
    }

    /** TTS 도 같은 이유로 하나 둔다. 목소리는 [FAKE_VOICE] 하나만 안다. */
    @Bean
    fun fakeAudioProvider(): ExternalApiAudioProvider = object : ExternalApiAudioProvider {
        override val name = FAKE_PROVIDER
        override val models = setOf(FAKE_AUDIO_MODEL)
        override fun voices(model: String) = if (supports(model)) setOf(FAKE_VOICE) else emptySet()
        override fun generateAudio(model: String, request: ExternalApiAudioRequest) =
            ExternalApiAudioResponse(audio = byteArrayOf(1, 2, 3), mimeType = "audio/wav", durationSeconds = 1.0)
    }

    /**
     * 콘솔 백엔드는 인가 서버를 HTTP 로 부른다. 테스트는 포트를 열지 않으므로 같은 컨텍스트의 MockMvc 로 보낸다 —
     * 요청은 인가 서버의 필터 체인을 실제로 지나고, 테스트의 트랜잭션 안에서 돈다.
     */
    @Bean
    @Primary
    fun authorizationServerOverMockMvc(mockMvc: ObjectProvider<MockMvc>, properties: ConsoleProperties): AuthorizationServer {
        val restClient = RestClient.builder()
            .baseUrl(properties.authorizationServerUri)
            .requestFactory(overMockMvc(mockMvc))
            .build()
        return HttpAuthorizationServer(restClient, properties.client.id, properties.client.secret, properties.client.redirectUri)
    }

    /** API 가 공개키(JWKS)를 받는 요청도 같은 이유로 MockMvc 로 보낸다. 인가 서버의 JWKS 엔드포인트를 실제로 지난다. */
    @Bean
    @Primary
    fun jwkSetClientOverMockMvc(mockMvc: ObjectProvider<MockMvc>): RestOperations = RestTemplate(overMockMvc(mockMvc))

    /** API 테스트가 쓰는 접근 토큰. 인가 서버와 같은 키로 서명한다. */
    @Bean
    fun testAccessTokens(signingKey: SigningKey, auth: AuthProperties): TestAccessTokens =
        TestAccessTokens(signingKey, issuer = auth.issuer, audience = auth.audience)

    /** MockMvc 는 컨텍스트가 다 뜬 뒤에 만들어지므로 요청할 때 꺼낸다. */
    private fun overMockMvc(mockMvc: ObjectProvider<MockMvc>) = ClientHttpRequestFactory { uri, method ->
        MockMvcClientHttpRequestFactory(mockMvc.getObject()).createRequest(uri, method)
    }

    /** 테스트가 실제 디스크에 파일을 남기지 않게 한다. */
    @Bean
    @Primary
    fun inMemoryFileStorage(): FileStorage = object : FileStorage {
        private val written = mutableMapOf<String, ByteArray>()
        override fun put(key: String, content: ByteArray, contentType: String) {
            written[key] = content
        }

        override fun read(key: String): ByteArray? = written[key]

        override fun readRange(key: String, range: LongRange): PartialContent? =
            written[key]?.let {
                val start = minOf(range.first, it.size.toLong()).toInt()
                val end = minOf(range.last + 1, it.size.toLong()).toInt()
                PartialContent(it.copyOfRange(start, end), it.size.toLong())
            }

        override fun delete(key: String) {
            written.remove(key)
        }
    }

    companion object {
        const val FAKE_PROVIDER = "fake"
        const val FAKE_MODEL = "fake-model"
        const val FAKE_TEXT_MODEL = "fake-text-model"

        /** [fakeTextProvider] 가 표현하지 못하는 effort. */
        val UNEXPRESSIBLE_EFFORT = ReasoningEffort.MAX
        const val FAKE_DECISION_MODEL = "fake-decision-model"
        const val FAKE_AUDIO_MODEL = "fake-audio-model"
        const val FAKE_VOICE = "Kore"
    }
}
