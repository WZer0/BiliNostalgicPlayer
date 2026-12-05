package com.rin.bilicacheplayer.player

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.rin.bilicacheplayer.BiliCacheApp
import com.rin.bilicacheplayer.danmaku.DanmakuOverlayView
import com.rin.bilicacheplayer.danmaku.DanmakuParser
import com.rin.bilicacheplayer.danmaku.DanmakuSettings
import com.rin.bilicacheplayer.danmaku.ParsedDanmaku
import com.rin.bilicacheplayer.model.BiliEpisode
import com.rin.bilicacheplayer.ui.theme.BiliCachePlayerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt

class PlayerActivity : ComponentActivity(), MpvController.Listener {

    private lateinit var app: BiliCacheApp
    private lateinit var audioManager: AudioManager
    private var mpvController: MpvController? = null
    private var danmakuOverlayView: DanmakuOverlayView? = null

    private var groupTitle by mutableStateOf("")
    private var episodes by mutableStateOf<List<BiliEpisode>>(emptyList())
    private var currentEpisodeIndex by mutableIntStateOf(0)
    private var currentQualityIndex by mutableIntStateOf(0)

    private var positionMs by mutableLongStateOf(0L)
    private var durationMs by mutableLongStateOf(0L)
    private var isPaused by mutableStateOf(false)
    private var baseSpeed by mutableFloatStateOf(1.0f)
    private var isLongPressBoosted by mutableStateOf(false)
    private var danmakuSettings by mutableStateOf(DanmakuSettings())
    private var danmakuTotalCount by mutableIntStateOf(0)
    private var errorMessage by mutableStateOf<String?>(null)

    private var brightnessFraction by mutableFloatStateOf(0.5f)
    private var volumeFraction by mutableFloatStateOf(0.5f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as BiliCacheApp
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        setupFullscreen()
        initBrightnessAndVolume()
        danmakuSettings = app.settingsStore.getDanmakuSettings()

        val group = PlaybackSessionStore.currentGroup
        if (group == null || group.episodes.isEmpty()) {
            finish()
            return
        }

        groupTitle = group.title
        episodes = group.episodes
        currentEpisodeIndex = PlaybackSessionStore.initialEpisodeIndex
            .coerceIn(0, (episodes.size - 1).coerceAtLeast(0))

        mpvController = MpvController(this, this)

        setContent {
            BiliCachePlayerTheme {
                PlayerScreen(
                    groupTitle = groupTitle,
                    episodes = episodes,
                    currentEpisodeIndex = currentEpisodeIndex,
                    currentQualityIndex = currentQualityIndex,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    isPaused = isPaused,
                    baseSpeed = baseSpeed,
                    isLongPressBoosted = isLongPressBoosted,
                    danmakuSettings = danmakuSettings,
                    danmakuTotalCount = danmakuTotalCount,
                    errorMessage = errorMessage,
                    brightnessFraction = brightnessFraction,
                    volumeFraction = volumeFraction,
                    onAttachSurfaceView = { sv ->
                        mpvController?.attachSurfaceView(sv)
                    },
                    onAttachDanmakuView = { dv ->
                        danmakuOverlayView = dv
                        dv.updateSettings(danmakuSettings)
                        dv.setPlaybackSpeed(activeSpeed())
                        dv.setPlaying(!isPaused)
                        if (positionMs > 0L) dv.updateVideoPosition(positionMs)
                    },
                    onBack = { finish() },
                    onTogglePlayPause = {
                        val targetPause = !isPaused
                        isPaused = targetPause
                        mpvController?.setPaused(targetPause)
                        danmakuOverlayView?.setPlaying(!targetPause)
                    },
                    onSeekTo = { ms ->
                        positionMs = ms
                        mpvController?.seekToMs(ms)
                        danmakuOverlayView?.onSeek(ms)
                    },
                    onSelectEpisode = { idx ->
                        playEpisodeAt(idx, 0)
                    },
                    onSelectQuality = { qIdx ->
                        playEpisodeAt(currentEpisodeIndex, qIdx)
                    },
                    onSelectBaseSpeed = { spd ->
                        baseSpeed = spd
                        if (!isLongPressBoosted) {
                            mpvController?.setSpeed(spd.toDouble())
                        }
                    },
                    onLongPressBoostChange = { boosted ->
                        isLongPressBoosted = boosted
                        val target = if (boosted) {
                            if (baseSpeed >= 2.0f) 3.0f else 2.0f
                        } else {
                            baseSpeed
                        }
                        mpvController?.setSpeed(target.toDouble())
                    },
                    onAdjustBrightness = { fraction ->
                        val clamped = fraction.coerceIn(0.01f, 1.0f)
                        brightnessFraction = clamped
                        val lp = window.attributes
                        lp.screenBrightness = clamped
                        window.attributes = lp
                        clamped
                    },
                    onAdjustVolume = { fraction ->
                        val clamped = fraction.coerceIn(0f, 1f)
                        volumeFraction = clamped
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val targetIndex = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
                        clamped
                    },
                    onUpdateDanmakuSettings = { newSettings ->
                        danmakuSettings = newSettings
                        app.settingsStore.saveDanmakuSettings(newSettings)
                        danmakuOverlayView?.updateSettings(newSettings)
                    }
                )
            }
        }

        playEpisodeAt(currentEpisodeIndex, 0)
    }

    private fun setupFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun initBrightnessAndVolume() {
        val currentWinBrightness = window.attributes.screenBrightness
        brightnessFraction = if (currentWinBrightness >= 0f) {
            currentWinBrightness.coerceIn(0.01f, 1f)
        } else {
            val sys = try {
                Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            } catch (_: Throwable) {
                128
            }
            (sys / 255f).coerceIn(0.05f, 1f)
        }

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeFraction = (curVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    private fun playEpisodeAt(epIndex: Int, qualityIndex: Int) {
        val ep = episodes.getOrNull(epIndex) ?: return
        currentEpisodeIndex = epIndex
        val qIdx = qualityIndex.coerceIn(0, (ep.qualities.size - 1).coerceAtLeast(0))
        currentQualityIndex = qIdx
        positionMs = 0L
        durationMs = ep.totalTimeMillis
        errorMessage = null

        val stream = ep.qualities.getOrNull(qIdx)
        if (stream == null) {
            errorMessage = "该视频没有可播放的媒体分段（可能是未完成缓存）"
            return
        }
        if (stream.isDrmProtected) {
            errorMessage = "该视频受 B站 DRM 加密保护，无法离线解密播放"
            return
        }

        mpvController?.playStream(stream) { path -> app.resolveMediaUrl(path) }
        mpvController?.setSpeed(activeSpeed().toDouble())
        loadDanmakuForEpisode(ep)
    }

    private fun loadDanmakuForEpisode(ep: BiliEpisode) {
        val dmPath = ep.danmakuPath
        if (dmPath.isNullOrBlank()) {
            danmakuTotalCount = 0
            danmakuOverlayView?.setDanmakuData(ParsedDanmaku())
            return
        }

        lifecycleScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                try {
                    val stream = app.activeFileProvider().openInputStream(dmPath)
                    if (stream != null) {
                        stream.use { DanmakuParser.parse(it) }
                    } else {
                        val file = File(dmPath)
                        if (file.isFile && file.canRead()) {
                            FileInputStream(file).use { input ->
                                DanmakuParser.parse(input)
                            }
                        } else {
                            ParsedDanmaku()
                        }
                    }
                } catch (_: Throwable) {
                    ParsedDanmaku()
                }
            }
            danmakuTotalCount = parsed.totalCount
            danmakuOverlayView?.setDanmakuData(parsed)
            danmakuOverlayView?.onSeek(positionMs)
        }
    }

    private fun activeSpeed(): Float {
        return if (isLongPressBoosted) {
            if (baseSpeed >= 2.0f) 3.0f else 2.0f
        } else {
            baseSpeed
        }
    }

    override fun onPositionChanged(positionMs: Long) {
        runOnUiThread {
            this.positionMs = positionMs
            danmakuOverlayView?.updateVideoPosition(positionMs)
        }
    }

    override fun onDurationChanged(durationMs: Long) {
        runOnUiThread {
            if (durationMs > 0L) this.durationMs = durationMs
        }
    }

    override fun onPauseChanged(paused: Boolean) {
        runOnUiThread {
            this.isPaused = paused
            danmakuOverlayView?.setPlaying(!paused)
        }
    }

    override fun onSpeedChanged(speed: Double) {
        runOnUiThread {
            danmakuOverlayView?.setPlaybackSpeed(speed.toFloat())
        }
    }

    override fun onVideoAspectChanged(aspect: Float) {
        runOnUiThread {
            danmakuOverlayView?.setVideoAspectRatio(aspect)
        }
    }

    override fun onEndOfFile() {
        runOnUiThread {
            val nextPlayable = (currentEpisodeIndex + 1 until episodes.size)
                .firstOrNull { episodes[it].hasPlayableMedia }
            if (nextPlayable != null) {
                playEpisodeAt(nextPlayable, 0)
            } else {
                isPaused = true
                danmakuOverlayView?.setPlaying(false)
            }
        }
    }

    override fun onPlaybackError(message: String) {
        runOnUiThread {
            errorMessage = message
        }
    }

    override fun onPause() {
        super.onPause()
        if (!isPaused) {
            mpvController?.setPaused(true)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mpvController?.destroy()
        mpvController = null
    }
}
