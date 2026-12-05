package com.rin.bilicacheplayer.player

import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.rin.bilicacheplayer.danmaku.DanmakuOverlayView
import com.rin.bilicacheplayer.danmaku.DanmakuSettings
import com.rin.bilicacheplayer.model.BiliEpisode
import com.rin.bilicacheplayer.model.BiliQualityStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class SidePanel {
    NONE,
    DANMAKU,
    EPISODES,
    QUALITY,
    SPEED
}

private enum class GestureMode {
    NONE,
    LONG_PRESS,
    SEEK,
    BRIGHTNESS,
    VOLUME
}

@Composable
fun PlayerScreen(
    groupTitle: String,
    episodes: List<BiliEpisode>,
    currentEpisodeIndex: Int,
    currentQualityIndex: Int,
    positionMs: Long,
    durationMs: Long,
    isPaused: Boolean,
    baseSpeed: Float,
    isLongPressBoosted: Boolean,
    danmakuSettings: DanmakuSettings,
    danmakuTotalCount: Int,
    errorMessage: String?,
    brightnessFraction: Float,
    volumeFraction: Float,
    onAttachSurfaceView: (SurfaceView) -> Unit,
    onAttachDanmakuView: (DanmakuOverlayView) -> Unit,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onSelectQuality: (Int) -> Unit,
    onSelectBaseSpeed: (Float) -> Unit,
    onLongPressBoostChange: (Boolean) -> Unit,
    onAdjustBrightness: (Float) -> Float,
    onAdjustVolume: (Float) -> Float,
    onUpdateDanmakuSettings: (DanmakuSettings) -> Unit
) {
    var controlsVisible by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf(SidePanel.NONE) }
    var isScrubbingSlider by remember { mutableStateOf(false) }
    var sliderPreviewMs by remember { mutableLongStateOf(0L) }

    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<String?>(null) }
    var gestureSeekPreviewMs by remember { mutableStateOf<Long?>(null) }

    val currentEpisode = episodes.getOrNull(currentEpisodeIndex)
    val qualities: List<BiliQualityStream> = currentEpisode?.qualities.orEmpty()
    val currentQuality = qualities.getOrNull(currentQualityIndex)

    val latestPaused by rememberUpdatedState(isPaused)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestPositionMs by rememberUpdatedState(positionMs)
    val latestBrightness by rememberUpdatedState(brightnessFraction)
    val latestVolume by rememberUpdatedState(volumeFraction)

    // Auto-hide overlay controls after 4 seconds of playback
    LaunchedEffect(controlsVisible, isPaused, activePanel, isScrubbingSlider) {
        if (controlsVisible && !isPaused && activePanel == SidePanel.NONE && !isScrubbingSlider) {
            delay(4000L)
            controlsVisible = false
        }
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val edgeHorizontalPx = remember(density) { with(density) { 48.dp.toPx() } }
    val edgeTopPx = remember(density) { with(density) { 56.dp.toPx() } }
    val edgeBottomPx = remember(density) { with(density) { 36.dp.toPx() } }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var pendingSingleTapJob by remember { mutableStateOf<Job?>(null) }
    var lastTapUpTime by remember { mutableLongStateOf(0L) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. libmpv Video Surface
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).also { sv ->
                    onAttachSurfaceView(sv)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Native Danmaku Canvas Overlay (normal + Mode 7 advanced danmaku)
        AndroidView(
            factory = { ctx ->
                DanmakuOverlayView(ctx).also { dv ->
                    onAttachDanmakuView(dv)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 3. Unified Gesture Surface (Long-press speedup, left brightness, right volume, horizontal seek, tap/double-tap)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val viewW = size.width.toFloat().coerceAtLeast(1f)
                        val viewH = size.height.toFloat().coerceAtLeast(1f)

                        // Ignore touches inside system edge-gesture zones (back swipe / status / nav bar)
                        if (downPos.x < edgeHorizontalPx ||
                            downPos.x > viewW - edgeHorizontalPx ||
                            downPos.y < edgeTopPx ||
                            downPos.y > viewH - edgeBottomPx
                        ) {
                            return@awaitEachGesture
                        }

                        var mode = GestureMode.NONE
                        var movedPastSlop = false
                        var startBrightness = latestBrightness
                        var startVolume = latestVolume
                        val startPosMs = latestPositionMs
                        var seekTargetMs = startPosMs

                        val longPressJob = scope.launch {
                            delay(260L)
                            if (!movedPastSlop) {
                                mode = GestureMode.LONG_PRESS
                                if (controlsVisible) controlsVisible = false
                                if (activePanel != SidePanel.NONE) activePanel = SidePanel.NONE
                                onLongPressBoostChange(true)
                            }
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                val isCancelled = change.isConsumed || (!change.pressed && !change.changedToUpIgnoreConsumed())
                                if (!change.pressed || isCancelled) {
                                    longPressJob.cancel()
                                    when (mode) {
                                        GestureMode.LONG_PRESS -> {
                                            mode = GestureMode.NONE
                                            onLongPressBoostChange(false)
                                        }
                                        GestureMode.SEEK -> {
                                            gestureSeekPreviewMs = null
                                            gestureHudText = null
                                            gestureHudIcon = null
                                            if (!isCancelled) {
                                                onSeekTo(seekTargetMs)
                                            }
                                        }
                                        GestureMode.BRIGHTNESS -> {
                                            if (isCancelled) {
                                                onAdjustBrightness(startBrightness)
                                            }
                                            gestureHudText = null
                                            gestureHudIcon = null
                                        }
                                        GestureMode.VOLUME -> {
                                            if (isCancelled) {
                                                onAdjustVolume(startVolume)
                                            }
                                            gestureHudText = null
                                            gestureHudIcon = null
                                        }
                                        GestureMode.NONE -> {
                                            if (!movedPastSlop) {
                                                if (activePanel != SidePanel.NONE) {
                                                    activePanel = SidePanel.NONE
                                                } else {
                                                    val now = System.currentTimeMillis()
                                                    if (now - lastTapUpTime <= 240L) {
                                                        pendingSingleTapJob?.cancel()
                                                        lastTapUpTime = 0L
                                                        onTogglePlayPause()
                                                    } else {
                                                        lastTapUpTime = now
                                                        pendingSingleTapJob?.cancel()
                                                        pendingSingleTapJob = scope.launch {
                                                            delay(240L)
                                                            controlsVisible = !controlsVisible
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    break
                                }

                                val dx = change.position.x - downPos.x
                                val dy = change.position.y - downPos.y

                                if (!movedPastSlop && hypot(dx, dy) > touchSlop) {
                                    movedPastSlop = true
                                    longPressJob.cancel()
                                    if (mode == GestureMode.NONE) {
                                        mode = when {
                                            abs(dx) >= abs(dy) -> GestureMode.SEEK
                                            downPos.x < viewW * 0.5f -> {
                                                startBrightness = latestBrightness
                                                GestureMode.BRIGHTNESS
                                            }
                                            else -> {
                                                startVolume = latestVolume
                                                GestureMode.VOLUME
                                            }
                                        }
                                    }
                                }

                                when (mode) {
                                    GestureMode.SEEK -> {
                                        change.consume()
                                        val dur = latestDurationMs
                                        if (dur > 0L) {
                                            val spanMs = minOf(dur, 180_000L).coerceAtLeast(30_000L)
                                            val deltaMs = ((dx / viewW) * spanMs).toLong()
                                            seekTargetMs = (startPosMs + deltaMs).coerceIn(0L, dur)
                                            gestureSeekPreviewMs = seekTargetMs
                                            val sign = if (deltaMs >= 0) "+" else "-"
                                            val deltaSec = abs(deltaMs) / 1000L
                                            gestureHudIcon = "seek"
                                            gestureHudText = "${formatDuration(seekTargetMs)} / ${formatDuration(dur)} ($sign${deltaSec}s)"
                                        }
                                    }
                                    GestureMode.BRIGHTNESS -> {
                                        change.consume()
                                        val delta = -dy / (viewH * 0.72f)
                                        val applied = onAdjustBrightness((startBrightness + delta).coerceIn(0.01f, 1.0f))
                                        gestureHudIcon = "brightness"
                                        gestureHudText = "亮度 ${(applied * 100f).roundToInt()}%"
                                    }
                                    GestureMode.VOLUME -> {
                                        change.consume()
                                        val delta = -dy / (viewH * 0.72f)
                                        val applied = onAdjustVolume((startVolume + delta).coerceIn(0f, 1f))
                                        gestureHudIcon = "volume"
                                        gestureHudText = "音量 ${(applied * 100f).roundToInt()}%"
                                    }
                                    GestureMode.LONG_PRESS -> {
                                        change.consume()
                                    }
                                    GestureMode.NONE -> Unit
                                }
                            }
                        } finally {
                            longPressJob.cancel()
                            if (mode == GestureMode.LONG_PRESS) {
                                onLongPressBoostChange(false)
                            }
                        }
                    }
                }
        )

        // 4. Long-press 2x/3x speed pill indicator
        AnimatedVisibility(
            visible = isLongPressBoosted,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
        ) {
            val boosted = if (baseSpeed >= 2.0f) 3.0f else 2.0f
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = null,
                        tint = Color(0xFFFB7299),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "倍速播放中 ${formatSpeed(boosted)}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 5. Center Gesture HUD (Seek / Brightness / Volume)
        if (gestureHudText != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val icon = when (gestureHudIcon) {
                        "brightness" -> Icons.Default.BrightnessHigh
                        "volume" -> Icons.AutoMirrored.Filled.VolumeUp
                        else -> Icons.Default.FastForward
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color(0xFFFB7299),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = gestureHudText.orEmpty(),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 6. Error / DRM notice overlay
        if (errorMessage != null) {
            Surface(
                color = Color(0xCC181A20),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(32.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = errorMessage,
                        color = Color.White,
                        fontSize = 15.sp
                    )
                }
            }
        }

        // 7. Top & Bottom Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible && activePanel == SidePanel.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = groupTitle,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (currentEpisode != null) {
                            val sub = buildString {
                                append(currentEpisode.episodeLabel)
                                if (danmakuTotalCount > 0) {
                                    append(" · ${danmakuTotalCount}条弹幕")
                                }
                            }
                            Text(
                                text = sub,
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (qualities.size > 1 && currentQuality != null) {
                        ControlChip(
                            label = currentQuality.qualityLabel,
                            icon = Icons.Default.HighQuality,
                            onClick = { activePanel = SidePanel.QUALITY }
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    if (episodes.size > 1) {
                        ControlChip(
                            label = "选集",
                            icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                            onClick = { activePanel = SidePanel.EPISODES }
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    ControlChip(
                        label = formatSpeed(baseSpeed),
                        icon = Icons.Default.Speed,
                        onClick = { activePanel = SidePanel.SPEED }
                    )
                    Spacer(Modifier.width(4.dp))

                    IconButton(onClick = { activePanel = SidePanel.DANMAKU }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "弹幕设置",
                            tint = Color.White
                        )
                    }
                }

                // Bottom gradient bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    val displayPos = when {
                        gestureSeekPreviewMs != null -> gestureSeekPreviewMs!!
                        isScrubbingSlider -> sliderPreviewMs
                        else -> positionMs
                    }
                    val sliderMax = durationMs.coerceAtLeast(1L).toFloat()
                    val sliderVal = displayPos.coerceIn(0L, durationMs.coerceAtLeast(1L)).toFloat()

                    Slider(
                        value = sliderVal,
                        onValueChange = { v ->
                            isScrubbingSlider = true
                            sliderPreviewMs = v.toLong()
                        },
                        onValueChangeFinished = {
                            isScrubbingSlider = false
                            onSeekTo(sliderPreviewMs)
                        },
                        valueRange = 0f..sliderMax,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFFFB7299),
                            activeTrackColor = Color(0xFFFB7299),
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onTogglePlayPause) {
                            Icon(
                                imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPaused) "播放" else "暂停",
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        if (currentEpisodeIndex + 1 < episodes.size) {
                            IconButton(onClick = { onSelectEpisode(currentEpisodeIndex + 1) }) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "下一集",
                                    tint = Color.White
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${formatDuration(displayPos)} / ${formatDuration(durationMs)}",
                            color = Color.White,
                            fontSize = 13.sp
                        )

                        Spacer(Modifier.weight(1f))

                        IconButton(
                            onClick = {
                                onUpdateDanmakuSettings(
                                    danmakuSettings.copy(enabled = !danmakuSettings.enabled)
                                )
                            }
                        ) {
                            Icon(
                                imageVector = if (danmakuSettings.enabled) {
                                    Icons.Default.ClosedCaption
                                } else {
                                    Icons.Default.ClosedCaptionOff
                                },
                                contentDescription = "弹幕开关",
                                tint = if (danmakuSettings.enabled) Color(0xFFFB7299) else Color.White.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }

        // 8. Right-side Drawer Panels (Danmaku / Episodes / Quality / Speed)
        AnimatedVisibility(
            visible = activePanel != SidePanel.NONE,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Surface(
                color = Color(0xEB16181F),
                modifier = Modifier
                    .fillMaxHeight()
                    .width(310.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                when (activePanel) {
                    SidePanel.DANMAKU -> DanmakuSettingsPanel(
                        settings = danmakuSettings,
                        onUpdate = onUpdateDanmakuSettings
                    )
                    SidePanel.EPISODES -> EpisodePickerPanel(
                        episodes = episodes,
                        currentIndex = currentEpisodeIndex,
                        onSelect = { idx ->
                            activePanel = SidePanel.NONE
                            onSelectEpisode(idx)
                        }
                    )
                    SidePanel.QUALITY -> QualityPickerPanel(
                        qualities = qualities,
                        currentIndex = currentQualityIndex,
                        onSelect = { idx ->
                            activePanel = SidePanel.NONE
                            onSelectQuality(idx)
                        }
                    )
                    SidePanel.SPEED -> SpeedPickerPanel(
                        currentSpeed = baseSpeed,
                        onSelect = { spd ->
                            activePanel = SidePanel.NONE
                            onSelectBaseSpeed(spd)
                        }
                    )
                    SidePanel.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun ControlChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        color = Color.White.copy(alpha = 0.16f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(text = label, color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DanmakuSettingsPanel(
    settings: DanmakuSettings,
    onUpdate: (DanmakuSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "弹幕设置",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "显示弹幕", color = Color.White, fontSize = 14.sp)
            Switch(
                checked = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(enabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Color(0xFFFB7299)
                )
            )
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("弹幕字号", color = Color.White, fontSize = 14.sp)
                Text("${(settings.fontScale * 100).roundToInt()}%", color = Color(0xFFFB7299), fontSize = 13.sp)
            }
            Slider(
                value = settings.fontScale,
                onValueChange = { onUpdate(settings.copy(fontScale = it)) },
                valueRange = 0.6f..1.8f,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFFB7299),
                    activeTrackColor = Color(0xFFFB7299)
                )
            )
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("弹幕透明度", color = Color.White, fontSize = 14.sp)
                Text("${(settings.alpha * 100).roundToInt()}%", color = Color(0xFFFB7299), fontSize = 13.sp)
            }
            Slider(
                value = settings.alpha,
                onValueChange = { onUpdate(settings.copy(alpha = it)) },
                valueRange = 0.2f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFFB7299),
                    activeTrackColor = Color(0xFFFB7299)
                )
            )
        }

        Column {
            Text("显示区域", color = Color.White, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            val areas = listOf(
                0.25f to "1/4 屏",
                0.50f to "半屏",
                0.75f to "3/4 屏",
                1.00f to "全屏"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for ((value, label) in areas) {
                    val selected = abs(settings.displayArea - value) < 0.05f
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdate(settings.copy(displayArea = value)) },
                        label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFFB7299),
                            selectedLabelColor = Color.White,
                            labelColor = Color.White.copy(alpha = 0.8f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodePickerPanel(
    episodes: List<BiliEpisode>,
    currentIndex: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "选集 (${episodes.size})",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(episodes) { idx, ep ->
                val selected = idx == currentIndex
                Surface(
                    color = if (selected) Color(0x33FB7299) else Color.White.copy(alpha = 0.07f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = ep.hasPlayableMedia) { onSelect(idx) }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = ep.episodeLabel,
                            color = when {
                                !ep.hasPlayableMedia -> Color.White.copy(alpha = 0.35f)
                                selected -> Color(0xFFFB7299)
                                else -> Color.White
                            },
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!ep.hasPlayableMedia) {
                            Text(
                                text = "未完成缓存",
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityPickerPanel(
    qualities: List<BiliQualityStream>,
    currentIndex: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "清晰度",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold
        )
        qualities.forEachIndexed { idx, q ->
            val selected = idx == currentIndex
            Surface(
                color = if (selected) Color(0x33FB7299) else Color.White.copy(alpha = 0.07f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(idx) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = q.qualityLabel,
                            color = if (selected) Color(0xFFFB7299) else Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${q.codecHint} · ${formatBytes(q.totalBytes)}",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                    if (q.isDrmProtected) {
                        Text("DRM加密", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedPickerPanel(
    currentSpeed: Float,
    onSelect: (Float) -> Unit
) {
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "播放倍速",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold
        )
        speeds.forEach { spd ->
            val selected = abs(currentSpeed - spd) < 0.05f
            Surface(
                color = if (selected) Color(0x33FB7299) else Color.White.copy(alpha = 0.07f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(spd) }
            ) {
                Text(
                    text = formatSpeed(spd),
                    color = if (selected) Color(0xFFFB7299) else Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

private fun formatSpeed(speed: Float): String {
    return if (speed % 1f == 0f) "${speed.toInt()}.0x" else "${speed}x"
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        "%d:%02d:%02d".format(h, m, s)
    } else {
        "%02d:%02d".format(m, s)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        "%.2f GB".format(mb / 1024.0)
    } else {
        "%.1f MB".format(mb)
    }
}
