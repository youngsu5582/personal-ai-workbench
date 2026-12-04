package dev.joyson.aiworkbench.generation.application

import dev.joyson.aiworkbench.generation.domain.GeneratedFileRepository
import dev.joyson.aiworkbench.generation.domain.GeneratedDecisionRepository
import dev.joyson.aiworkbench.generation.domain.GeneratedTextRepository
import dev.joyson.aiworkbench.generation.domain.GenerationJob
import dev.joyson.aiworkbench.generation.domain.GenerationJobFinder
import dev.joyson.aiworkbench.generation.domain.GenerationJobProgress
import dev.joyson.aiworkbench.generation.domain.GenerationJobRepository
import dev.joyson.aiworkbench.generation.domain.GenerationJobTaskRepository
import dev.joyson.aiworkbench.generation.domain.GenerationTemplateRepository
import dev.joyson.aiworkbench.generation.domain.JobFilter
import dev.joyson.aiworkbench.generation.domain.option.AudioGenerateOption
import dev.joyson.aiworkbench.generation.domain.option.DecisionOption
import dev.joyson.aiworkbench.generation.domain.option.Effort
import dev.joyson.aiworkbench.generation.domain.option.GenerationOption
import dev.joyson.aiworkbench.generation.domain.option.ImageOption
import dev.joyson.aiworkbench.generation.domain.option.TextGenerateOption
import dev.joyson.aiworkbench.generation.domain.option.fileSources
import dev.joyson.aiworkbench.provider.ExternalApiAudioProvider
import dev.joyson.aiworkbench.provider.ExternalApiTextProvider
import dev.joyson.aiworkbench.provider.ProviderRegistry
import dev.joyson.aiworkbench.storage.PresignedUrlIssuer
import org.springframework.stereotype.Service
import org.springframework.data.domain.PageRequest
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Job 의 유스케이스 — 접수와 조회.
 *
 * 접수를 [GenerationJobWriter] 와 나눠 둔 이유는 책임이 다르기 때문이다.
 * 쓰기는 "어떻게 저장하나" 고 여기는 **"받아도 되는 요청인가"** 다.
 * 앞으로 늘어날 규칙(크레딧 차감, 요금제별 한도)이 갈 곳도 여기지 쓰기 쪽이 아니다.
 */
@Service
class GenerationJobService(
    private val generationJobWriter: GenerationJobWriter,
    private val providerRegistry: ProviderRegistry,
    private val fileSourceResolver: FileSourceResolver,
    private val generationJobRepository: GenerationJobRepository,
    private val generationJobFinder: GenerationJobFinder,
    private val generationJobTaskRepository: GenerationJobTaskRepository,
    private val generationTemplateRepository: GenerationTemplateRepository,
    private val generatedFileRepository: GeneratedFileRepository,
    private val generatedTextRepository: GeneratedTextRepository,
    private val generatedDecisionRepository: GeneratedDecisionRepository,
    /**
     * 보관소가 주소에 서명할 수 있을 때만 있다. 없으면 목록의 `previewUrl` 이 전부 `null` 이고,
     * 받는 쪽은 web 이 만드는 우리 경로로 폴백한다.
     */
    private val presignedUrlIssuer: PresignedUrlIssuer?,
) {

    /**
     * 선택한 서비스의 작업을 [filter] 로 걸러 최신 접수순으로 조회한다. 항목은 [findOwned] 와 같은 모양이다 —
     * 요청 · 입력 파일 · 결과물을 함께 담아, 받는 쪽이 항목마다 상세를 다시 묻지 않는다.
     */
    @Transactional(readOnly = true)
    fun listOwned(workspaceUuid: UUID, page: Int, size: Int, filter: JobFilter = JobFilter()): JobListView {
        val ids = generationJobFinder.findAllOwned(workspaceUuid, filter, PageRequest.of(page, size))
        val jobs = generationJobRepository.findAllByIdIn(ids.content).associateBy { it.id }
        return JobListView(items = assemble(ids.content.mapNotNull { jobs[it] }, workspaceUuid), hasNext = ids.hasNext())
    }

    /**
     * 생성 요청을 접수한다 — 받아들일지 판단하고, 받아들이기로 했으면 기록을 만든다.
     *
     * 검증이 기록보다 먼저다. 공짜로 막을 수 있는 것을 먼저 막아야
     * 나중에 크레딧을 깎게 됐을 때 환불할 일이 안 생긴다.
     *
     * 컨트롤러가 아니라 여기서 확인하는 이유: 호출 경로가 늘어나면(배치 등록·재실행)
     * 호출자마다 같은 검사를 기억해야 하고, 한 곳만 빠뜨려도 조용히 통과한다.
     *
     * 트랜잭션은 기록([GenerationJobWriter.create])만 감싼다. 입력 확인이 보관소를 읽을 수 있어서,
     * 여기에 걸면 그 왕복 동안 커넥션을 붙잡는다. 나중에 크레딧을 깎게 되면 차감도 기록과 같은
     * 트랜잭션에 들어가야 한다 — 한쪽만 되면 크레딧은 빠졌는데 작업이 없는 상태가 생긴다.
     */
    fun submit(ownerUuid: UUID, workspaceUuid: UUID, command: GenerationCommand): GenerationJobView {
        requireSupported(command.option, command.model)
        requireOwnedSources(workspaceUuid, command.option, command.model)

        return generationJobWriter.create(ownerUuid, workspaceUuid, command)
    }

    /**
     * 자기 Job 을 읽는다. 남의 것이면 **없는 것과 같게** 돌려준다.
     *
     * 소유자가 아닐 때 403 을 주면 "그 uuid 는 존재한다" 는 사실이 새어 나간다.
     * 찾지 못한 것을 예외가 아니라 `null` 로 돌려주는 이유는 호출 지점마다 처리가 갈리기 때문이다.
     */
    @Transactional(readOnly = true)
    fun findOwned(uuid: UUID, workspaceUuid: UUID): GenerationJobView? {
        val job = generationJobRepository.findByUuid(uuid)
            ?.takeIf { it.isOwnedBy(workspaceUuid) }
            ?: return null

        return assemble(listOf(job), workspaceUuid).single()
    }

    /**
     * Job 들에 Task · 결과물 · 입력 파일을 붙인다. 모두 **종류마다 한 번씩** 묻는다 —
     * Job 이나 Task 마다 묻으면 목록 한 페이지에 쿼리가 수십 개가 된다.
     *
     * Task 는 Job 당 최대 MAX_TASK_COUNT 개라 그대로 가져와 센다.
     * 집계 쿼리를 따로 두면 쿼리는 하나 줄지만, 같은 결과에서 파일 목록을 만들 수 없다.
     */
    private fun assemble(jobs: List<GenerationJob>, workspaceUuid: UUID): List<GenerationJobView> {
        if (jobs.isEmpty()) return emptyList()

        val tasks = generationJobTaskRepository.findAllByJobIdInOrderBySequence(jobs.mapNotNull { it.id })
        val tasksByJobId = tasks.groupBy { it.jobId }

        val taskIds = tasks.mapNotNull { it.id }
        val filesByTaskId = generatedFileRepository.findAllByTaskIdIn(taskIds).groupBy { it.taskId }
        // 종류로 가려 한쪽만 묻지 않는다. 쿼리 하나를 아끼려고 종류마다 분기를 두면, 종류가 늘 때 고칠 곳이 하나 더 생긴다.
        val textsByTaskId = generatedTextRepository.findAllByTaskIdIn(taskIds).groupBy { it.taskId }
        val decisionsByTaskId = generatedDecisionRepository.findAllByTaskIdIn(taskIds).groupBy { it.taskId }

        // 템플릿 이름은 작업에 남기지 않고 지금의 이름을 읽는다. 지운 템플릿은 찾지 못해 이름이 비어 있다.
        val templateUuids = jobs.mapNotNull { it.templateUuid }.distinct()
        val templateNames = if (templateUuids.isEmpty()) emptyMap() else generationTemplateRepository
            .findAllByUuidInAndWorkspaceUuid(templateUuids, workspaceUuid)
            .associate { it.uuid to it.name }

        val sources = jobs.flatMap { it.option.fileSources() }
        val previewUrls = fileSourceResolver.issuePreviewUrls(sources, workspaceUuid)
        val mimeTypes = fileSourceResolver.mimeTypesOf(sources, workspaceUuid)

        return jobs.map { job ->
            val jobTasks = tasksByJobId[job.id].orEmpty()
            job.toView(
                progress = GenerationJobProgress.of(job.taskCount, jobTasks),
                tasks = jobTasks.map {
                    it.toView(
                        filesByTaskId[it.id].orEmpty(),
                        presignedUrlIssuer,
                        textsByTaskId[it.id].orEmpty(),
                        decisionsByTaskId[it.id].orEmpty(),
                    )
                },
                inputs = job.option.fileSources().map { InputFileView(it, previewUrls[it]?.toString(), mimeTypes[it]) },
                templateName = job.templateUuid?.let { templateNames[it] },
            )
        }
    }

    /**
     * 이 모델이 이 옵션을 다룰 수 있는지 본다. 종류를 못 하면 [UnsupportedModelException],
     * 글의 effort 를 Provider 가 표현하지 못하면 [UnsupportedEffortException], TTS 의 목소리를 모르면 [UnsupportedVoiceException] 이다.
     *
     * 종류마다 따로 묻는다. 모델을 아는 Provider 가 있어도 그 모델이 이 종류의 일을 못 하면 다룰 곳이 없는 것이다.
     * 템플릿이 기본 모델을 저장할 때도 같은 규칙으로 묻는다.
     */
    fun requireSupported(option: GenerationOption, model: String) {
        val supported = when (option) {
            is ImageOption -> providerRegistry.find(model) != null
            is TextGenerateOption -> providerRegistry.findText(model)
                ?.also { requireExpressibleEffort(it, model, option) } != null
            is DecisionOption -> providerRegistry.findDecision(model) != null
            is AudioGenerateOption -> providerRegistry.findAudio(model)
                ?.also { requireKnownVoice(it, model, option) } != null
        }
        if (!supported) throw UnsupportedModelException(model, providerRegistry.availableNames)
    }

    /**
     * 이 모델에 이 effort 를 보낼 수 있는지 Provider 에게 묻는다. 주지 않았으면 볼 것이 없다.
     *
     * 접수하면 Task 마다 부르기도 전에 같은 이유로 실패한다. 결정적인 실패라 공짜로 막을 수 있을 때 막는다.
     * Provider 가 좁히지 않은 값을 모델이 거절하는 것은 여기서 보지 않는다([dev.joyson.aiworkbench.generation.domain.option.Effort]).
     */
    private fun requireExpressibleEffort(provider: ExternalApiTextProvider, model: String, option: TextGenerateOption) {
        val effort = option.effort ?: return
        val efforts = provider.efforts(model)
        if (ProviderRequestMapper.effortOf(effort) in efforts) return

        throw UnsupportedEffortException(
            model = model,
            effort = effort.value,
            available = Effort.entries.filter { ProviderRequestMapper.effortOf(it) in efforts }.map { it.value },
        )
    }

    /**
     * 이 모델이 이 목소리를 쓸 수 있는지 Provider 에게 묻는다. [requireExpressibleEffort] 와 같은 이유로 접수에서 막는다.
     * 받는 이름을 정렬해 담는다 — 응답이 매번 같은 순서여야 받는 쪽이 비교할 수 있다.
     */
    private fun requireKnownVoice(provider: ExternalApiAudioProvider, model: String, option: AudioGenerateOption) {
        val voices = provider.voices(model)
        if (option.voice in voices) return

        throw UnsupportedVoiceException(model = model, voice = option.voice, available = voices.sorted())
    }

    /**
     * 참조로 지목한 파일이 실제로 있고 내 것인지, 그리고 이 요청이 받는 형식인지 본다. 참조가 없으면 볼 것이 없다.
     *
     * 받는 형식은 작업 종류가 정한다. 이미지 편집 · 판정은 이미지고, 글 생성은 모델을 다루는 Provider 가 답한다.
     * [requireSupported] 를 먼저 통과하므로 보통 글 생성의 Provider 는 있다([acceptedTypes] 참고).
     *
     * 여기서 막지 않으면 202 로 접수된 뒤 몇 분 지나 Task 실패로만 드러난다.
     * 그 실패는 결정적이라 다시 해도 같고, 큐 자리만 태운다.
     *
     * 결과물은 메타 행만 보고, 올린 파일은 처음 참조될 때 앞부분을 읽어 판정한다.
     * 그래서 이 검사는 트랜잭션 밖에서 한다.
     *
     * 장수 제한은 여기서 다시 보지 않는다 — 옵션 생성자가 이미 막았고, 거기서 걸리면 400 이다.
     */
    private fun requireOwnedSources(workspaceUuid: UUID, option: GenerationOption, model: String) {
        val accepted = acceptedTypes(option, model)
        option.fileSources().firstOrNull { fileSourceResolver.mimeTypeOf(it, workspaceUuid) !in accepted }
            ?.let { throw UnknownFileSourceException(it.sha256) }
    }

    /**
     * Provider 가 그 사이 사라졌으면 받는 형식이 없는 것으로 본다. 첨부가 있으면 같은 400 이고, 없으면 거를 것이 없다.
     * [requireSupported] 가 바로 앞에서 확인하므로 거의 없는 일이지만, 설정이 바뀌는 순간에 500 이 되게 두지 않는다.
     */
    private fun acceptedTypes(option: GenerationOption, model: String): Set<String> = when (option) {
        is ImageOption, is DecisionOption -> IMAGE_TYPES
        is TextGenerateOption -> providerRegistry.findText(model)?.inputTypes(model).orEmpty()
        // 참조를 받지 않는다. 볼 파일이 없어 이 집합은 쓰이지 않는다.
        is AudioGenerateOption -> emptySet()
    }

    private companion object {
        /** 이미지 편집 · 판정이 참조로 받는 형식. 업로드가 허용하는 이미지와 같다. */
        val IMAGE_TYPES = setOf("image/png", "image/jpeg", "image/webp")
    }
}
