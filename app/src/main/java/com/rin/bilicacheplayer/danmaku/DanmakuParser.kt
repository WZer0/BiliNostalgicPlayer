package com.rin.bilicacheplayer.danmaku

import org.json.JSONArray
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.FilterReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import javax.xml.parsers.SAXParserFactory

object DanmakuParser {

    fun parse(input: InputStream): ParsedDanmaku {
        val normalList = mutableListOf<NormalDanmaku>()
        val advancedList = mutableListOf<AdvancedDanmaku>()

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            try {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            } catch (_: Throwable) {
            }
        }
        val parser = factory.newSAXParser()
        val sanitizedReader = XmlSanitizingReader(InputStreamReader(input, Charsets.UTF_8))

        val handler = object : DefaultHandler() {
            private var currentP: String? = null
            private val textBuf = StringBuilder()
            private var insideD = false

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?
            ) {
                if (qName == "d") {
                    insideD = true
                    currentP = attributes?.getValue("p")
                    textBuf.setLength(0)
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (insideD) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                if (qName == "d" && insideD) {
                    insideD = false
                    val pAttr = currentP
                    val text = textBuf.toString()
                    currentP = null
                    if (!pAttr.isNullOrBlank() && text.isNotEmpty()) {
                        processEntry(pAttr, text, normalList, advancedList)
                    }
                }
            }
        }

        try {
            parser.parse(InputSource(sanitizedReader), handler)
        } catch (_: Throwable) {
            // Return whatever valid danmaku entries were parsed before any trailing truncation
        }

        normalList.sortBy { it.timeMs }
        advancedList.sortBy { it.timeMs }
        return ParsedDanmaku(normal = normalList, advanced = advancedList)
    }

    private fun processEntry(
        pAttr: String,
        text: String,
        normalOut: MutableList<NormalDanmaku>,
        advancedOut: MutableList<AdvancedDanmaku>
    ) {
        val parts = pAttr.split(',')
        if (parts.size < 4) return

        val timeSec = parts[0].toDoubleOrNull() ?: return
        val timeMs = (timeSec * 1000.0).toLong().coerceAtLeast(0L)
        val mode = parts[1].toIntOrNull() ?: return
        val fontSize = parts[2].toFloatOrNull()?.coerceIn(10f, 120f) ?: 25f
        val rgb = parts[3].toLongOrNull() ?: 0xFFFFFFL
        val color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt()

        when (mode) {
            1, 2, 3, 4, 5, 6 -> {
                val cleaned = text.replace('\r', ' ').replace('\n', ' ').trim()
                if (cleaned.isNotEmpty()) {
                    normalOut.add(
                        NormalDanmaku(
                            timeMs = timeMs,
                            mode = mode,
                            fontSize = fontSize,
                            color = color,
                            text = cleaned
                        )
                    )
                }
            }
            7 -> {
                parseMode7(timeMs, fontSize, color, text)?.let { advancedOut.add(it) }
            }
            // Mode 8 (Flash script) and Mode 9 (BAS) are intentionally skipped so raw code never floods screen
            else -> Unit
        }
    }

    internal fun parseMode7(
        timeMs: Long,
        fontSize: Float,
        color: Int,
        rawText: String
    ): AdvancedDanmaku? {
        val trimmed = rawText.trim()
        if (!trimmed.startsWith("[")) return null
        val arr = try {
            JSONArray(trimmed)
        } catch (_: Throwable) {
            return null
        }
        if (arr.length() < 5) return null

        val startX = arr.optFloatAt(0, 0f)
        val startY = arr.optFloatAt(1, 0f)
        val alphaSpec = arr.optString(2, "1-1")
        val (startAlpha, endAlpha) = parseAlphaRange(alphaSpec)

        val durSec = arr.optFloatAt(3, 4.0f).coerceAtLeast(0.1f)
        val durationMs = (durSec * 1000f).toLong()

        val rawContent = arr.optString(4, "")
            .replace("/n", "\n")
            .replace("\\n", "\n")
        if (rawContent.isEmpty()) return null

        val zRotate = arr.optFloatAt(5, 0f)
        val yRotate = arr.optFloatAt(6, 0f)
        val endX = if (arr.length() > 7 && !arr.isNull(7)) arr.optFloatAt(7, startX) else startX
        val endY = if (arr.length() > 8 && !arr.isNull(8)) arr.optFloatAt(8, startY) else startY
        val moveDurationMs = if (arr.length() > 9 && !arr.isNull(9)) {
            arr.optFloatAt(9, durationMs.toFloat()).coerceAtLeast(0f)
        } else {
            durationMs.toFloat()
        }
        val moveDelayMs = if (arr.length() > 10 && !arr.isNull(10)) {
            arr.optFloatAt(10, 0f).coerceAtLeast(0f)
        } else {
            0f
        }
        val outline = if (arr.length() > 11 && !arr.isNull(11)) {
            arr.optBoolishAt(11, true)
        } else {
            true
        }
        val fontFamily = if (arr.length() > 12 && !arr.isNull(12)) {
            arr.optString(12, "")
        } else {
            ""
        }
        val linearSpeedup = if (arr.length() > 13 && !arr.isNull(13)) {
            arr.optBoolishAt(13, false)
        } else {
            false
        }
        val svgPath = if (arr.length() > 14 && !arr.isNull(14)) {
            arr.optString(14, "").trim().ifEmpty { null }
        } else {
            null
        }

        val maxCoord = maxOf(
            kotlin.math.abs(startX),
            kotlin.math.abs(startY),
            kotlin.math.abs(endX),
            kotlin.math.abs(endY)
        )
        val isRelative = maxCoord <= 1.001f

        return AdvancedDanmaku(
            timeMs = timeMs,
            durationMs = durationMs,
            fontSize = fontSize,
            color = color,
            startX = startX,
            startY = startY,
            endX = endX,
            endY = endY,
            isRelativeCoords = isRelative,
            startAlpha = startAlpha,
            endAlpha = endAlpha,
            text = rawContent,
            zRotate = zRotate,
            yRotate = yRotate,
            moveDurationMs = moveDurationMs,
            moveDelayMs = moveDelayMs,
            outline = outline,
            fontFamily = fontFamily,
            linearSpeedup = linearSpeedup,
            svgPath = svgPath
        )
    }

    private fun parseAlphaRange(spec: String): Pair<Float, Float> {
        val parts = spec.split('-')
        if (parts.size >= 2) {
            val a1 = parts[0].trim().toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
            val a2 = parts[1].trim().toFloatOrNull()?.coerceIn(0f, 1f) ?: a1
            return a1 to a2
        }
        val single = spec.trim().toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
        return single to single
    }

    private fun JSONArray.optFloatAt(index: Int, fallback: Float): Float {
        if (index >= length() || isNull(index)) return fallback
        val v = opt(index) ?: return fallback
        return when (v) {
            is Number -> v.toFloat()
            is String -> v.trim().toFloatOrNull() ?: fallback
            else -> fallback
        }
    }

    private fun JSONArray.optBoolishAt(index: Int, fallback: Boolean): Boolean {
        if (index >= length() || isNull(index)) return fallback
        val v = opt(index) ?: return fallback
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.trim().let { it == "1" || it.equals("true", ignoreCase = true) }
            else -> fallback
        }
    }

    private class XmlSanitizingReader(reader: Reader) : FilterReader(reader) {
        override fun read(): Int {
            while (true) {
                val c = super.read()
                if (c == -1 || isValidXmlChar(c)) return c
            }
        }

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            val count = super.read(cbuf, off, len)
            if (count <= 0) return count
            var writeIdx = off
            val end = off + count
            for (i in off until end) {
                val c = cbuf[i].code
                if (isValidXmlChar(c)) {
                    cbuf[writeIdx++] = cbuf[i]
                }
            }
            return writeIdx - off
        }

        private fun isValidXmlChar(c: Int): Boolean {
            return c == 0x9 || c == 0xA || c == 0xD ||
                (c in 0x20..0xD7FF) ||
                (c in 0xE000..0xFFFD)
        }
    }
}
