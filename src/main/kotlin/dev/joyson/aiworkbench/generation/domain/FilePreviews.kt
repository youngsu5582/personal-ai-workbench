package dev.joyson.aiworkbench.generation.domain

/**
 * 결과물 **대신 화면에 그리는 그림**들. 쓰임새마다 칸 하나다.
 *
 * 쓰임새를 Map 키가 아니라 필드로 둔다. 쓰임새가 늘면 칸을 하나 더하고, 그 칸이 없는 옛 행은 `null` 로 읽힌다.
 * 비디오가 와도 격자는 [thumbnail] 로 그린다 — 쓰임새는 미디어 종류가 아니라 **어디에 그리는가**로 가른다.
 *
 * 원본에서 계산되는 작은 값(대표 색 · 파형)은 여기가 아니라 [FileMetadata] 에 둔다. 여기는 보관소의 다른 파일을 가리킨다.
 */
data class FilePreviews(
    /** 격자 한 칸. 짧은 변이 칸을 채우도록 만든다. */
    val thumbnail: FilePreview? = null,
)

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
