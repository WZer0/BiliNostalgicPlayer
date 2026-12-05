package com.rin.bilicacheplayer.danmaku

import android.content.Context
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DanmakuOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class ActiveScrollItem(
        val item: NormalDanmaku,
        val lane: Int,
        val startMs: Long,
        val durationMs: Long,
        val textWidth: Float,
        val textHeight: Float
    )

    private data class ActiveFixedItem(
        val item: NormalDanmaku,
        val lane: Int,
        val isTop: Boolean,
        val expireMs: Long
    )

    private data class CachedSvgPath(
        val path: Path,
        val length: Float
    )

    private var parsed = ParsedDanmaku()
    private var settings = DanmakuSettings()

    private var normalCursor = 0
    private var advancedCursor = 0

    private val activeScrolls = mutableListOf<ActiveScrollItem>()
    private val activeTops = mutableListOf<ActiveFixedItem>()
    private val activeBottoms = mutableListOf<ActiveFixedItem>()
    private val activeAdvanced = mutableListOf<AdvancedDanmaku>()
    private val svgCache = HashMap<String, CachedSvgPath?>()

    private var renderTimeMs = 0.0
    private var lastDrawWallMs = 0L
    private var latestMpvPosMs = 0L
    private var latestMpvWallMs = 0L
    private var hasMpvAnchor = false
    private var isPlaying = false
    private var playbackSpeed = 1.0f
    private var videoAspectRatio = 16f / 9f

    private val videoRect = RectF()
    private val camera = Camera()
    private val tempMatrix = Matrix()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        typeface = Typeface.DEFAULT_BOLD
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        typeface = Typeface.DEFAULT_BOLD
    }

    private val advFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        typeface = Typeface.DEFAULT_BOLD
    }

    private val advStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        typeface = Typeface.DEFAULT_BOLD
    }

    fun setDanmakuData(data: ParsedDanmaku) {
        parsed = data
        svgCache.clear()
        resetActiveAt(renderTimeMs.toLong())
        invalidate()
    }

    fun updateSettings(newSettings: DanmakuSettings) {
        settings = newSettings
        if (!settings.enabled) {
            clearActive()
        } else {
            resetActiveAt(renderTimeMs.toLong())
        }
        invalidate()
    }

    fun setVideoAspectRatio(aspect: Float) {
        if (aspect.isFinite() && aspect > 0.1f && aspect < 10f) {
            videoAspectRatio = aspect
            updateVideoRect()
            invalidate()
        }
    }

    fun updateVideoPosition(positionMs: Long) {
        val now = SystemClock.uptimeMillis()
        if (!hasMpvAnchor || abs(positionMs - renderTimeMs) > 1500.0) {
            renderTimeMs = positionMs.toDouble()
            lastDrawWallMs = now
            latestMpvPosMs = positionMs
            latestMpvWallMs = now
            hasMpvAnchor = true
            resetActiveAt(positionMs)
            invalidate()
        } else {
            latestMpvPosMs = positionMs
            latestMpvWallMs = now
        }
    }

    fun setPlaying(playing: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (isPlaying) {
            advanceClock(now)
            if (hasMpvAnchor) {
                latestMpvPosMs = estimateMpvTarget(now).toLong()
                latestMpvWallMs = now
            }
        }
        lastDrawWallMs = now
        val wasPlaying = isPlaying
        isPlaying = playing
        if (playing && !wasPlaying && settings.enabled) {
            postInvalidateOnAnimation()
        } else if (!playing) {
            invalidate()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        if (abs(clamped - playbackSpeed) < 0.005f) return
        val now = SystemClock.uptimeMillis()
        if (isPlaying) {
            advanceClock(now)
            if (hasMpvAnchor) {
                latestMpvPosMs = estimateMpvTarget(now).toLong()
                latestMpvWallMs = now
            }
        }
        playbackSpeed = clamped
    }

    fun onSeek(positionMs: Long) {
        val now = SystemClock.uptimeMillis()
        renderTimeMs = positionMs.toDouble()
        lastDrawWallMs = now
        latestMpvPosMs = positionMs
        latestMpvWallMs = now
        hasMpvAnchor = true
        resetActiveAt(positionMs)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateVideoRect()
    }

    private fun updateVideoRect() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val viewAspect = w / h
        if (viewAspect > videoAspectRatio) {
            val contentW = h * videoAspectRatio
            val left = (w - contentW) / 2f
            videoRect.set(left, 0f, left + contentW, h)
        } else {
            val contentH = w / videoAspectRatio
            val top = (h - contentH) / 2f
            videoRect.set(0f, top, w, top + contentH)
        }
    }

    private fun estimateMpvTarget(nowWallMs: Long): Double {
        if (!hasMpvAnchor) return renderTimeMs
        val elapsed = (nowWallMs - latestMpvWallMs).coerceAtLeast(0L)
        return latestMpvPosMs + elapsed * playbackSpeed.toDouble()
    }

    private fun advanceClock(nowWallMs: Long): Long {
        if (!isPlaying) {
            lastDrawWallMs = nowWallMs
            return renderTimeMs.toLong()
        }
        val dt = if (lastDrawWallMs == 0L) 0L else (nowWallMs - lastDrawWallMs).coerceIn(0L, 100L)
        lastDrawWallMs = nowWallMs
        val nominalStep = dt.toDouble() * playbackSpeed.toDouble()

        if (hasMpvAnchor) {
            val targetMpv = estimateMpvTarget(nowWallMs)
            val error = targetMpv - renderTimeMs
            if (abs(error) > 1500.0) {
                renderTimeMs = targetMpv
                resetActiveAt(renderTimeMs.toLong())
            } else if (abs(error) > 20.0) {
                // Smooth monotonic PLL catch-up: strictly >= 0.65x step so danmaku never jumps backward
                val corr = (error / 350.0).coerceIn(-0.35, 0.35)
                renderTimeMs += nominalStep * (1.0 + corr)
            } else {
                renderTimeMs += nominalStep
            }
        } else {
            renderTimeMs += nominalStep
        }
        return renderTimeMs.toLong()
    }

    private fun clearActive() {
        activeScrolls.clear()
        activeTops.clear()
        activeBottoms.clear()
        activeAdvanced.clear()
    }

    private fun resetActiveAt(posMs: Long) {
        clearActive()
        normalCursor = lowerBoundNormal(posMs)
        advancedCursor = lowerBoundAdvanced(max(0L, posMs - 10_000L))
    }

    private fun lowerBoundNormal(targetMs: Long): Int {
        val list = parsed.normal
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].timeMs < targetMs) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun lowerBoundAdvanced(targetMs: Long): Int {
        val list = parsed.advanced
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].timeMs < targetMs) lo = mid + 1 else hi = mid
        }
        return lo
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!settings.enabled || width == 0 || height == 0) return

        val nowVideoMs = advanceClock(SystemClock.uptimeMillis())
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val baseTextPx = (h / 17.5f).coerceIn(14f * density, 26f * density) * settings.fontScale
        val laneHeight = baseTextPx * 1.22f
        val maxAreaH = (h * settings.displayArea).coerceAtLeast(laneHeight)
        val maxLanes = max(1, (maxAreaH / laneHeight).toInt())
        val scrollDurationMs = 6500L
        val fixedDurationMs = 4000L
        val spawnToleranceMs = (1200f * playbackSpeed.coerceAtLeast(1f)).toLong()

        // Expire old items
        activeScrolls.removeAll { nowVideoMs > it.startMs + it.durationMs || nowVideoMs < it.startMs - 500L }
        activeTops.removeAll { nowVideoMs > it.expireMs || nowVideoMs < it.item.timeMs - 500L }
        activeBottoms.removeAll { nowVideoMs > it.expireMs || nowVideoMs < it.item.timeMs - 500L }
        activeAdvanced.removeAll { nowVideoMs > it.timeMs + it.durationMs || nowVideoMs < it.timeMs - 500L }

        // Spawn newly triggered normal danmakus (cap per-frame spawns to stay smooth on dense scenes)
        var spawnedThisFrame = 0
        val normalList = parsed.normal
        while (normalCursor < normalList.size && normalList[normalCursor].timeMs <= nowVideoMs) {
            val dm = normalList[normalCursor++]
            if (nowVideoMs - dm.timeMs > spawnToleranceMs) continue
            if (spawnedThisFrame > 40) continue
            spawnedThisFrame++

            val itemTextPx = baseTextPx * (dm.fontSize / 25f).coerceIn(0.75f, 1.5f)
            when (dm.mode) {
                5 -> {
                    val lane = findFreeFixedLane(activeTops, maxLanes)
                    if (lane >= 0) {
                        activeTops.add(ActiveFixedItem(dm, lane, true, dm.timeMs + fixedDurationMs))
                    }
                }
                4 -> {
                    val lane = findFreeFixedLane(activeBottoms, maxLanes)
                    if (lane >= 0) {
                        activeBottoms.add(ActiveFixedItem(dm, lane, false, dm.timeMs + fixedDurationMs))
                    }
                }
                else -> {
                    fillPaint.textSize = itemTextPx
                    val tw = fillPaint.measureText(dm.text)
                    val lane = findFreeScrollLane(dm.timeMs, tw, w, scrollDurationMs, maxLanes, nowVideoMs)
                    if (lane >= 0) {
                        activeScrolls.add(
                            ActiveScrollItem(
                                item = dm,
                                lane = lane,
                                startMs = dm.timeMs,
                                durationMs = scrollDurationMs,
                                textWidth = tw,
                                textHeight = itemTextPx
                            )
                        )
                    }
                }
            }
        }

        // Spawn newly triggered Mode 7 advanced danmakus
        val advList = parsed.advanced
        while (advancedCursor < advList.size && advList[advancedCursor].timeMs <= nowVideoMs) {
            val adv = advList[advancedCursor++]
            if (nowVideoMs <= adv.timeMs + adv.durationMs) {
                activeAdvanced.add(adv)
            }
        }

        val alphaInt = (settings.alpha * 255f).toInt().coerceIn(20, 255)
        val edgeMarginPx = 4f * density

        // Draw scrolling danmakus
        for (item in activeScrolls) {
            val progress = ((nowVideoMs - item.startMs).toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
            val x = if (item.item.mode == 6) {
                -item.textWidth + (w + item.textWidth) * progress
            } else {
                w - (w + item.textWidth) * progress
            }
            val textPx = baseTextPx * (item.item.fontSize / 25f).coerceIn(0.75f, 1.5f)
            fillPaint.textSize = textPx
            val y = edgeMarginPx + item.lane * laneHeight - fillPaint.ascent()
            drawOutlinedText(canvas, item.item.text, x, y, textPx, item.item.color, alphaInt, Paint.Align.LEFT)
        }

        // Draw top & bottom static danmakus
        for (item in activeTops) {
            val textPx = baseTextPx * (item.item.fontSize / 25f).coerceIn(0.75f, 1.5f)
            fillPaint.textSize = textPx
            val y = edgeMarginPx + item.lane * laneHeight - fillPaint.ascent()
            drawOutlinedText(canvas, item.item.text, w / 2f, y, textPx, item.item.color, alphaInt, Paint.Align.CENTER)
        }
        for (item in activeBottoms) {
            val textPx = baseTextPx * (item.item.fontSize / 25f).coerceIn(0.75f, 1.5f)
            fillPaint.textSize = textPx
            val y = h - edgeMarginPx - item.lane * laneHeight - fillPaint.descent()
            drawOutlinedText(canvas, item.item.text, w / 2f, y, textPx, item.item.color, alphaInt, Paint.Align.CENTER)
        }

        // Draw Mode 7 advanced danmakus anchored strictly inside videoRect
        if (activeAdvanced.isNotEmpty()) {
            if (videoRect.isEmpty) updateVideoRect()
            for (adv in activeAdvanced) {
                drawAdvancedDanmaku(canvas, adv, nowVideoMs, alphaInt)
            }
        }

        if (isPlaying) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawOutlinedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        textSize: Float,
        color: Int,
        alphaInt: Int,
        align: Paint.Align
    ) {
        strokePaint.textSize = textSize
        strokePaint.textAlign = align
        strokePaint.strokeWidth = max(2.5f, textSize * 0.11f)
        strokePaint.color = Color.argb(alphaInt, 0, 0, 0)
        canvas.drawText(text, x, y, strokePaint)

        fillPaint.textSize = textSize
        fillPaint.textAlign = align
        fillPaint.color = (color and 0x00FFFFFF) or (alphaInt shl 24)
        canvas.drawText(text, x, y, fillPaint)
    }

    private fun drawAdvancedDanmaku(
        canvas: Canvas,
        adv: AdvancedDanmaku,
        nowVideoMs: Long,
        globalAlpha: Int
    ) {
        val elapsed = (nowVideoMs - adv.timeMs).toFloat().coerceAtLeast(0f)
        val totalDur = adv.durationMs.toFloat().coerceAtLeast(1f)
        val lifeRatio = (elapsed / totalDur).coerceIn(0f, 1f)

        val alphaFactor = adv.startAlpha + (adv.endAlpha - adv.startAlpha) * lifeRatio
        val finalAlpha = ((globalAlpha / 255f) * alphaFactor * 255f).toInt().coerceIn(0, 255)
        if (finalAlpha <= 2) return

        val moveElapsed = (elapsed - adv.moveDelayMs).coerceAtLeast(0f)
        val moveProgress = if (adv.moveDurationMs <= 1f) {
            if (elapsed >= adv.moveDelayMs) 1f else 0f
        } else {
            val rawT = (moveElapsed / adv.moveDurationMs).coerceIn(0f, 1f)
            if (adv.linearSpeedup) rawT else easeOutQuad(rawT)
        }

        val scaleX: Float
        val scaleY: Float
        if (adv.isRelativeCoords) {
            scaleX = videoRect.width()
            scaleY = videoRect.height()
        } else {
            val maxX = max(abs(adv.startX), abs(adv.endX))
            val maxY = max(abs(adv.startY), abs(adv.endY))
            val refW = if (maxX > 680f) 1920f else 672f
            val refH = if (maxY > 445f) 1080f else 438f
            scaleX = videoRect.width() / refW
            scaleY = videoRect.height() / refH
        }

        var posX: Float
        var posY: Float
        val svg = adv.svgPath?.let { getOrParseSvgPath(it) }
        if (svg != null && svg.length > 0f) {
            val pos = FloatArray(2)
            PathMeasure(svg.path, false).getPosTan(svg.length * moveProgress, pos, null)
            posX = videoRect.left + pos[0] * scaleX
            posY = videoRect.top + pos[1] * scaleY
        } else {
            val curX = adv.startX + (adv.endX - adv.startX) * moveProgress
            val curY = adv.startY + (adv.endY - adv.startY) * moveProgress
            posX = videoRect.left + curX * scaleX
            posY = videoRect.top + curY * scaleY
        }

        val textPx = (videoRect.height() / 438f) * adv.fontSize * settings.fontScale
        advFillPaint.textSize = textPx.coerceAtLeast(10f)
        advFillPaint.color = (adv.color and 0x00FFFFFF) or (finalAlpha shl 24)
        advStrokePaint.textSize = advFillPaint.textSize
        advStrokePaint.strokeWidth = max(2f, advFillPaint.textSize * 0.1f)
        advStrokePaint.color = Color.argb(finalAlpha, 0, 0, 0)

        canvas.save()
        canvas.translate(posX, posY)
        if (abs(adv.yRotate) > 0.01f) {
            camera.save()
            camera.rotateY(adv.yRotate)
            camera.getMatrix(tempMatrix)
            camera.restore()
            canvas.concat(tempMatrix)
        }
        if (abs(adv.zRotate) > 0.01f) {
            canvas.rotate(adv.zRotate)
        }

        val lines = adv.text.split('\n')
        val lineHeight = advFillPaint.textSize * 1.15f
        val baselineOffset = -advFillPaint.ascent()
        for (i in lines.indices) {
            val line = lines[i]
            val ly = baselineOffset + i * lineHeight
            if (adv.outline) {
                canvas.drawText(line, 0f, ly, advStrokePaint)
            }
            canvas.drawText(line, 0f, ly, advFillPaint)
        }
        canvas.restore()
    }

    private fun easeOutQuad(t: Float): Float = 1f - (1f - t) * (1f - t)

    private fun findFreeFixedLane(list: List<ActiveFixedItem>, maxLanes: Int): Int {
        val used = BooleanArray(maxLanes)
        for (item in list) {
            if (item.lane in 0 until maxLanes) used[item.lane] = true
        }
        for (i in 0 until maxLanes) {
            if (!used[i]) return i
        }
        return -1
    }

    private fun findFreeScrollLane(
        startMs: Long,
        newWidth: Float,
        screenWidth: Float,
        durationMs: Long,
        maxLanes: Int,
        nowMs: Long
    ): Int {
        val marginPx = 28f
        val newSpeed = (screenWidth + newWidth) / durationMs.toFloat()

        for (lane in 0 until maxLanes) {
            var ok = true
            for (existing in activeScrolls) {
                if (existing.lane != lane) continue
                val elapsed = (nowMs - existing.startMs).toFloat()
                val existingSpeed = (screenWidth + existing.textWidth) / existing.durationMs.toFloat()
                val existingTailX = screenWidth - existingSpeed * elapsed + existing.textWidth
                if (existingTailX + marginPx > screenWidth) {
                    ok = false
                    break
                }
                val remainingMs = (existing.startMs + existing.durationMs - startMs).toFloat()
                if (remainingMs > 0f) {
                    val newReachAtEnd = screenWidth - newSpeed * remainingMs
                    if (newReachAtEnd < marginPx) {
                        ok = false
                        break
                    }
                }
            }
            if (ok) return lane
        }
        return -1
    }

    private fun getOrParseSvgPath(svg: String): CachedSvgPath? {
        return svgCache.getOrPut(svg) {
            parseBasicSvgPath(svg)
        }
    }

    private fun parseBasicSvgPath(svg: String): CachedSvgPath? {
        val tokenRegex = Regex("""([MLQCZmlqcz])|(-?\d+(?:\.\d+)?)""")
        val tokens = tokenRegex.findAll(svg).map { it.value }.toList()
        if (tokens.isEmpty()) return null

        val path = Path()
        var idx = 0
        var cmd = ""
        fun nextFloat(): Float? {
            if (idx >= tokens.size) return null
            val v = tokens[idx].toFloatOrNull() ?: return null
            idx++
            return v
        }

        while (idx < tokens.size) {
            val t = tokens[idx]
            if (t.length == 1 && t[0].isLetter()) {
                cmd = t
                idx++
                if (cmd.equals("Z", ignoreCase = true)) {
                    path.close()
                }
                continue
            }
            when (cmd) {
                "M" -> {
                    val x = nextFloat() ?: break
                    val y = nextFloat() ?: break
                    path.moveTo(x, y)
                    cmd = "L"
                }
                "L" -> {
                    val x = nextFloat() ?: break
                    val y = nextFloat() ?: break
                    path.lineTo(x, y)
                }
                "Q" -> {
                    val x1 = nextFloat() ?: break
                    val y1 = nextFloat() ?: break
                    val x2 = nextFloat() ?: break
                    val y2 = nextFloat() ?: break
                    path.quadTo(x1, y1, x2, y2)
                }
                "C" -> {
                    val x1 = nextFloat() ?: break
                    val y1 = nextFloat() ?: break
                    val x2 = nextFloat() ?: break
                    val y2 = nextFloat() ?: break
                    val x3 = nextFloat() ?: break
                    val y3 = nextFloat() ?: break
                    path.cubicTo(x1, y1, x2, y2, x3, y3)
                }
                else -> idx++
            }
        }
        val len = PathMeasure(path, false).length
        return if (len > 0f) CachedSvgPath(path, len) else null
    }
}
