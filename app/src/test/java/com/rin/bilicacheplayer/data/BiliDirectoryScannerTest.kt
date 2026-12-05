package com.rin.bilicacheplayer.data

import com.rin.bilicacheplayer.model.StreamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class BiliDirectoryScannerTest {

    private val sampleRoot: File? = System.getenv("BILI_CACHE_SAMPLE_DIR")
        ?.takeIf { it.isNotBlank() }
        ?.let(::File)

    @Test
    fun scanRealSamplesMatchesAllEdgeCases() {
        val root = sampleRoot
        assumeTrue("Set BILI_CACHE_SAMPLE_DIR to run real-sample integration test", root != null && root.isDirectory)

        val groups = BiliDirectoryScanner.scan(root!!)
        val byId = groups.associateBy { it.groupId }

        assertTrue("Expected at least 18 sample groups, got ${groups.size}", groups.size >= 18)

        // Legacy single-segment caches
        for (id in listOf("2025813", "47", "10093982", "2690446")) {
            val g = byId[id]
            assertNotNull("Missing legacy sample $id", g)
            assertTrue("$id should be playable", g!!.hasPlayableEpisode)
            val ep = g.episodes.first()
            assertNotNull("$id should have danmaku.xml", ep.danmakuPath)
            assertEquals(StreamType.SEGMENTED, ep.qualities.first().streamType)
            assertEquals(1, ep.qualities.first().segmentPaths.size)
        }

        // 10492: multi-P with &nbsp; HTML entities
        val g10492 = byId["10492"]!!
        assertEquals(8, g10492.episodes.size)
        assertTrue(g10492.episodes.all { !it.episodeLabel.contains("&nbsp;") })

        // 385420: 3 episodes, P1 has 2 segments 0.blv & 1.blv in order
        val g385420 = byId["385420"]!!
        assertEquals(3, g385420.episodes.size)
        val p1Segs = g385420.episodes[0].qualities.first().segmentPaths
        assertEquals(2, p1Segs.size)
        assertTrue(p1Segs[0].endsWith("0.blv"))
        assertTrue(p1Segs[1].endsWith("1.blv"))

        // 117217710574801 & 117494853470641: 64-bit avid DASH
        for (id in listOf("117217710574801", "117494853470641")) {
            val g = byId[id]!!
            assertFalse(g.isBangumi)
            assertEquals(id.toLong(), g.avid)
            assertTrue(g.createTimeStamp > 0L)
            assertTrue(g.typeTag.isNotBlank())
            val q = g.episodes.first().qualities.first()
            assertEquals(StreamType.DASH, q.streamType)
            assertNotNull(q.videoPath)
            assertNotNull(q.audioPath)
            assertNotNull(g.episodes.first().danmakuPath)
        }
        assertEquals("BV1nqt26rEQK", byId["117217710574801"]!!.bvid)

        // 116814235310759: AV1 charge-exclusive with local cover.jpg and no DRM
        val gCharge = byId["116814235310759"]!!
        assertTrue(gCharge.hasPlayableEpisode)
        assertNotNull(gCharge.localCoverPath)
        assertTrue(gCharge.localCoverPath!!.endsWith("cover.jpg"))
        val qCharge = gCharge.episodes.first().qualities.first()
        assertFalse(qCharge.isDrmProtected)
        assertEquals("AV1", qCharge.codecHint)

        // s_1088: 3 episodes, ep 21 & 22 have 4 segments 0.mp4..3.mp4
        val s1088 = byId["s_1088"]!!
        assertTrue(s1088.isBangumi)
        assertEquals(3, s1088.episodes.size)
        assertEquals(4, s1088.episodes[1].qualities.first().segmentPaths.size)
        assertEquals(4, s1088.episodes[2].qualities.first().segmentPaths.size)

        // s_5797: 2 qualities (112 and 32), highest quality 112 sorted first
        val s5797 = byId["s_5797"]!!
        val quals = s5797.episodes.first().qualities
        assertEquals(2, quals.size)
        assertEquals("112", quals[0].qualityDirName)
        assertEquals("32", quals[1].qualityDirName)

        // s_971: 0-byte 3.mp4 excluded -> only 3 segments 0.mp4..2.mp4
        val s971 = byId["s_971"]!!
        assertEquals(3, s971.episodes.first().qualities.first().segmentPaths.size)

        // s_5773: incomplete caches with only .bdl / empty entry.json
        val s5773 = byId["s_5773"]!!
        assertFalse(s5773.hasPlayableEpisode)
        assertFalse(s5773.episodes.first().isCompleted)

        // s_5805: incomplete cache (is_completed=false) with valid 0.blv and unfinished 1.blv.bdl
        val s5805 = byId["s_5805"]!!
        val ep5805 = s5805.episodes.first()
        assertFalse(ep5805.isCompleted)
        assertEquals(1, ep5805.qualities.first().segmentPaths.size)
        assertTrue(ep5805.qualities.first().segmentPaths[0].endsWith("0.blv"))

        // Round-trip JSON serialization
        val json = BiliDirectoryScanner.groupsToJson(groups)
        val parsed = BiliDirectoryScanner.parseScanJson(json)
        assertEquals(groups.size, parsed.size)
        assertEquals(groups.map { it.groupId }, parsed.map { it.groupId })
        assertEquals(groups.map { it.bvid }, parsed.map { it.bvid })
        assertEquals(groups.map { it.avid }, parsed.map { it.avid })
    }
}
