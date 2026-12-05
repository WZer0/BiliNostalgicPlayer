package com.rin.bilicacheplayer.io

import android.os.ParcelFileDescriptor
import java.io.InputStream

interface BiliFileProvider {
    fun isReady(): Boolean
    fun scanDownloadDir(rootPath: String): String
    fun openReadOnly(path: String): ParcelFileDescriptor?
    fun openInputStream(path: String): InputStream?
    fun directoryExists(path: String): Boolean
    fun resolveHttpUrl(path: String, fallbackServer: LocalMediaServer): String
}
