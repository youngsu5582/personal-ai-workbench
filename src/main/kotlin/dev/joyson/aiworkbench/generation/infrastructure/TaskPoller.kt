package dev.joyson.aiworkbench.generation.infrastructure

import dev.joyson.aiworkbench.generation.application.TaskStateWriter
import dev.joyson.aiworkbench.generation.application.TaskWorker
import dev.joyson.aiworkbench.generation.config.GenerationWorkerProperties
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ExecutorService
import java.util.concurrent.Semaphore

/**
 * 큐 테이블에서 할 일을 꺼내 [TaskWorker] 에 넘긴다.
 *
 * **Task 테이블이 곧 outbox 다.** 접수 트랜잭션이 Job 과 Task 를 함께 쓰고, 여기가 그것을 읽어
 * 내보낸다. 지금 내보내는 곳이 인프로세스 워커일 뿐, 브로커가 생기면 이 자리에서 메시지를 보낸다 —
 * 바뀌는 것은 **넘기는 곳**이지 꺼내는 방식이 아니다.
 *
 * 별도 outbox 테이블을 두지 않는 이유: Task 행이 이미 "해야 할 일" 이고 상태도 거기 있다.
 * 하나 더 두면 같은 사실이 두 곳에 남고, 둘을 맞추는 일이 새로 생긴다.
 *
 * 이벤트 발행만 하고 끝내지 않는 이유: 인프로세스 이벤트는 재시작·장애에 유실된다.
 * 그러면 PENDING 인 Task 를 아무도 집지 않는 채로 남는다. 테이블이 진실이라 꺼내는 쪽은
 * 항상 테이블을 본다.
 *
 * **빈 자리만큼만 집고, 묶음이 끝나기를 기다리지 않는다.** 동시에 도는 Task 는
 * [GenerationWorkerProperties.maxConcurrency] 를 넘지 않고, 한 건이 끝나 생긴 자리는 다음 폴링이 채운다.
 * 묶음 단위로 기다리면 묶음에 긴 작업이 하나만 있어도 남은 자리가 빈 채로 새 Task 가 그만큼 기다린다.
 *
 * 얇게 유지한다. 일은 워커가 하고 여기는 꺼내서 넘기는 것만 한다.
 */
@Component
@ConditionalOnProperty(
    prefix = "workbench.generation.worker",
    name = ["enabled"],
    havingValue = "true",
    matchIfMissing = true,
)
class TaskPoller(
    private val stateWriter: TaskStateWriter,
    private val worker: TaskWorker,
    private val properties: GenerationWorkerProperties,
    private val executor: ExecutorService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 비어 있는 실행 자리. 집을 때 하나씩 쓰고, 처리가 끝나면 성공이든 예외든 돌려준다. */
    private val slots = Semaphore(properties.maxConcurrency)

    /**
     * 빈 자리가 있으면 폴링 간격이 곧 접수에서 실행까지 기다리는 시간의 상한이다.
     * 큐가 비어 있으면 한 번의 폴링은 SELECT 한 번으로 끝난다.
     */
    @Scheduled(
        fixedDelayString = $$"${workbench.generation.worker.poll-interval-millis:1000}",
        initialDelayString = $$"${workbench.generation.worker.initial-delay-millis:5000}",
    )
    fun poll() {
        val free = slots.availablePermits()
        if (free == 0) return

        stateWriter.claim(free).forEach(::start)
    }

    /**
     * 자리 하나를 쓰고 Task 를 돌린다. 자리는 처리가 끝나면 성공이든 예외든 돌려준다.
     *
     * 자리를 쓰는 곳은 여기 하나고 [poll] 은 fixedDelay 라 자기와 겹치지 않는다.
     * 빈 자리를 센 뒤로 자리는 늘기만 하므로 기다리지 않는다.
     */
    private fun start(taskId: Long) {
        slots.acquireUninterruptibly()
        executor.execute {
            try {
                worker.process(taskId)
            } catch (e: Exception) {
                log.error("task 처리 중 예기치 못한 오류. taskId={}", taskId, e)
            } finally {
                slots.release()
            }
        }
    }
}
