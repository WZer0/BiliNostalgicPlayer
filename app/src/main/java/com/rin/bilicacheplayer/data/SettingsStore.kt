package com.rin.bilicacheplayer.data

import android.content.Context
import com.rin.bilicacheplayer.danmaku.DanmakuSettings

class SettingsStore(context: Context) {

    companion object {
        const val DEFAULT_BILI_DOWNLOAD_PATH = "/storage/emulated/0/Android/data/tv.danmaku.bili/download"
        private const val PREFS_NAME = "bili_cache_player_prefs"
        private const val KEY_ROOT_PATH = "cache_root_path"
        private const val KEY_DM_ENABLED = "dm_enabled"
        private const val KEY_DM_FONT_SCALE = "dm_font_scale"
        private const val KEY_DM_ALPHA = "dm_alpha"
        private const val KEY_DM_DISPLAY_AREA = "dm_display_area"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getCacheRootPath(): String {
        return prefs.getString(KEY_ROOT_PATH, DEFAULT_BILI_DOWNLOAD_PATH)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_BILI_DOWNLOAD_PATH
    }

    fun saveCacheRootPath(path: String) {
        prefs.edit().putString(KEY_ROOT_PATH, path.trim().ifEmpty { DEFAULT_BILI_DOWNLOAD_PATH }).apply()
    }

    fun getDanmakuSettings(): DanmakuSettings {
        return DanmakuSettings(
            enabled = prefs.getBoolean(KEY_DM_ENABLED, true),
            fontScale = prefs.getFloat(KEY_DM_FONT_SCALE, 1.0f).coerceIn(0.6f, 1.8f),
            alpha = prefs.getFloat(KEY_DM_ALPHA, 0.85f).coerceIn(0.2f, 1.0f),
            displayArea = prefs.getFloat(KEY_DM_DISPLAY_AREA, 0.75f).coerceIn(0.25f, 1.0f)
        )
    }

    fun saveDanmakuSettings(settings: DanmakuSettings) {
        prefs.edit()
            .putBoolean(KEY_DM_ENABLED, settings.enabled)
            .putFloat(KEY_DM_FONT_SCALE, settings.fontScale)
            .putFloat(KEY_DM_ALPHA, settings.alpha)
            .putFloat(KEY_DM_DISPLAY_AREA, settings.displayArea)
            .apply()
    }
}
