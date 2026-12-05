package com.rin.bilicacheplayer.danmaku

data class DanmakuSettings(
    val enabled: Boolean = true,
    val fontScale: Float = 1.0f,
    val alpha: Float = 0.85f,
    val displayArea: Float = 0.75f
)

data class NormalDanmaku(
    val timeMs: Long,
    val mode: Int,
    val fontSize: Float,
    val color: Int,
    val text: String
)

data class AdvancedDanmaku(
    val timeMs: Long,
    val durationMs: Long,
    val fontSize: Float,
    val color: Int,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val isRelativeCoords: Boolean,
    val startAlpha: Float,
    val endAlpha: Float,
    val text: String,
    val zRotate: Float,
    val yRotate: Float,
    val moveDurationMs: Float,
    val moveDelayMs: Float,
    val outline: Boolean,
    val fontFamily: String,
    val linearSpeedup: Boolean,
    val svgPath: String?
)

data class ParsedDanmaku(
    val normal: List<NormalDanmaku> = emptyList(),
    val advanced: List<AdvancedDanmaku> = emptyList()
) {
    val totalCount: Int get() = normal.size + advanced.size
}
