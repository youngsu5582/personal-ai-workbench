package dev.joyson.aiworkbench.generation.domain

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue

/**
 * 결과물 **대신 화면에 그리는 그림**들. 크기(짧은 변, px)마다 하나다.
 *
 * **크기를 축으로 둔다.** 격자에 그릴지 크게 보일지는 화면이 필요한 크기로 고른다. 쓰임새 이름(썸네일 · 크게 보기)을
 * 함께 두면 이름과 크기가 어긋나는 조합이 생기고, 기기 밀도에 맞춰 크기를 고르는(`srcset`) 쪽과도 맞지 않는다.
 *
 * 원본에서 계산되는 작은 값(대표 색 · 파형)은 여기가 아니라 [FileMetadata] 에 둔다. 여기는 보관소의 다른 파일을 가리킨다.
 */
data class FilePreviews @JsonCreator(mode = JsonCreator.Mode.DELEGATING) constructor(
    /** 크기 → 그림. 저장되는 모양은 `{"512": {...}}` 이다. */
    @get:JsonValue val bySize: Map<Int, FilePreview>,
) {
    companion object {
        /**
         * 결과를 만들 때 함께 만드는 크기. **이 목록에 없는 크기는 요청해도 없다** — 아무 크기나 받으면
         * 만들 것과 보관할 것이 끝없이 는다.
         *
         * 512 는 격자 칸(최대 240px)을 2배 화면에서도 선명하게 채운다. 크기를 더하면 그 뒤로 만든 결과부터 생긴다.
         */
        val SIZES: List<Int> = listOf(512)
    }
}

/** 보관소에 따로 있는 그림 하나. 키는 원본과 같은 규칙(내용 주소)으로 짓는다. */
data class FilePreview(
    val storageKey: String,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val fileSize: Int,
) {
    init {
        require(width > 0 && height > 0) { "가로·세로는 양수여야 한다" }
        require(fileSize > 0) { "파일 크기는 양수여야 한다" }
    }
}
