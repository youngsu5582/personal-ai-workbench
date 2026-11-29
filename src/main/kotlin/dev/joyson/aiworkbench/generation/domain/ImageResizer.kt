package dev.joyson.aiworkbench.generation.domain

/**
 * 이미지를 화면에 그릴 크기로 줄인다. 구현은 infrastructure 의 `VipsImageResizer` 다.
 *
 * 포트로 두는 이유는 엔진을 바꿀 자리를 남기기 위해서다. 줄이는 엔진이 같은 프로세스의 라이브러리가 되든
 * 별도 이미지 서버가 되든, 부르는 쪽은 "이 바이트를 이 크기로" 만 말한다.
 */
interface ImageResizer {

    /**
     * **짧은 변**이 [shortEdge] 가 되게 줄인다 — 정사각 칸을 채워 잘라 그릴 때 짧은 변이 칸을 채우기 때문이다.
     * 원본이 그보다 작으면 키우지 않는다. 비율은 원본 그대로다.
     *
     * 읽을 수 없는 형식이거나 엔진이 실패하면 예외를 던진다. 그림은 결과가 아니라 보여 주는 방법이라,
     * 실패를 어떻게 다룰지는 부르는 쪽이 정한다.
     */
    fun resize(content: ByteArray, shortEdge: Int): ResizedImage
}

/** 줄인 그림. 가로·세로는 만든 뒤의 실제 크기다. */
class ResizedImage(
    val content: ByteArray,
    val width: Int,
    val height: Int,
    val mimeType: String,
) {
    init {
        require(width > 0 && height > 0) { "가로·세로는 양수여야 한다" }
        require(content.isNotEmpty()) { "빈 그림은 없다" }
    }
}
