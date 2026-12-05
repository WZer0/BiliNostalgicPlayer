package com.rin.bilicacheplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class MpvEdlUrlTest {

    @Test
    fun buildDashEdlUrlUsesExactUtf8LengthsAndNewStream() {
        val vUrl = "http://127.0.0.1:45678/file?path=%2Fstorage%2Femulated%2F0%2Fvideo.m4s&token=abc123"
        val aUrl = "http://127.0.0.1:45678/file?path=%2Fstorage%2Femulated%2F0%2Faudio.m4s&token=abc123"
        val edl = MpvController.buildDashEdlUrl(vUrl, aUrl)

        val expected = "edl://%${vUrl.toByteArray(Charsets.UTF_8).size}%$vUrl;!new_stream;%${aUrl.toByteArray(Charsets.UTF_8).size}%$aUrl"
        assertEquals(expected, edl)
    }

    @Test
    fun buildSegmentedEdlUrlHandlesSingleAndMultiSegment() {
        val u0 = "http://127.0.0.1:45678/file/t0"
        val u1 = "http://127.0.0.1:45678/file/t1"

        assertEquals(u0, MpvController.buildSegmentedEdlUrl(listOf(u0)))
        assertEquals(
            "edl://%${u0.length}%$u0;%${u1.length}%$u1",
            MpvController.buildSegmentedEdlUrl(listOf(u0, u1))
        )
    }
}
