package com.rin.bilicacheplayer.io

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import com.rin.bilicacheplayer.data.BiliDirectoryScanner
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.system.exitProcess

@Keep
class BiliFileUserService @Keep constructor() : IBiliFileService.Stub() {

    @Keep
    constructor(context: Context) : this()

    override fun destroy() {
        exitProcess(0)
    }

    override fun scanDownloadDirPipe(rootPath: String?): ParcelFileDescriptor? {
        if (rootPath.isNullOrBlank() || rootPath.contains("..")) return null
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]

        thread(isDaemon = true, name = "bili-scan-pipe") {
            try {
                val json = BiliDirectoryScanner.scanToJson(File(rootPath))
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            } catch (_: Throwable) {
                try {
                    writeEnd.close()
                } catch (_: IOException) {
                }
            }
        }
        return readEnd
    }

    override fun openReadOnly(path: String?): ParcelFileDescriptor? {
        if (path.isNullOrBlank() || path.contains("..")) return null
        val file = File(path)
        if (!file.isFile || !file.canRead()) return null
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (_: Throwable) {
            null
        }
    }

    override fun directoryExists(path: String?): Boolean {
        if (path.isNullOrBlank() || path.contains("..")) return false
        val dir = File(path)
        return dir.exists() && dir.isDirectory
    }
}
