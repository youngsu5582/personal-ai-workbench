package dev.joyson.aiworkbench.generation.domain

import dev.joyson.aiworkbench.generation.domain.option.AspectRatio
import dev.joyson.aiworkbench.generation.domain.option.AudioGenerateOption
import dev.joyson.aiworkbench.generation.domain.option.DecisionChoice
import dev.joyson.aiworkbench.generation.domain.option.DecisionEvidence
import dev.joyson.aiworkbench.generation.domain.option.DecisionOption
import dev.joyson.aiworkbench.generation.domain.option.DecisionQuestion
import dev.joyson.aiworkbench.generation.domain.option.FileSource
import dev.joyson.aiworkbench.generation.domain.option.GenerationOption
import dev.joyson.aiworkbench.generation.domain.option.ImageOption
import dev.joyson.aiworkbench.generation.domain.option.ImageSize
import dev.joyson.aiworkbench.generation.domain.option.Resolution
import dev.joyson.aiworkbench.generation.domain.option.TextGenerateOption
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import tools.jackson.module.kotlin.jacksonObjectMapper
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemplateSpecTest {

    private val reference = FileSource.Uploaded("a".repeat(64))
    private val photo = FileSource.Uploaded("b".repeat(64))
    private val size = ImageSize.ByRatio(AspectRatio.SIXTEEN_NINE, Resolution.ONE_K)

    private fun template(option: GenerationOption, inputFileCount: Int = 0) = TemplateSpec(option, inputFileCount)

    @Test
    fun `글 생성은 지시문과 프롬프트의 변수를 처음 나온 순서로 모으고 같은 이름은 한 값으로 채운다`() {
        val template = template(TextGenerateOption(instructions = "너는 {{role}}이다. {{role}}처럼 {{tone}} 답한다", prompt = "{{request}}"))

        assertEquals(listOf("role", "tone", "request"), template.variables.toList())
        val filled = assertIs<TextGenerateOption>(template.fill(mapOf("role" to "편집자", "tone" to "담백하게", "request" to "요약해"), emptyList()))
        assertEquals("너는 편집자이다. 편집자처럼 담백하게 답한다", filled.instructions)
        assertEquals("요약해", filled.prompt)
    }

    @Test
    fun `이미지 생성은 고정 참조를 유지하고 프롬프트만 채운다`() {
        val template = template(ImageOption(prompt = "이 글로 썸네일을 만들어라.\n{{content}}", size = size, sources = listOf(reference)))

        val filled = assertIs<ImageOption>(template.fill(mapOf("content" to "글 본문"), emptyList()))
        assertEquals("이 글로 썸네일을 만들어라.\n글 본문", filled.prompt)
        assertEquals(listOf(reference), filled.sources)
        assertEquals(size, filled.size)
    }

    @Test
    fun `이미지 생성은 실행 때 받은 이미지를 참조로 붙인다`() {
        val template = template(ImageOption(prompt = "입력한 이미지의 스타일을 바꿔라. {{style}}", size = size), inputFileCount = 1)

        val filled = assertIs<ImageOption>(template.fill(mapOf("style" to "수채화"), listOf(photo)))
        assertEquals(listOf(photo), filled.sources)
    }

    @Test
    fun `고정 참조와 입력 이미지가 합쳐 상한을 넘는 템플릿은 만들 수 없다`() {
        assertFailsWith<IllegalArgumentException> {
            template(ImageOption(prompt = "섞어라", size = size, sources = listOf(reference)), inputFileCount = 1)
        }
    }

    /** STT 템플릿이 이것이다 — 실행마다 다른 오디오를 받아 첨부 뒤에 붙인다. */
    @Test
    fun `글 생성은 실행 때 받은 파일을 첨부로 붙인다`() {
        val template = template(TextGenerateOption(prompt = "들리는 그대로 받아 써"), inputFileCount = 1)

        assertEquals(listOf<FileSource>(photo), assertIs<TextGenerateOption>(template.fill(emptyMap(), listOf(photo))).attachments)
    }

    @Test
    fun `글 생성은 고정 첨부와 실행 파일을 합쳐 상한을 넘을 수 없다`() {
        assertFailsWith<IllegalArgumentException> {
            template(TextGenerateOption(prompt = "요약해", attachments = listOf(reference)), inputFileCount = 1)
        }
        assertFailsWith<IllegalArgumentException> { template(TextGenerateOption(prompt = "요약해"), inputFileCount = 2) }
    }

    /** 저장된 행의 계약이다. 실행 때 받는 것이 이미지뿐이던 때의 행은 옛 이름으로 적혀 있다. */
    @Test
    fun `옛 이름 inputImageCount 로 적힌 명세도 읽고 새 이름으로 쓴다`() {
        val mapper = jacksonObjectMapper()
        val old = mapper.readValue("""{"option":{"type":"image-generate","prompt":"p","size":{"type":"ratio","ratio":"1:1","resolution":"1k"}},"inputImageCount":1}""", TemplateSpec::class.java)

        assertEquals(1, old.inputFileCount)
        val json = mapper.writeValueAsString(old)
        assertTrue("\"inputFileCount\":1" in json, json)
        assertFalse("inputImageCount" in json, json)
    }

    /** 목소리는 고르는 값이라 변수 자리가 아니다. 글 → 말투 순서로 모은다. */
    @Test
    fun `TTS 는 글과 말투의 변수를 채우고 목소리는 그대로 둔다`() {
        val spec = template(AudioGenerateOption(text = "{{question}}", voice = "Kore", style = "{{tone}} 말투로"))

        assertEquals(listOf("question", "tone"), spec.variables.toList())
        assertEquals(
            AudioGenerateOption(text = "동시성은 어떻게 막으셨나요?", voice = "Kore", style = "차분한 말투로"),
            spec.fill(mapOf("question" to "동시성은 어떻게 막으셨나요?", "tone" to "차분한"), emptyList()),
        )
    }

    @Test
    fun `TTS 는 실행 때 파일을 받지 않는다`() {
        assertFailsWith<IllegalArgumentException> { template(AudioGenerateOption(text = "{{text}}", voice = "Kore"), inputFileCount = 1) }
    }

    @Test
    fun `판정은 근거 글과 질문 설명을 채우고 이름과 선택지 값은 그대로 둔다`() {
        val template = template(
            DecisionOption(
                input = listOf(DecisionEvidence.Text("{{review}}")),
                questions = listOf(
                    DecisionQuestion.Choice(
                        name = "tone_{{x}}",
                        instructions = "{{policy}} 기준으로 고른다",
                        choices = listOf(DecisionChoice("ok_{{x}}", "{{policy}} 를 지킨다"), DecisionChoice("bad", "어긴다")),
                    ),
                ),
            ),
            inputFileCount = 1,
        )

        assertEquals(listOf("review", "policy"), template.variables.toList())
        val filled = assertIs<DecisionOption>(template.fill(mapOf("review" to "좋아요", "policy" to "운영 정책"), listOf(photo)))
        val question = assertIs<DecisionQuestion.Choice>(filled.questions.single())
        assertEquals("tone_{{x}}", question.name)
        assertEquals("운영 정책 기준으로 고른다", question.instructions)
        assertEquals(listOf("ok_{{x}}", "bad"), question.choices.map { it.value })
        assertEquals("운영 정책 를 지킨다", question.choices.first().description)
        // 실행 때 받은 이미지는 템플릿의 근거 뒤에 온다. 순서가 곧 모델이 읽는 순서다.
        assertEquals(listOf(DecisionEvidence.Text("좋아요"), DecisionEvidence.Image(photo)), filled.input)
    }

    @Test
    fun `변수 키와 실행 파일 수는 정확히 맞아야 한다`() {
        val template = template(ImageOption(prompt = "{{style}}", size = size), inputFileCount = 1)

        assertFailsWith<IllegalArgumentException> { template.fill(emptyMap(), listOf(photo)) }
        assertFailsWith<IllegalArgumentException> { template.fill(mapOf("style" to "수채화", "extra" to "값"), listOf(photo)) }
        assertFailsWith<IllegalArgumentException> { template.fill(mapOf("style" to "수채화"), emptyList()) }
        assertFailsWith<IllegalArgumentException> { template.fill(mapOf("style" to "수채화"), listOf(photo, photo)) }
    }

    @Test
    fun `값 안의 변수 표기는 다시 치환하지 않는다`() {
        val template = template(TextGenerateOption(prompt = "{{a}} {{b}}"))

        val filled = assertIs<TextGenerateOption>(template.fill(mapOf("a" to "{{b}}", "b" to "둘"), emptyList()))
        assertEquals("{{b}} 둘", filled.prompt)
    }

    @Test
    fun `치환 결과가 옵션 규칙을 어기면 거절한다`() {
        val template = template(TextGenerateOption(instructions = "{{tone}}", prompt = "{{request}}"))

        assertFailsWith<IllegalArgumentException> { template.fill(mapOf("tone" to "", "request" to "요약해"), emptyList()) }
        assertFailsWith<IllegalArgumentException> { template.fill(mapOf("tone" to "담백하게", "request" to " "), emptyList()) }
    }

    @Test
    fun `기본 모델은 비어 있을 수 없고 저장 표기에 계산 값이 들어가지 않는다`() {
        assertFailsWith<IllegalArgumentException> { TemplateSpec(TextGenerateOption(prompt = "요약해"), model = " ") }
        val spec = TemplateSpec(TextGenerateOption(prompt = "{{request}}"), model = "text-model")
        assertEquals(setOf("request"), spec.variables)
        assertEquals("text-model", spec.model)
    }

    @Test
    fun `작업 이름은 옵션의 변수로 채우고 한 줄로 줄인다`() {
        val spec = TemplateSpec(TextGenerateOption(prompt = "{{title}}\n{{content}}"), jobName = "메타데이터 · {{title}}")

        assertEquals("메타데이터 · TLS 는 어떻게 HTTPS 를 지키나", spec.jobNameOf(mapOf("title" to "TLS 는\n  어떻게 HTTPS 를 지키나", "content" to "본문")))
        assertEquals(null, TemplateSpec(TextGenerateOption(prompt = "{{title}}")).jobNameOf(mapOf("title" to "제목")))
    }

    @Test
    fun `작업 이름이 길면 잘라 표시하고 채운 결과가 비면 없는 것으로 본다`() {
        val spec = TemplateSpec(TextGenerateOption(prompt = "{{title}}"), jobName = "{{title}}")

        val long = assertNotNull(spec.jobNameOf(mapOf("title" to "가".repeat(150))))
        assertEquals(TemplateSpec.MAX_JOB_NAME_LENGTH + 1, long.length)
        assertTrue(long.endsWith("…"))
        assertEquals(null, spec.jobNameOf(mapOf("title" to "  ")))
    }

    @Test
    fun `작업 이름에는 옵션에 없는 변수와 빈 틀을 쓸 수 없다`() {
        assertFailsWith<IllegalArgumentException> { TemplateSpec(TextGenerateOption(prompt = "{{title}}"), jobName = "{{slug}}") }
        assertFailsWith<IllegalArgumentException> { TemplateSpec(TextGenerateOption(prompt = "요약해"), jobName = " ") }
    }

    @Test
    fun `템플릿의 종류는 명세를 바꿔도 바뀌지 않는다`() {
        val stored = GenerationTemplate(ownerUserUuid = UUID.randomUUID(), workspaceUuid = UUID.randomUUID(), name = "템플릿",
            spec = TemplateSpec(TextGenerateOption(prompt = "요약해")))

        assertFailsWith<IllegalArgumentException> { stored.replace("변경", TemplateSpec(ImageOption(prompt = "그려라", size = size))) }
        stored.replace("변경", TemplateSpec(TextGenerateOption(prompt = "번역해"), model = "text-model"))
        assertEquals("변경", stored.name)
        assertEquals("text-model", stored.spec.model)
    }
}
