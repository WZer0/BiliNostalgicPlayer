package com.rin.bilicacheplayer.io

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.rin.bilicacheplayer.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

sealed interface ShizukuState {
    data object NotInstalled : ShizukuState
    data object NotRunning : ShizukuState
    data object PermissionDenied : ShizukuState
    data object Connecting : ShizukuState
    data object Ready : ShizukuState
    data class Error(val message: String) : ShizukuState
}

class ShizukuFileManager(private val appContext: Context) : BiliFileProvider {

    companion object {
        private const val REQUEST_CODE_SHIZUKU = 1001
        private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
        private const val PREFS_NAME = "bili_shizuku_prefs"
        private const val KEY_PREFER_SHELL_BRIDGE = "prefer_shell_bridge"
        private const val USER_SERVICE_TIMEOUT_MS = 1200L
        private const val BRIDGE_READY_TIMEOUT_MS = 6000L
    }

    private enum class BackendMode {
        NONE,
        USER_SERVICE,
        SHELL_BRIDGE
    }

    private val _state = MutableStateFlow<ShizukuState>(ShizukuState.NotRunning)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    @Volatile
    private var backendMode: BackendMode = BackendMode.NONE

    @Volatile
    private var service: IBiliFileService? = null

    @Volatile
    private var bridgeProcess: IRemoteProcess? = null

    @Volatile
    private var bridgeStdinPfd: ParcelFileDescriptor? = null

    @Volatile
    private var bridgePort: Int = -1

    @Volatile
    private var bridgeToken: String = ""

    @Volatile
    private var isConnecting: Boolean = false

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val connectGeneration = AtomicInteger(0)

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext.packageName, BiliFileUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("bili_file_service")
            .debuggable(false)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                connectGeneration.incrementAndGet()
                service = IBiliFileService.Stub.asInterface(binder)
                backendMode = BackendMode.USER_SERVICE
                prefs.edit().putBoolean(KEY_PREFER_SHELL_BRIDGE, false).apply()
                isConnecting = false
                _state.value = ShizukuState.Ready
            } else {
                service = null
                if (backendMode == BackendMode.USER_SERVICE) {
                    backendMode = BackendMode.NONE
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (backendMode == BackendMode.USER_SERVICE) {
                backendMode = BackendMode.NONE
                isConnecting = false
                refreshStatus()
            }
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        clearConnections()
        refreshStatus()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    connectBackend()
                } else {
                    _state.value = ShizukuState.PermissionDenied
                }
            }
        }

    fun init() {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refreshStatus()
    }

    fun refreshStatus(forceRetry: Boolean = false) {
        if (!isShizukuInstalled()) {
            clearConnections()
            _state.value = ShizukuState.NotInstalled
            return
        }
        if (!Shizuku.pingBinder()) {
            clearConnections()
            _state.value = ShizukuState.NotRunning
            return
        }
        val granted = try {
            if (Shizuku.isPreV11()) false
            else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        if (!granted) {
            clearConnections()
            _state.value = ShizukuState.PermissionDenied
            return
        }

        if (!forceRetry && isReady()) {
            _state.value = ShizukuState.Ready
            return
        }

        if (forceRetry) {
            clearConnections()
        }
        connectBackend()
    }

    fun requestPermission() {
        if (!isShizukuInstalled()) {
            _state.value = ShizukuState.NotInstalled
            return
        }
        if (!Shizuku.pingBinder()) {
            _state.value = ShizukuState.NotRunning
            return
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus(forceRetry = true)
            } else {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            }
        } catch (t: Throwable) {
            _state.value = ShizukuState.Error(t.message ?: "请求 Shizuku 权限失败")
        }
    }

    @Synchronized
    private fun connectBackend() {
        if (isReady()) {
            _state.value = ShizukuState.Ready
            return
        }
        if (isConnecting) return
        isConnecting = true
        val gen = connectGeneration.incrementAndGet()
        _state.value = ShizukuState.Connecting

        if (prefs.getBoolean(KEY_PREFER_SHELL_BRIDGE, false)) {
            startShellBridgeAsync(gen)
            return
        }

        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (_: Throwable) {
            // Fall through to ShellMediaBridge immediately on exception
            startShellBridgeAsync(gen)
            return
        }

        // HyperOS / MediaTek Android 14 often silently drops UserService; fall back after 1.2s
        thread(isDaemon = true, name = "shizuku-bind-watchdog") {
            try {
                Thread.sleep(USER_SERVICE_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                return@thread
            }
            if (connectGeneration.get() == gen && backendMode != BackendMode.USER_SERVICE) {
                try {
                    Shizuku.unbindUserService(userServiceArgs, serviceConnection, false)
                } catch (_: Throwable) {
                }
                startShellBridgeAsync(gen)
            }
        }
    }

    private fun startShellBridgeAsync(gen: Int) {
        thread(isDaemon = true, name = "shizuku-shell-bridge-init") {
            var proc: IRemoteProcess? = null
            var stdinPfd: ParcelFileDescriptor? = null
            try {
                val rawBinder = Shizuku.getBinder()
                    ?: throw IllegalStateException("Shizuku Binder 不可用")
                val shizukuService = IShizukuService.Stub.asInterface(rawBinder)
                val token = UUID.randomUUID().toString().replace("-", "")
                val apkPath = appContext.applicationInfo.sourceDir
                val cmd = arrayOf(
                    "/system/bin/app_process",
                    "-Djava.class.path=$apkPath",
                    "/system/bin",
                    ShellMediaBridge::class.java.name,
                    token
                )
                proc = shizukuService.newProcess(cmd, null, null)
                stdinPfd = proc.outputStream

                val stdoutPfd = proc.inputStream
                val stderrPfd = proc.errorStream

                var readyPort = -1
                val stderrBuf = StringBuilder()

                val errReader = thread(isDaemon = true, name = "bridge-err-reader") {
                    try {
                        ParcelFileDescriptor.AutoCloseInputStream(stderrPfd).bufferedReader()
                            .use { reader ->
                                var line = reader.readLine()
                                while (line != null) {
                                    if (stderrBuf.length < 1024) {
                                        stderrBuf.append(line).append('\n')
                                    }
                                    line = reader.readLine()
                                }
                            }
                    } catch (_: Throwable) {
                    }
                }

                val outReader = thread(isDaemon = true, name = "bridge-out-reader") {
                    try {
                        ParcelFileDescriptor.AutoCloseInputStream(stdoutPfd).bufferedReader()
                            .use { reader ->
                                val line = reader.readLine()
                                if (line != null && line.startsWith("READY:")) {
                                    readyPort = line.removePrefix("READY:").trim().toIntOrNull() ?: -1
                                }
                            }
                    } catch (_: Throwable) {
                    }
                }

                outReader.join(BRIDGE_READY_TIMEOUT_MS)

                if (connectGeneration.get() != gen) {
                    try {
                        stdinPfd?.close()
                        proc.destroy()
                    } catch (_: Throwable) {
                    }
                    return@thread
                }

                if (readyPort > 0) {
                    synchronized(this@ShizukuFileManager) {
                        bridgeProcess = proc
                        bridgeStdinPfd = stdinPfd
                        bridgePort = readyPort
                        bridgeToken = token
                        backendMode = BackendMode.SHELL_BRIDGE
                        prefs.edit().putBoolean(KEY_PREFER_SHELL_BRIDGE, true).apply()
                        isConnecting = false
                        _state.value = ShizukuState.Ready
                    }
                } else {
                    errReader.join(300)
                    try {
                        stdinPfd?.close()
                        proc.destroy()
                    } catch (_: Throwable) {
                    }
                    prefs.edit().putBoolean(KEY_PREFER_SHELL_BRIDGE, false).apply()
                    isConnecting = false
                    val detail = stderrBuf.toString().trim().ifEmpty { "ShellMediaBridge 启动超时" }
                    _state.value = ShizukuState.Error("Shizuku 通道连接失败：$detail")
                }
            } catch (t: Throwable) {
                try {
                    stdinPfd?.close()
                    proc?.destroy()
                } catch (_: Throwable) {
                }
                if (connectGeneration.get() == gen) {
                    prefs.edit().putBoolean(KEY_PREFER_SHELL_BRIDGE, false).apply()
                    isConnecting = false
                    _state.value = ShizukuState.Error("Shizuku 启动异常：${t.message ?: t.javaClass.simpleName}")
                }
            }
        }
    }

    @Synchronized
    private fun clearConnections() {
        connectGeneration.incrementAndGet()
        isConnecting = false
        backendMode = BackendMode.NONE
        service = null
        bridgePort = -1
        bridgeToken = ""
        try {
            bridgeStdinPfd?.close()
        } catch (_: Throwable) {
        }
        bridgeStdinPfd = null
        try {
            bridgeProcess?.destroy()
        } catch (_: Throwable) {
        }
        bridgeProcess = null
    }

    private fun isShizukuInstalled(): Boolean {
        return try {
            appContext.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun isReady(): Boolean {
        return when (backendMode) {
            BackendMode.USER_SERVICE -> service?.asBinder()?.pingBinder() == true
            BackendMode.SHELL_BRIDGE -> {
                val p = bridgeProcess ?: return false
                try {
                    bridgePort > 0 && p.alive()
                } catch (_: Throwable) {
                    false
                }
            }
            BackendMode.NONE -> false
        }
    }

    override fun scanDownloadDir(rootPath: String): String {
        return when (backendMode) {
            BackendMode.USER_SERVICE -> {
                val s = service ?: throw IllegalStateException("Shizuku UserService 未就绪")
                val pfd = s.scanDownloadDirPipe(rootPath) ?: return "[]"
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                }
            }
            BackendMode.SHELL_BRIDGE -> {
                val enc = URLEncoder.encode(rootPath, "UTF-8")
                val url = URL("http://127.0.0.1:$bridgePort/scan?root=$enc&token=$bridgeToken")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 30000
                }
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
            BackendMode.NONE -> throw IllegalStateException("Shizuku 通道未连接")
        }
    }

    override fun openReadOnly(path: String): ParcelFileDescriptor? {
        return when (backendMode) {
            BackendMode.USER_SERVICE -> {
                val s = service ?: return null
                try {
                    s.openReadOnly(path)
                } catch (_: Throwable) {
                    null
                }
            }
            else -> null
        }
    }

    override fun openInputStream(path: String): InputStream? {
        return when (backendMode) {
            BackendMode.USER_SERVICE -> {
                val pfd = openReadOnly(path) ?: return null
                ParcelFileDescriptor.AutoCloseInputStream(pfd)
            }
            BackendMode.SHELL_BRIDGE -> {
                if (bridgePort <= 0) return null
                try {
                    val conn = (URL(buildBridgeFileUrl(path)).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 15000
                    }
                    conn.inputStream
                } catch (_: Throwable) {
                    null
                }
            }
            BackendMode.NONE -> null
        }
    }

    override fun directoryExists(path: String): Boolean {
        return when (backendMode) {
            BackendMode.USER_SERVICE -> {
                val s = service ?: return false
                try {
                    s.directoryExists(path)
                } catch (_: Throwable) {
                    false
                }
            }
            BackendMode.SHELL_BRIDGE -> {
                if (bridgePort <= 0) return false
                try {
                    val enc = URLEncoder.encode(path, "UTF-8")
                    val url = URL("http://127.0.0.1:$bridgePort/exists?path=$enc&token=$bridgeToken")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 3000
                        readTimeout = 5000
                    }
                    val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
                    resp == "1"
                } catch (_: Throwable) {
                    false
                }
            }
            BackendMode.NONE -> false
        }
    }

    override fun resolveHttpUrl(path: String, fallbackServer: LocalMediaServer): String {
        return when (backendMode) {
            BackendMode.SHELL_BRIDGE -> buildBridgeFileUrl(path)
            else -> fallbackServer.registerFile(path)
        }
    }

    private fun buildBridgeFileUrl(path: String): String {
        val enc = URLEncoder.encode(path, "UTF-8")
        return "http://127.0.0.1:$bridgePort/file?path=$enc&token=$bridgeToken"
    }

    fun release() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        clearConnections()
        try {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        } catch (_: Throwable) {
        }
    }
}
