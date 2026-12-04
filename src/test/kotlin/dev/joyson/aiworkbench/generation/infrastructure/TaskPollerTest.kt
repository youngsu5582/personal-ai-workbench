package dev.joyson.aiworkbench.generation.infrastructure

import dev.joyson.aiworkbench.IntegrationTest
import dev.joyson.aiworkbench.generation.GenerationJobTaskTestRepository
import dev.joyson.aiworkbench.generation.GenerationJobTestRepository
import dev.joyson.aiworkbench.generation.application.FileSourceResolver
import dev.joyson.aiworkbench.generation.application.TaskStateWriter
import dev.joyson.aiworkbench.generation.application.TaskWorker
import dev.joyson.aiworkbench.generation.config.GenerationWorkerProperties
import dev.joyson.aiworkbench.generation.domain.GenerationJob
import dev.joyson.aiworkbench.generation.domain.GenerationJobRepository
import dev.joyson.aiworkbench.generation.domain.GenerationJobTask
import dev.joyson.aiworkbench.generation.domain.GenerationJobTaskRepository
import dev.joyson.aiworkbench.generation.domain.ImageResizer
import dev.joyson.aiworkbench.generation.domain.ResizedImage
import dev.joyson.aiworkbench.generation.domain.TaskStatus
import dev.joyson.aiworkbench.generation.domain.option.AspectRatio
import dev.joyson.aiworkbench.generation.domain.option.ImageOption
import dev.joyson.aiworkbench.generation.domain.option.ImageSize
import dev.joyson.aiworkbench.generation.domain.option.Resolution
import dev.joyson.aiworkbench.provider.ProviderRegistry
import dev.joyson.aiworkbench.storage.FileStorage
import dev.joyson.aiworkbench.usage.ProviderCallRecorder
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * 폴러가 언제 집고 언제 자리를 돌려주는지를 본다. 워커는 처리하는 대신 풀어 줄 때까지 붙잡혀 있다.
 *
 * 워커가 DB 를 건드리지 않아 테스트 트랜잭션 안에서 돈다 — 집는 것은 폴링을 부른 이 스레드다.
 */
class TaskPollerTest @Autowired constructor(
    private val stateWriter: TaskStateWriter,
    private val jobRepository: GenerationJobTestRepository,
    private val taskRepository: GenerationJobTaskTestRepository,
    private val jobPort: GenerationJobRepository,
    private val taskPort: GenerationJobTaskRepository,
    private val fileSourceResolver: FileSourceResolver,
    private val fileStorage: FileStorage,
    private val callRecorder: ProviderCallRecorder,
    private val meterRegistry: MeterRegistry,
) : IntegrationTest() {
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val worker = HeldWorker()

    @AfterTest
    fun close() {
        worker.release()
        executor.close()
    }

    private fun pollerWith(maxConcurrency: Int) =
        TaskPoller(stateWriter, worker, GenerationWorkerProperties(maxConcurrency = maxConcurrency), executor)

    @Test
    fun `긴 작업이 돌고 있어도 빈 자리가 있으면 다음 폴링이 새 Task 를 집는다`() {
        val poller = pollerWith(maxConcurrency = 2)
        val long = newTask()
        poller.poll()
        assertEquals(long, worker.started.poll(5, SECONDS))

        val next = newTask()
        poller.poll()

        assertEquals(next, worker.started.poll(5, SECONDS))
        assertNull(worker.finished.poll(), "긴 작업은 아직 돌고 있다")
    }

    @Test
    fun `자리가 다 차면 집지 않고, 한 건이 끝나면 다음 폴링이 그 자리를 채운다`() {
        val poller = pollerWith(maxConcurrency = 1)
        val running = newTask()
        poller.poll()
        assertEquals(running, worker.started.poll(5, SECONDS))

        val waiting = newTask()
        poller.poll()
        assertEquals(TaskStatus.PENDING, statusOf(waiting))

        worker.release()
        pollUntilClaimed(poller, waiting)
    }

    @Test
    fun `처리 중 예외가 나도 자리를 돌려준다`() {
        val poller = pollerWith(maxConcurrency = 1)
        val broken = newTask()
        worker.failing += broken
        poller.poll()

        val next = newTask()
        pollUntilClaimed(poller, next)
    }

    /** 자리는 워커가 돌아온 **뒤에** 풀린다. 그 사이를 맞추려고 집힐 때까지 폴링을 거듭한다. */
    private fun pollUntilClaimed(poller: TaskPoller, taskId: Long) {
        repeat(100) {
            poller.poll()
            if (statusOf(taskId) == TaskStatus.RUNNING) return
            Thread.sleep(50)
        }
        fail("5초 안에 집히지 않았다. taskId=$taskId")
    }

    private fun statusOf(taskId: Long) = taskRepository.findById(taskId).get().status

    private fun newTask(): Long {
        val job = jobRepository.saveAndFlush(
            GenerationJob(
                ownerUserUuid = UUID.randomUUID(),
                workspaceUuid = UUID.randomUUID(),
                option = ImageOption("고양이", ImageSize.ByRatio(AspectRatio.ONE_ONE, Resolution.ONE_K)),
                model = "fake-image-1",
                taskCount = 1,
            ),
        )
        return taskRepository.saveAndFlush(GenerationJobTask(jobId = job.id!!, sequence = 0)).id!!
    }

    /**
     * 처리하지 않고, 풀어 줄 때까지 붙잡혀 있다. 한 번 풀면 그 뒤로는 붙잡지 않는다.
     * [failing] 에 든 Task 는 곧바로 예외를 던진다.
     */
    private inner class HeldWorker : TaskWorker(
        taskRepository = taskPort,
        jobRepository = jobPort,
        providerRegistry = ProviderRegistry(emptyList()),
        fileSourceResolver = fileSourceResolver,
        fileStorage = fileStorage,
        stateWriter = stateWriter,
        callRecorder = callRecorder,
        meterRegistry = meterRegistry,
        // 처리하지 않고 붙잡혀 있기만 해서 미리보기를 만들 일이 없다.
        imageResizer = object : ImageResizer {
            override fun resize(content: ByteArray, shortEdge: Int): ResizedImage = error("폴러 테스트는 미리보기를 만들지 않는다")
        },
    ) {
        val started = LinkedBlockingQueue<Long>()
        val finished = LinkedBlockingQueue<Long>()
        val failing: MutableSet<Long> = ConcurrentHashMap.newKeySet()
        private val gate = CountDownLatch(1)

        fun release() = gate.countDown()

        override fun process(taskId: Long) {
            started += taskId
            try {
                if (taskId in failing) error("처리 중 터졌다")
                // 풀어 주지 않은 채 테스트가 끝나도 스레드가 남지 않게 기한을 둔다.
                gate.await(10, SECONDS)
            } finally {
                finished += taskId
            }
        }
    }
}
