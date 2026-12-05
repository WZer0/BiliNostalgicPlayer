package com.rin.bilicacheplayer.io

import android.os.ParcelFileDescriptor
import com.rin.bilicacheplayer.data.BiliDirectoryScanner
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

class DirectFileProvider : BiliFileProvider {
    override fun isReady(): Boolean = true

    override fun scanDownloadDir(rootPath: String): String {
        if (rootPath.contains("..")) return "[]"
        return BiliDirectoryScanner.scanToJson(File(rootPath))
    }

    override fun openReadOnly(path: String): ParcelFileDescriptor? {
        if (path.contains("..")) return null
        val file = File(path)
        if (!file.isFile || !file.canRead()) return null
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (_: Throwable) {
            null
        }
    }

    override fun openInputStream(path: String): InputStream? {
        if (path.contains("..")) return null
        val file = File(path)
        if (!file.isFile || !file.canRead()) return null
        return try {
            FileInputStream(file)
        } catch (_: Throwable) {
            null
        }
    }

    override fun directoryExists(path: String): Boolean {
        if (path.contains("..")) return false
        val dir = File(path)
        return dir.exists() && dir.isDirectory
    }

    override fun resolveHttpUrl(path: String, fallbackServer: LocalMediaServer): String {
        return fallbackServer.registerFile(path)
    }
}
