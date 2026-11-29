package dev.joyson.aiworkbench.generation.infrastructure

import dev.joyson.aiworkbench.generation.domain.ImageResizer
import dev.joyson.aiworkbench.generation.domain.ResizedImage
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes

/**
 * [ImageResizer] 를 libvips 의 명령어 프로그램(`vipsthumbnail` · `vipsheader`)으로 구현한다.
 *
 * 같은 프로세스의 라이브러리로 부르지 않고 **프로그램을 실행**한다. 네이티브 처리가 멈추거나 메모리를 먹어도
 * JVM 이 아니라 그 프로세스만 죽고, 시간 제한을 프로세스 단위로 걸 수 있다.
 *
 * **한 번에 하나만** 실행한다. 앱 컨테이너의 메모리 한도를 JVM 과 나눠 쓰므로, 워커가 여러 Task 를 함께 끝내도
 * 프로세스가 겹쳐 떠서 컨테이너가 한도를 넘지 않게 한다. 한 장이 짧아 줄을 서도 결과가 늦어지지 않는다.
 *
 * 출력은 WebP 다. 투명을 담을 수 있어 원본에 따라 형식을 가르지 않는다.
 */
@Component
class VipsImageResizer : ImageResizer {

    private val turn = Semaphore(1)

    override fun resize(content: ByteArray, shortEdge: Int): ResizedImage {
        require(shortEdge > 0) { "짧은 변은 양수여야 한다" }
        turn.acquire()
        try {
            return resizeAlone(content, shortEdge)
        } finally {
            turn.release()
        }
    }

    private fun resizeAlone(content: ByteArray, shortEdge: Int): ResizedImage {
        val workspace = Files.createTempDirectory("vips-")
        try {
            val source = workspace.resolve("source").also { it.writeBytes(content) }
            val target = workspace.resolve("thumbnail.webp")
            val (width, height) = sizeOf(source)
            run(workspace, "vipsthumbnail", source.toString(), "--size", boxOf(width, height, shortEdge), "-o", "$target[Q=$QUALITY]")
            val (resizedWidth, resizedHeight) = sizeOf(target)
            return ResizedImage(target.readBytes(), resizedWidth, resizedHeight, MIME_TYPE)
        } finally {
            workspace.toFile().deleteRecursively()
        }
    }

    /**
     * `vipsthumbnail` 은 상자 **안에** 맞춘다. 짧은 변을 맞추려면 긴 변 쪽을 상자가 막지 않게 넉넉히 연다.
     * 끝의 `>` 는 줄이기만 한다는 뜻이다 — 원본이 작으면 그대로 둔다.
     */
    private fun boxOf(width: Int, height: Int, shortEdge: Int): String =
        if (width >= height) "${UNBOUNDED}x$shortEdge>" else "${shortEdge}x$UNBOUNDED>"

    private fun sizeOf(image: Path): Pair<Int, Int> {
        val workspace = image.parent
        val width = run(workspace, "vipsheader", "-f", "width", image.toString()).trim().toInt()
        val height = run(workspace, "vipsheader", "-f", "height", image.toString()).trim().toInt()
        return width to height
    }

    /**
     * 프로그램을 실행하고 출력을 돌려준다. 출력은 파일로 받는다 — 파이프로 받으면 출력이 버퍼를 채운 순간
     * 프로세스가 멈춰 시간 제한까지 기다리게 된다.
     */
    private fun run(workspace: Path, vararg command: String): String {
        val output = Files.createTempFile(workspace, "out-", ".txt")
        val process = try {
            ProcessBuilder(*command).redirectErrorStream(true).redirectOutput(output.toFile()).start()
        } catch (e: IOException) {
            throw IllegalStateException(
                "${command.first()} 를 실행하지 못했다. libvips 가 설치돼 있어야 한다 (macOS: brew install vips · 이미지: libvips-tools)",
                e,
            )
        }
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw IllegalStateException("${command.first()} 가 ${TIMEOUT_SECONDS}초 안에 끝나지 않았다")
        }
        val text = output.readText()
        check(process.exitValue() == 0) { "${command.first()} 가 실패했다 (${process.exitValue()}): ${text.take(500)}" }
        return text
    }

    private companion object {
        const val MIME_TYPE = "image/webp"

        /** 썸네일에서 눈에 띄는 손실 없이 크기를 줄이는 품질. */
        const val QUALITY = 80

        /** 한 장은 수백 ms 다. 이보다 길면 멈춘 것으로 보고 썸네일 없이 넘어간다. */
        const val TIMEOUT_SECONDS = 10L

        /** 짧은 변만 맞출 때 긴 변 쪽 상자를 막지 않는 값. */
        const val UNBOUNDED = 100_000
    }
}
