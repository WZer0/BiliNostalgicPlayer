package com.rin.bilicacheplayer.io

import android.os.ParcelFileDescriptor
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

interface SeekableMediaSource : Closeable {
    val size: Long
    fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

class ChannelMediaSource(
    private val channel: FileChannel,
    private val closeAction: () -> Unit
) : SeekableMediaSource {
    override val size: Long = channel.size()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        val bb = ByteBuffer.wrap(buffer, offset, length)
        return channel.read(bb, position)
    }

    override fun close() {
        try {
            channel.close()
        } catch (_: Throwable) {
        }
        try {
            closeAction()
        } catch (_: Throwable) {
        }
    }
}

class LocalMediaServer(
    private val sourceOpener: (String) -> SeekableMediaSource?
) : Closeable {

    companion object {
        fun fromFileProvider(providerProvider: () -> BiliFileProvider?): LocalMediaServer {
            return LocalMediaServer { path ->
                val pfd: ParcelFileDescriptor = providerProvider()?.openReadOnly(path)
                    ?: run {
                        val file = File(path)
                        if (file.isFile && file.canRead()) {
                            val raf = RandomAccessFile(file, "r")
                            return@LocalMediaServer ChannelMediaSource(raf.channel) { raf.close() }
                        }
                        return@LocalMediaServer null
                    }
                val fis = FileInputStream(pfd.fileDescriptor)
                ChannelMediaSource(fis.channel) {
                    try {
                        fis.close()
                    } catch (_: Throwable) {
                    }
                    try {
                        pfd.close()
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        internal fun serveMediaRequest(
            method: String,
            rangeHeader: String?,
            filePath: String,
            sourceOpener: (String) -> SeekableMediaSource?,
            out: OutputStream
        ) {
            val source = sourceOpener(filePath)
            if (source == null) {
                writeHttpError(out, 404, "File Unavailable")
                return
            }

            source.use { media ->
                val fileSize = media.size
                val mimeType = guessMimeType(filePath)

                if (fileSize <= 0L) {
                    val headers = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: ").append(mimeType).append("\r\n")
                        append("Content-Length: 0\r\n")
                        append("Accept-Ranges: bytes\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(headers.toByteArray(Charsets.US_ASCII))
                    out.flush()
                    return
                }

                val parsedRange = parseRangeHeader(rangeHeader, fileSize)
                if (rangeHeader != null && parsedRange == null) {
                    val headers = buildString {
                        append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                        append("Content-Range: bytes */").append(fileSize).append("\r\n")
                        append("Content-Length: 0\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(headers.toByteArray(Charsets.US_ASCII))
                    out.flush()
                    return
                }

                val isPartial = parsedRange != null
                val start = parsedRange?.first ?: 0L
                val end = parsedRange?.second ?: (fileSize - 1L)
                val contentLength = (end - start) + 1L

                val headers = buildString {
                    append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(mimeType).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    if (isPartial) {
                        append("Content-Range: bytes ").append(start).append('-').append(end)
                            .append('/').append(fileSize).append("\r\n")
                    }
                    append("Content-Length: ").append(contentLength).append("\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(headers.toByteArray(Charsets.US_ASCII))

                if (method == "GET") {
                    streamRange(media, start, contentLength, out)
                }
                out.flush()
            }
        }

        private fun streamRange(
            source: SeekableMediaSource,
            start: Long,
            length: Long,
            out: OutputStream
        ) {
            val buf = ByteArray(64 * 1024)
            var pos = start
            var remaining = length
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val n = source.readAt(pos, buf, 0, toRead)
                if (n <= 0) break
                out.write(buf, 0, n)
                pos += n
                remaining -= n
            }
        }

        internal fun parseRangeHeader(header: String?, fileSize: Long): Pair<Long, Long>? {
            if (header.isNullOrBlank()) return null
            val trimmed = header.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val spec = trimmed.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash < 0) return null

            val startPart = spec.substring(0, dash).trim()
            val endPart = spec.substring(dash + 1).trim()

            return if (startPart.isEmpty()) {
                val suffixLen = endPart.toLongOrNull() ?: return null
                if (suffixLen <= 0L) return null
                val start = maxOf(0L, fileSize - suffixLen)
                start to (fileSize - 1L)
            } else {
                val start = startPart.toLongOrNull() ?: return null
                if (start < 0L || start >= fileSize) return null
                val end = if (endPart.isEmpty()) {
                    fileSize - 1L
                } else {
                    val parsedEnd = endPart.toLongOrNull() ?: return null
                    minOf(parsedEnd, fileSize - 1L)
                }
                if (end < start) return null
                start to end
            }
        }

        internal fun readHttpLine(input: BufferedInputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) {
                    return if (sb.isEmpty()) null else sb.toString()
                }
                if (b == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                        sb.deleteCharAt(sb.length - 1)
                    }
                    return sb.toString()
                }
                sb.append(b.toChar())
                if (sb.length > 8192) return sb.toString()
            }
        }

        internal fun writeHttpError(out: OutputStream, code: Int, reason: String) {
            val body = "$code $reason".toByteArray(Charsets.UTF_8)
            val header = "HTTP/1.1 $code $reason\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            out.write(header.toByteArray(Charsets.US_ASCII))
            out.write(body)
            out.flush()
        }

        internal fun guessMimeType(path: String): String {
            val ext = path.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "mp4", "m4s" -> "video/mp4"
                "flv", "blv" -> "video/x-flv"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "xml" -> "application/xml"
                else -> "application/octet-stream"
            }
        }
    }

    private val pathToToken = ConcurrentHashMap<String, String>()
    private val tokenToPath = ConcurrentHashMap<String, String>()
    private val executor: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "bili-http-worker").apply { isDaemon = true }
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    val port: Int
        get() = serverSocket?.localPort ?: -1

    @Synchronized
    fun start(): Int {
        if (running && serverSocket != null && !serverSocket!!.isClosed) {
            return serverSocket!!.localPort
        }
        val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        running = true

        val acceptThread = Thread({
            while (running && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    executor.execute { handleClient(client) }
                } catch (_: SocketException) {
                    break
                } catch (_: Throwable) {
                }
            }
        }, "bili-http-accept")
        acceptThread.isDaemon = true
        acceptThread.start()
        return socket.localPort
    }

    fun registerFile(path: String): String {
        val activePort = start()
        val token = pathToToken.computeIfAbsent(path) {
            val newToken = UUID.randomUUID().toString().replace("-", "")
            tokenToPath[newToken] = path
            newToken
        }
        return "http://127.0.0.1:$activePort/file/$token"
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 15_000
                val input = BufferedInputStream(sock.getInputStream())
                val requestLine = readHttpLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    writeHttpError(sock.getOutputStream(), 400, "Bad Request")
                    return
                }
                val method = parts[0].uppercase()
                val rawTarget = parts[1].substringBefore('?')

                var rangeHeader: String? = null
                while (true) {
                    val line = readHttpLine(input) ?: break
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
                    writeHttpError(sock.getOutputStream(), 405, "Method Not Allowed")
                    return
                }

                if (!rawTarget.startsWith("/file/")) {
                    writeHttpError(sock.getOutputStream(), 404, "Not Found")
                    return
                }
                val token = rawTarget.removePrefix("/file/").substringBefore('/')
                val filePath = tokenToPath[token]
                if (filePath == null) {
                    writeHttpError(sock.getOutputStream(), 404, "Not Found")
                    return
                }

                serveMediaRequest(
                    method = method,
                    rangeHeader = rangeHeader,
                    filePath = filePath,
                    sourceOpener = sourceOpener,
                    out = sock.getOutputStream()
                )
            } catch (_: SocketException) {
                // Client (mpv) aborted mid-stream while seeking; expected.
            } catch (_: IOException) {
            } catch (_: Throwable) {
            }
        }
    }

    override fun close() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        executor.shutdownNow()
    }
}
