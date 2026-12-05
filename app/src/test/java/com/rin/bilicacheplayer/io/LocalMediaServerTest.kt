package com.rin.bilicacheplayer.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

class LocalMediaServerTest {

    @Test
    fun servesFullHeadAndByteRangeRequestsAccurately() {
        val tempFile = File.createTempFile("bili_range_test", ".mp4")
        val payload = ByteArray(100_000) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        tempFile.writeBytes(payload)

        val server = LocalMediaServer { path ->
            val f = File(path)
            if (!f.isFile) return@LocalMediaServer null
            val raf = RandomAccessFile(f, "r")
            ChannelMediaSource(raf.channel) { raf.close() }
        }

        try {
            val urlStr = server.registerFile(tempFile.absolutePath)

            // 1. HEAD
            val headConn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
            }
            assertEquals(200, headConn.responseCode)
            assertEquals(payload.size.toLong(), headConn.contentLengthLong)
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"))
            headConn.disconnect()

            // 2. Full GET
            val fullConn = (URL(urlStr).openConnection() as HttpURLConnection)
            assertEquals(200, fullConn.responseCode)
            val fullBody = fullConn.inputStream.use { it.readBytes() }
            assertArrayEquals(payload, fullBody)
            fullConn.disconnect()

            // 3. Partial 206 Range GET
            val rangeConn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=1234-5678")
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 1234-5678/${payload.size}", rangeConn.getHeaderField("Content-Range"))
            val rangeBody = rangeConn.inputStream.use { it.readBytes() }
            assertArrayEquals(payload.copyOfRange(1234, 5679), rangeBody)
            rangeConn.disconnect()

            // 4. Open-ended Range GET
            val tailConn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=99000-")
            }
            assertEquals(206, tailConn.responseCode)
            val tailBody = tailConn.inputStream.use { it.readBytes() }
            assertArrayEquals(payload.copyOfRange(99000, payload.size), tailBody)
            tailConn.disconnect()
        } finally {
            server.close()
            tempFile.delete()
        }
    }
}
