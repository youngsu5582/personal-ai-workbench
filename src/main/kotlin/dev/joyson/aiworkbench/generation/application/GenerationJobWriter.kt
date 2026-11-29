package dev.joyson.aiworkbench.generation.application

import dev.joyson.aiworkbench.generation.domain.GenerationJob
import dev.joyson.aiworkbench.generation.domain.GenerationJobProgress
import dev.joyson.aiworkbench.generation.domain.GenerationJobTask
import dev.joyson.aiworkbench.generation.domain.GenerationJobRepository
import dev.joyson.aiworkbench.generation.domain.GenerationJobTaskRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.UUID
import org.springframework.transaction.annotation.Transactional

@Service
class GenerationJobWriter(
    private val generationJobRepository: GenerationJobRepository,
    private val generationJobTaskRepository: GenerationJobTaskRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Job 과 Task 를 만든다. **받아도 되는 요청인지는 여기서 묻지 않는다** —
     * 그 판단은 [GenerationJobService] 가 하고, 이 클래스는 쓰기와 트랜잭션만 맡는다.
     */
    @Transactional
    fun create(ownerUuid: UUID, workspaceUuid: UUID, command: GenerationCommand): GenerationJobView {
        val job = generationJobRepository.save(
            GenerationJob(
                ownerUserUuid = ownerUuid,
                workspaceUuid = workspaceUuid,
                option = command.option,
                model = command.model,
                taskCount = command.taskCount,
                templateUuid = command.origin?.templateUuid,
                name = command.origin?.jobName,
            )
        )
        // id 를 함께 남긴다. 종료 로그는 조회 없이 쓸 수 있는 식별자가 id 뿐이라, 이 줄이 둘을 잇는 유일한 지점이다.
        log.info(
            "job 을 접수했다. id={} uuid={} ownerUuid={} workspaceUuid={} type={} model={} 작업={}건",
            job.id, job.uuid, job.ownerUserUuid, job.workspaceUuid, job.option.type, job.model, command.taskCount,
        )
        // `0..n` 은 끝을 포함해 n+1 개가 된다. Task 하나가 곧 Provider 호출 한 번이라 그 차이가 그대로 과금이 된다.
        val taskList = List(command.taskCount) { sequence ->
            GenerationJobTask(jobId = job.id!!, sequence = sequence)
        }
        generationJobTaskRepository.saveAll(taskList)
        log.debug("task 를 만들었다. job uuid={} task uuidList={}", job.uuid, taskList.map { it.uuid })
        job.dispatch()
        // 방금 만들었으므로 완료 0 이다.
        return job.toView(progress = GenerationJobProgress(total = job.taskCount))
    }
}