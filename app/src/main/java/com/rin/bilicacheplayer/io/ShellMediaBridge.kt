package com.rin.bilicacheplayer.io

import androidx.annotation.Keep
import com.rin.bilicacheplayer.data.BiliDirectoryScanner
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/**
 * Lightweight read-only HTTP bridge launched directly via Shizuku's IShizukuService.newProcess
 * using /system/bin/app_process when UserService binding hangs on Xiaomi HyperOS / MediaTek ROMs.
 */
@Keep
class ShellMediaBridge {

    class BridgeServer(private val expectedToken: String) : Closeable {
        private val executor: ExecutorService = Executors.newCachedThreadPool { r ->
            Thread(r, "bili-shell-bridge-worker").apply { isDaemon = true }
        }
        private val serverSocket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))

        @Volatile
        private var running = true

        val port: Int
            get() = serverSocket.localPort

        init {
            val acceptThread = Thread({
                while (running && !serverSocket.isClosed) {
                    try {
                        val client = serverSocket.accept()
                        executor.execute { handleClient(client) }
                    } catch (_: SocketException) {
                        break
                    } catch (_: Throwable) {
                    }
                }
            }, "bili-shell-bridge-accept")
            acceptThread.isDaemon = true
            acceptThread.start()
        }

        private fun handleClient(socket: Socket) {
            socket.use { sock ->
                try {
                    sock.soTimeout = 15_000
                    val input = BufferedInputStream(sock.getInputStream())
                    val requestLine = LocalMediaServer.readHttpLine(input) ?: return
                    val parts = requestLine.split(' ')
                    if (parts.size < 2) {
                        LocalMediaServer.writeHttpError(sock.getOutputStream(), 400, "Bad Request")
                        return
                    }
                    val method = parts[0].uppercase()
                    val fullTarget = parts[1]
                    val route = fullTarget.substringBefore('?')
                    val query = fullTarget.substringAfter('?', "")
                    val params = parseQueryParams(query)

                    var rangeHeader: String? = null
                    while (true) {
                        val line = LocalMediaServer.readHttpLine(input) ?: break
                        if (line.isEmpty()) break
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            val name = line.substring(0, colon).trim()
                            if (name.equals("Range", ignoreCase = true)) {
                                rangeHeader = line.substring(colon + 1).trim()
                            }
                        }
                    }

                    if (method != "GET" && method != "HEAD") {
                        LocalMediaServer.writeHttpError(sock.getOutputStream(), 405, "Method Not Allowed")
                        return
                    }

                    if (params["token"] != expectedToken) {
                        LocalMediaServer.writeHttpError(sock.getOutputStream(), 403, "Forbidden")
                        return
                    }

                    val out = sock.getOutputStream()
                    when (route) {
                        "/exists" -> {
                            val path = params["path"]
                            val exists = !path.isNullOrBlank() &&
                                !path.contains("..") &&
                                File(path).let { it.exists() && it.isDirectory }
                            writeTextOk(out, "text/plain; charset=utf-8", if (exists) "1" else "0", method == "HEAD")
                        }
                        "/scan" -> {
                            val root = params["root"]
                            val json = if (root.isNullOrBlank() || root.contains("..")) {
                                "[]"
                            } else {
                                BiliDirectoryScanner.scanToJson(File(root))
                            }
                            writeTextOk(out, "application/json; charset=utf-8", json, method == "HEAD")
                        }
                        "/file" -> {
                            val path = params["path"]
                            if (path.isNullOrBlank() || path.contains("..")) {
                                LocalMediaServer.writeHttpError(out, 400, "Invalid Path")
                                return
                            }
                            LocalMediaServer.serveMediaRequest(
                                method = method,
                                rangeHeader = rangeHeader,
                                filePath = path,
                                sourceOpener = { p ->
                                    val f = File(p)
                                    if (!f.isFile || !f.canRead()) {
                                        null
                                    } else {
                                        val raf = RandomAccessFile(f, "r")
                                        ChannelMediaSource(raf.channel) { raf.close() }
                                    }
                                },
                                out = out
                            )
                        }
                        else -> {
                            LocalMediaServer.writeHttpError(out, 404, "Not Found")
                        }
                    }
                } catch (_: SocketException) {
                } catch (_: IOException) {
                } catch (_: Throwable) {
                }
            }
        }

        private fun writeTextOk(
            out: java.io.OutputStream,
            contentType: String,
            bodyText: String,
            headOnly: Boolean
        ) {
            val bytes = bodyText.toByteArray(Charsets.UTF_8)
            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(contentType).append("\r\n")
                append("Content-Length: ").append(bytes.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.US_ASCII))
            if (!headOnly) {
                out.write(bytes)
            }
            out.flush()
        }

        private fun parseQueryParams(query: String): Map<String, String> {
            if (query.isEmpty()) return emptyMap()
            val map = HashMap<String, String>()
            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val rawK = if (eq >= 0) pair.substring(0, eq) else pair
                val rawV = if (eq >= 0) pair.substring(eq + 1) else ""
                val k = URLDecoder.decode(rawK, "UTF-8")
                val v = URLDecoder.decode(rawV, "UTF-8")
                map[k] = v
            }
            return map
        }

        override fun close() {
            running = false
            try {
                serverSocket.close()
            } catch (_: Throwable) {
            }
            executor.shutdownNow()
        }
    }

    @Keep
    companion object {
        fun startServer(token: String): BridgeServer = BridgeServer(token)

        @Keep
        @JvmStatic
        fun main(args: Array<String>) {
            val token = args.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString().replace("-", "")
            val server = try {
                startServer(token)
            } catch (t: Throwable) {
                System.err.println("BRIDGE_INIT_FAILED: ${t.message}")
                System.err.flush()
                exitProcess(2)
            }

            System.out.println("READY:${server.port}")
            System.out.flush()

            // Block on stdin EOF so the shell bridge exits immediately when the app dies
            try {
                while (System.`in`.read() != -1) {
                    // Wait for EOF
                }
            } catch (_: Throwable) {
            } finally {
                server.close()
                exitProcess(0)
            }
        }
    }
}
