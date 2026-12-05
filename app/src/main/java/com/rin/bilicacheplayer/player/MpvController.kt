package com.rin.bilicacheplayer.player

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.rin.bilicacheplayer.model.BiliQualityStream
import com.rin.bilicacheplayer.model.StreamType
import dev.jdtech.mpv.MPVLib
import java.util.concurrent.Executors

class MpvController(
    context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onPositionChanged(positionMs: Long)
        fun onDurationChanged(durationMs: Long)
        fun onPauseChanged(paused: Boolean)
        fun onSpeedChanged(speed: Double)
        fun onVideoAspectChanged(aspect: Float)
        fun onEndOfFile()
        fun onPlaybackError(message: String)
    }

    companion object {
        internal fun buildDashEdlUrl(videoUrl: String, audioUrl: String): String {
            val vLen = videoUrl.toByteArray(Charsets.UTF_8).size
            val aLen = audioUrl.toByteArray(Charsets.UTF_8).size
            return "edl://%$vLen%$videoUrl;!new_stream;%$aLen%$audioUrl"
        }

        internal fun buildSegmentedEdlUrl(urls: List<String>): String {
            return if (urls.size == 1) {
                urls[0]
            } else {
                "edl://" + urls.joinToString(";") { u ->
                    "%${u.toByteArray(Charsets.UTF_8).size}%$u"
                }
            }
        }
    }

    private var mpv: MPVLib? = null
    private var attachedSurfaceView: SurfaceView? = null
    private var isInitialized = false
    private var pendingStream: PendingPlay? = null

    @Volatile
    private var isDestroyed = false

    @Volatile
    private var latestRequestedSpeed = 1.0

    @Volatile
    private var expectedDashAudioUrl: String? = null

    private val cmdExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mpv-cmd").apply { isDaemon = true }
    }

    private data class PendingPlay(
        val stream: BiliQualityStream,
        val urlResolver: (String) -> String
    )

    private val eventObserver = object : MPVLib.EventObserver {
        override fun event(eventId: Int) {
            if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED) {
                val fallbackAudio = expectedDashAudioUrl
                expectedDashAudioUrl = null
                if (fallbackAudio != null) {
                    val aid = mpv?.getPropertyInt("aid")
                    if (aid == null || aid <= 0) {
                        mpv?.command(arrayOf("audio-add", fallbackAudio, "select"))
                    }
                }
                val dur = mpv?.getPropertyDouble("duration") ?: 0.0
                if (dur > 0.0) {
                    listener.onDurationChanged((dur * 1000.0).toLong())
                }
                val aspect = mpv?.getPropertyDouble("video-params/aspect") ?: 0.0
                if (aspect > 0.1) {
                    listener.onVideoAspectChanged(aspect.toFloat())
                }
            }
        }

        override fun eventEndFile(reason: Int, error: Int) {
            when (reason) {
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF -> {
                    listener.onEndOfFile()
                }
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR -> {
                    listener.onPlaybackError("播放失败 (mpv error: $error)")
                }
            }
        }

        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> listener.onPositionChanged((value * 1000.0).toLong().coerceAtLeast(0L))
                "duration" -> if (value > 0.0) listener.onDurationChanged((value * 1000.0).toLong())
                "speed" -> listener.onSpeedChanged(value)
                "video-params/aspect" -> if (value > 0.1) listener.onVideoAspectChanged(value.toFloat())
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> listener.onPauseChanged(value)
                "eof-reached" -> if (value) listener.onEndOfFile()
            }
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val instance = mpv ?: return
            instance.attachSurface(holder.surface)
            instance.setPropertyString("vo", "gpu")
            pendingStream?.let { pending ->
                pendingStream = null
                loadStreamInternal(pending.stream, pending.urlResolver)
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            val instance = mpv ?: return
            if (width > 0 && height > 0) {
                instance.setPropertyString("android-surface-size", "${width}x${height}")
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            val instance = mpv ?: return
            instance.setPropertyString("vo", "null")
            instance.detachSurface()
        }
    }

    init {
        val instance = MPVLib.create(context)
        if (instance == null) {
            listener.onPlaybackError("无法初始化 libmpv 播放内核")
        } else {
            mpv = instance
            configureOptions(instance)
            instance.init()
            instance.addObserver(eventObserver)
            observeProperties(instance)
            isInitialized = true
        }
    }

    private fun configureOptions(instance: MPVLib) {
        instance.setOptionString("profile", "fast")
        instance.setOptionString("vo", "gpu")
        instance.setOptionString("gpu-context", "android")
        instance.setOptionString("opengl-es", "yes")
        instance.setOptionString("hwdec", "mediacodec,mediacodec-copy")
        instance.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        instance.setOptionString("ao", "aaudio,audiotrack,opensles")
        instance.setOptionString("af", "scaletempo=stride=30:overlap=0.20:search=14")
        instance.setOptionString("audio-pitch-correction", "yes")
        instance.setOptionString("video-sync", "audio")
        instance.setOptionString("autosync", "30")
        instance.setOptionString("framedrop", "vo")
        instance.setOptionString("audio-buffer", "0.05")
        instance.setOptionString("cache", "yes")
        instance.setOptionString("keep-open", "no")
        instance.setOptionString("demuxer-max-bytes", "64MiB")
        instance.setOptionString("demuxer-max-back-bytes", "32MiB")
        instance.setOptionString("force-seekable", "yes")
        instance.setOptionString("ytdl", "no")
        instance.setOptionString("config", "no")
        instance.setOptionString("sub-auto", "no")
        instance.setOptionString("tls-verify", "no")
    }

    private fun observeProperties(instance: MPVLib) {
        instance.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        instance.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("video-params/aspect", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
    }

    fun attachSurfaceView(surfaceView: SurfaceView) {
        if (attachedSurfaceView === surfaceView) return
        attachedSurfaceView?.holder?.removeCallback(surfaceCallback)
        attachedSurfaceView = surfaceView
        surfaceView.holder.addCallback(surfaceCallback)
        val surface = surfaceView.holder.surface
        if (surface != null && surface.isValid) {
            mpv?.attachSurface(surface)
            mpv?.setPropertyString("vo", "gpu")
        }
    }

    fun playStream(stream: BiliQualityStream, urlResolver: (String) -> String) {
        val surface = attachedSurfaceView?.holder?.surface
        if (surface == null || !surface.isValid) {
            pendingStream = PendingPlay(stream, urlResolver)
            return
        }
        loadStreamInternal(stream, urlResolver)
    }

    private fun loadStreamInternal(stream: BiliQualityStream, urlResolver: (String) -> String) {
        val instance = mpv ?: return
        if (!isInitialized) return

        when (stream.streamType) {
            StreamType.DASH -> {
                val videoPath = stream.videoPath ?: return
                val videoUrl = urlResolver(videoPath)
                val audioUrl = stream.audioPath?.let { urlResolver(it) }
                expectedDashAudioUrl = audioUrl
                val target = if (audioUrl != null) {
                    buildDashEdlUrl(videoUrl, audioUrl)
                } else {
                    videoUrl
                }
                instance.command(arrayOf("loadfile", target, "replace"))
            }
            StreamType.SEGMENTED -> {
                expectedDashAudioUrl = null
                val urls = stream.segmentPaths.map { urlResolver(it) }
                if (urls.isEmpty()) return
                val target = buildSegmentedEdlUrl(urls)
                instance.command(arrayOf("loadfile", target, "replace"))
            }
        }
        instance.setPropertyBoolean("pause", false)
    }

    fun setPaused(paused: Boolean) {
        if (isDestroyed) return
        cmdExecutor.execute {
            if (!isDestroyed) {
                try {
                    mpv?.setPropertyBoolean("pause", paused)
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun seekToMs(positionMs: Long) {
        if (isDestroyed) return
        val sec = (positionMs.coerceAtLeast(0L)) / 1000.0
        cmdExecutor.execute {
            if (!isDestroyed) {
                try {
                    mpv?.command(arrayOf("seek", sec.toString(), "absolute"))
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun setSpeed(speed: Double) {
        if (isDestroyed) return
        val clamped = speed.coerceIn(0.25, 4.0)
        latestRequestedSpeed = clamped
        cmdExecutor.execute {
            if (!isDestroyed) {
                try {
                    mpv?.setPropertyDouble("speed", latestRequestedSpeed)
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun destroy() {
        isDestroyed = true
        cmdExecutor.shutdownNow()
        attachedSurfaceView?.holder?.removeCallback(surfaceCallback)
        attachedSurfaceView = null
        val instance = mpv ?: return
        mpv = null
        try {
            instance.removeObserver(eventObserver)
            instance.setPropertyString("vo", "null")
            instance.detachSurface()
            instance.destroy()
        } catch (_: Throwable) {
        }
    }
}
