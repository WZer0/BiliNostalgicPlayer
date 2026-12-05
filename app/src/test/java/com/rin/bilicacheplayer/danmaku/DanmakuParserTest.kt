package com.rin.bilicacheplayer.danmaku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class DanmakuParserTest {

    @Test
    fun parseSyntheticNormalMode7AndIgnoreMode8And9() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <i>
              <d p="10.5,1,25,16777215,1700000000,0,abc,1">hello scroll</d>
              <d p="2.0,5,25,16711680,1700000000,0,abc,2">top red</d>
              <d p="5.25,7,36,16776960,1700000000,0,abc,3">[0.1,0.2,"1-0",3.5,"Line1/nLine2",45,15,0.8,0.6,2000,500,1,"SimHei",0,"M10,20 L100,200"]</d>
              <d p="6.0,7,25,16777215,1700000000,0,abc,4">[320,200,"0.8-0.2",2.0,"PixelCoords"]</d>
              <d p="7.0,8,25,16777215,1700000000,0,abc,5">Script.drawRect(0,0,100,100);</d>
              <d p="8.0,9,25,16777215,1700000000,0,abc,6">def text t { content = "BAS" }</d>
            </i>
        """.trimIndent()

        val parsed = DanmakuParser.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

        assertEquals(2, parsed.normal.size)
        assertEquals(2000L, parsed.normal[0].timeMs)
        assertEquals(5, parsed.normal[0].mode)
        assertEquals(10500L, parsed.normal[1].timeMs)

        assertEquals(2, parsed.advanced.size)
        val a0 = parsed.advanced[0]
        assertTrue(a0.isRelativeCoords)
        assertEquals("Line1\nLine2", a0.text)
        assertEquals(0.1f, a0.startX, 0.001f)
        assertEquals(0.8f, a0.endX, 0.001f)
        assertEquals(45f, a0.zRotate, 0.001f)
        assertEquals(15f, a0.yRotate, 0.001f)
        assertEquals(2000f, a0.moveDurationMs, 0.1f)
        assertEquals(500f, a0.moveDelayMs, 0.1f)
        assertTrue(a0.outline)
        assertNotNull(a0.svgPath)

        val a1 = parsed.advanced[1]
        assertFalse(a1.isRelativeCoords)
        assertEquals(320f, a1.startX, 0.001f)
        assertEquals(200f, a1.startY, 0.001f)
        assertEquals(0.8f, a1.startAlpha, 0.001f)
        assertEquals(0.2f, a1.endAlpha, 0.001f)
    }

    @Test
    fun parseRealSampleDanmakuXml() {
        val sampleFile = File("C:\\Users\\Rin\\Desktop\\bilibili\\download\\2025813\\1\\danmaku.xml")
        assumeTrue("Sample danmaku.xml not present", sampleFile.isFile)

        val parsed = sampleFile.inputStream().use { DanmakuParser.parse(it) }
        assertTrue("Expected > 100 danmaku entries", parsed.normal.size > 100)
        for (i in 1 until parsed.normal.size) {
            assertTrue(parsed.normal[i].timeMs >= parsed.normal[i - 1].timeMs)
        }
    }
}
