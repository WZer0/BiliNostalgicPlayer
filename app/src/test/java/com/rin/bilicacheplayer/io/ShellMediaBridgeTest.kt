package com.rin.bilicacheplayer.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ShellMediaBridgeTest {

    @Test
    fun bridgeEndpointsServeExistsScanRangeAndRejectInvalidToken() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "bili_bridge_test_${System.nanoTime()}")
        val epDir = File(tempDir, "12345/1/64")
        epDir.mkdirs()

        val entryFile = File(tempDir, "12345/1/entry.json")
        entryFile.writeText(
            """{"is_completed":true,"title":"Bridge Test","type_tag":"64","total_time_milli":10000,"danmaku_count":1,"time_update_stamp":1700000000000}""",
            Charsets.UTF_8
        )
        val payload = ByteArray(40_000) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
        val videoFile = File(epDir, "video.m4s")
        videoFile.writeBytes(payload)

        val token = "testtoken123"
        val server = ShellMediaBridge.startServer(token)
        val port = server.port

        try {
            // 1. Invalid token -> 403
            val badConn = URL("http://127.0.0.1:$port/exists?path=${enc(tempDir.absolutePath)}&token=wrong")
                .openConnection() as HttpURLConnection
            assertEquals(403, badConn.responseCode)
            badConn.disconnect()

            // 2. /exists -> "1" and "0"
            val existsConn = URL("http://127.0.0.1:$port/exists?path=${enc(tempDir.absolutePath)}&token=$token")
                .openConnection() as HttpURLConnection
            assertEquals(200, existsConn.responseCode)
            assertEquals("1", existsConn.inputStream.bufferedReader().readText())
            existsConn.disconnect()

            val missingConn = URL("http://127.0.0.1:$port/exists?path=${enc(File(tempDir, "nope").absolutePath)}&token=$token")
                .openConnection() as HttpURLConnection
            assertEquals(200, missingConn.responseCode)
            assertEquals("0", missingConn.inputStream.bufferedReader().readText())
            missingConn.disconnect()

            // 3. /scan -> valid JSON containing Bridge Test
            val scanConn = URL("http://127.0.0.1:$port/scan?root=${enc(tempDir.absolutePath)}&token=$token")
                .openConnection() as HttpURLConnection
            assertEquals(200, scanConn.responseCode)
            val scanJson = scanConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(scanJson.contains("Bridge Test"))
            scanConn.disconnect()

            // 4. /file -> 200 full + 206 partial Range
            val fileUrl = "http://127.0.0.1:$port/file?path=${enc(videoFile.absolutePath)}&token=$token"
            val fullConn = URL(fileUrl).openConnection() as HttpURLConnection
            assertEquals(200, fullConn.responseCode)
            assertArrayEquals(payload, fullConn.inputStream.use { it.readBytes() })
            fullConn.disconnect()

            val rangeConn = (URL(fileUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=1000-2999")
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 1000-2999/${payload.size}", rangeConn.getHeaderField("Content-Range"))
            assertArrayEquals(payload.copyOfRange(1000, 3000), rangeConn.inputStream.use { it.readBytes() })
            rangeConn.disconnect()
        } finally {
            server.close()
            tempDir.deleteRecursively()
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
