package com.rin.bilicacheplayer

import android.app.Application
import com.rin.bilicacheplayer.data.SettingsStore
import com.rin.bilicacheplayer.io.BiliFileProvider
import com.rin.bilicacheplayer.io.DirectFileProvider
import com.rin.bilicacheplayer.io.LocalMediaServer
import com.rin.bilicacheplayer.io.ShizukuFileManager

class BiliCacheApp : Application() {

    lateinit var shizukuManager: ShizukuFileManager
        private set

    lateinit var directFileProvider: DirectFileProvider
        private set

    lateinit var localMediaServer: LocalMediaServer
        private set

    lateinit var settingsStore: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        shizukuManager = ShizukuFileManager(this)
        directFileProvider = DirectFileProvider()
        localMediaServer = LocalMediaServer.fromFileProvider { activeFileProvider() }

        shizukuManager.init()
        localMediaServer.start()
    }

    fun activeFileProvider(): BiliFileProvider {
        return if (shizukuManager.isReady()) shizukuManager else directFileProvider
    }

    fun resolveMediaUrl(path: String): String {
        return activeFileProvider().resolveHttpUrl(path, localMediaServer)
    }

    override fun onTerminate() {
        super.onTerminate()
        localMediaServer.close()
        shizukuManager.release()
    }
}
