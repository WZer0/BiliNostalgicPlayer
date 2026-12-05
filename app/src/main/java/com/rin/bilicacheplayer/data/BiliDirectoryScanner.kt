package com.rin.bilicacheplayer.data

import com.rin.bilicacheplayer.model.BiliEpisode
import com.rin.bilicacheplayer.model.BiliMediaGroup
import com.rin.bilicacheplayer.model.BiliQualityStream
import com.rin.bilicacheplayer.model.StreamType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

object BiliDirectoryScanner {

    private val SEGMENT_FILE_REGEX = Regex("""^(\d+)\.(blv|flv|mp4)$""", RegexOption.IGNORE_CASE)
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")

    fun scan(rootDir: File): List<BiliMediaGroup> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val groupDirs = rootDir.listFiles()?.filter { it.isDirectory } ?: return emptyList()

        val groups = if (groupDirs.size < 8) {
            groupDirs.mapNotNull { scanGroup(it) }
        } else {
            val pool = Executors.newFixedThreadPool(4)
            try {
                val tasks = groupDirs.map { dir -> Callable { scanGroup(dir) } }
                pool.invokeAll(tasks).mapNotNull { future ->
                    try {
                        future.get()
                    } catch (_: Throwable) {
                        null
                    }
                }
            } finally {
                pool.shutdown()
            }
        }
        return groups.sortedByDescending { it.latestUpdateStamp }
    }

    fun scanToJson(rootDir: File): String {
        val groups = scan(rootDir)
        return groupsToJson(groups)
    }

    private fun scanGroup(groupDir: File): BiliMediaGroup? {
        val subDirs = groupDir.listFiles()?.filter { it.isDirectory } ?: return null
        val episodes = mutableListOf<BiliEpisode>()
        var detectedBangumi = groupDir.name.startsWith("s_")
        var detectedOwner = ""
        var detectedAvid = 0L
        var detectedBvid = ""
        var minCreateStamp = 0L
        var detectedTypeTag = ""

        for (epDir in subDirs) {
            val entryFile = File(epDir, "entry.json")
            if (!entryFile.isFile || entryFile.length() == 0L) continue
            val entryJson = try {
                JSONObject(entryFile.readText(Charsets.UTF_8))
            } catch (_: Throwable) {
                continue
            }

            if (!detectedBangumi && hasBangumiSeasonId(entryJson)) {
                detectedBangumi = true
            }
            if (detectedOwner.isEmpty()) {
                val owner = unescapeHtml(entryJson.optString("owner_name", "").trim())
                if (owner.isNotEmpty()) detectedOwner = owner
            }
            if (detectedAvid <= 0L) {
                val epObj = entryJson.optJSONObject("ep")
                val candidate = entryJson.optLong("avid", 0L).takeIf { it > 0L }
                    ?: epObj?.optLong("av_id", 0L)?.takeIf { it > 0L }
                    ?: 0L
                if (candidate > 0L) detectedAvid = candidate
            }
            if (detectedBvid.isEmpty()) {
                val epObj = entryJson.optJSONObject("ep")
                val bv = entryJson.optString("bvid", "").trim()
                    .ifEmpty { epObj?.optString("bvid", "")?.trim().orEmpty() }
                if (bv.isNotEmpty()) detectedBvid = bv
            }
            val createTs = entryJson.optLong("time_create_stamp", 0L)
            if (createTs > 0L && (minCreateStamp == 0L || createTs < minCreateStamp)) {
                minCreateStamp = createTs
            }
            if (detectedTypeTag.isEmpty()) {
                val tt = entryJson.optString("type_tag", "").trim()
                if (tt.isNotEmpty()) detectedTypeTag = tt
            }

            val episode = parseEpisode(epDir, entryJson)
            episodes.add(episode)
        }

        if (episodes.isEmpty()) return null
        if (detectedAvid <= 0L && !detectedBangumi) {
            detectedAvid = groupDir.name.toLongOrNull() ?: 0L
        }

        val sortedEpisodes = episodes.sortedWith(
            compareBy<BiliEpisode> { it.sortKey }.thenBy { it.episodeDirName }
        )

        val groupTitle = sortedEpisodes.firstOrNull { it.title.isNotBlank() }?.title ?: groupDir.name
        val localCover = sortedEpisodes.firstNotNullOfOrNull { it.localCoverPath }
        val remoteCover = sortedEpisodes.firstNotNullOfOrNull { it.remoteCoverUrl }
        val totalBytes = sortedEpisodes.sumOf { ep ->
            val streamBytes = ep.qualities.sumOf { it.totalBytes }
            if (streamBytes > 0L) streamBytes else 0L
        }
        val latestUpdate = sortedEpisodes.maxOfOrNull { it.timeUpdateStamp } ?: 0L
        val hasPlayable = sortedEpisodes.any { it.hasPlayableMedia }

        return BiliMediaGroup(
            groupId = groupDir.name,
            title = groupTitle,
            isBangumi = detectedBangumi,
            ownerName = detectedOwner,
            localCoverPath = localCover,
            remoteCoverUrl = remoteCover,
            totalBytes = totalBytes,
            latestUpdateStamp = latestUpdate,
            episodes = sortedEpisodes,
            hasPlayableEpisode = hasPlayable,
            avid = detectedAvid,
            bvid = detectedBvid,
            createTimeStamp = minCreateStamp,
            typeTag = detectedTypeTag
        )
    }

    private fun parseEpisode(epDir: File, entryJson: JSONObject): BiliEpisode {
        val rawTitle = unescapeHtml(entryJson.optString("title", "").trim())
        val isCompleted = entryJson.optBoolean("is_completed", false)
        val totalTimeMillis = entryJson.optLong("total_time_milli", 0L)
        val timeUpdateStamp = entryJson.optLong("time_update_stamp", 0L)
        val danmakuCount = entryJson.optInt("danmaku_count", 0)
        val entryTypeTag = entryJson.optString("type_tag", "")
        val entryQualityDesc = unescapeHtml(entryJson.optString("quality_pithy_description", "").trim())

        val epObj = entryJson.optJSONObject("ep")
        val pageObj = entryJson.optJSONObject("page_data")

        val episodeLabel: String
        val sortKey: Double
        if (epObj != null) {
            val idx = unescapeHtml(epObj.optString("index", "").trim())
            val idxTitle = unescapeHtml(epObj.optString("index_title", "").trim())
            episodeLabel = when {
                idx.isNotEmpty() && idxTitle.isNotEmpty() -> {
                    if (idx.toDoubleOrNull() != null) "第${idx}话 $idxTitle" else "$idx $idxTitle"
                }
                idx.isNotEmpty() -> if (idx.toDoubleOrNull() != null) "第${idx}话" else idx
                idxTitle.isNotEmpty() -> idxTitle
                else -> epDir.name
            }
            sortKey = idx.toDoubleOrNull() ?: epDir.name.toDoubleOrNull() ?: Double.MAX_VALUE
        } else if (pageObj != null) {
            val pageNum = pageObj.optInt("page", 0)
            val part = unescapeHtml(pageObj.optString("part", "").trim())
            episodeLabel = when {
                part.isNotEmpty() && part != rawTitle && part != "P$pageNum" -> {
                    if (pageNum > 0) "P$pageNum $part" else part
                }
                pageNum > 0 -> "P$pageNum"
                else -> epDir.name
            }
            sortKey = if (pageNum > 0) {
                pageNum.toDouble()
            } else {
                epDir.name.removePrefix("c_").toDoubleOrNull() ?: Double.MAX_VALUE
            }
        } else {
            episodeLabel = epDir.name
            sortKey = epDir.name.removePrefix("c_").toDoubleOrNull() ?: Double.MAX_VALUE
        }

        val localCoverPath = listOf("cover.jpg", "cover.png", "cover.webp")
            .map { File(epDir, it) }
            .firstOrNull { it.isFile && it.length() > 0L }
            ?.absolutePath

        val rawCover = entryJson.optString("cover", "").trim()
            .ifEmpty { epObj?.optString("cover", "")?.trim().orEmpty() }
        val remoteCoverUrl = normalizeCoverUrl(rawCover)

        val danmakuFile = File(epDir, "danmaku.xml")
        val danmakuPath = if (danmakuFile.isFile && danmakuFile.length() > 0L) {
            danmakuFile.absolutePath
        } else {
            null
        }

        val qualities = mutableListOf<BiliQualityStream>()
        val subDirs = epDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        for (subDir in subDirs) {
            val stream = scanQualityDir(subDir, entryTypeTag, entryQualityDesc) ?: continue
            qualities.add(stream)
        }

        val sortedQualities = qualities.sortedWith(
            compareBy<BiliQualityStream> { it.isDrmProtected }
                .thenByDescending { it.qualityDirName.toIntOrNull() ?: -1 }
                .thenByDescending { it.totalBytes }
        )

        return BiliEpisode(
            episodeDirName = epDir.name,
            title = rawTitle.ifEmpty { epDir.name },
            episodeLabel = episodeLabel,
            sortKey = sortKey,
            totalTimeMillis = totalTimeMillis,
            timeUpdateStamp = timeUpdateStamp,
            isCompleted = isCompleted,
            localCoverPath = localCoverPath,
            remoteCoverUrl = remoteCoverUrl,
            danmakuPath = danmakuPath,
            danmakuCount = danmakuCount,
            qualities = sortedQualities,
            hasPlayableMedia = sortedQualities.isNotEmpty()
        )
    }

    private fun scanQualityDir(
        subDir: File,
        entryTypeTag: String,
        entryQualityDesc: String
    ): BiliQualityStream? {
        val indexFile = File(subDir, "index.json")
        val indexJson = if (indexFile.isFile && indexFile.length() > 0L) {
            try {
                JSONObject(indexFile.readText(Charsets.UTF_8))
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        val indexDesc = unescapeHtml(indexJson?.optString("description", "")?.trim().orEmpty())

        // 1. Check DASH (video.m4s + optional audio.m4s)
        val videoM4s = File(subDir, "video.m4s")
        if (videoM4s.isFile && videoM4s.length() > 0L) {
            val audioM4s = File(subDir, "audio.m4s")
            val hasAudio = audioM4s.isFile && audioM4s.length() > 0L
            val totalBytes = videoM4s.length() + if (hasAudio) audioM4s.length() else 0L

            val (isDrm, codecHint) = inspectDashIndex(indexJson)
            val label = resolveQualityLabel(
                dirName = subDir.name,
                entryTypeTag = entryTypeTag,
                entryQualityDesc = entryQualityDesc,
                indexDesc = indexDesc
            )

            return BiliQualityStream(
                qualityDirName = subDir.name,
                qualityLabel = label,
                totalBytes = totalBytes,
                streamType = StreamType.DASH,
                videoPath = videoM4s.absolutePath,
                audioPath = if (hasAudio) audioM4s.absolutePath else null,
                isDrmProtected = isDrm,
                codecHint = codecHint
            )
        }

        // 2. Check legacy segmented files: 0.blv, 1.blv, 0.flv, 0.mp4, etc.
        val files = subDir.listFiles()?.filter { it.isFile && it.length() > 0L } ?: emptyList()
        val indexedSegments = files.mapNotNull { file ->
            val match = SEGMENT_FILE_REGEX.matchEntire(file.name) ?: return@mapNotNull null
            val idx = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val ext = match.groupValues[2].uppercase()
            Triple(idx, ext, file)
        }.sortedBy { it.first }

        if (indexedSegments.isNotEmpty()) {
            val segmentPaths = indexedSegments.map { it.third.absolutePath }
            val totalBytes = indexedSegments.sumOf { it.third.length() }
            val durations = extractSegmentDurations(indexJson, segmentPaths.size)
            val codecHint = indexedSegments.first().second
            val label = indexDesc.ifEmpty {
                if (subDir.name == entryTypeTag && entryQualityDesc.isNotEmpty()) {
                    entryQualityDesc
                } else {
                    mapLegacyTagLabel(subDir.name, codecHint)
                }
            }

            return BiliQualityStream(
                qualityDirName = subDir.name,
                qualityLabel = label,
                totalBytes = totalBytes,
                streamType = StreamType.SEGMENTED,
                segmentPaths = segmentPaths,
                segmentDurationsMs = durations,
                isDrmProtected = false,
                codecHint = codecHint
            )
        }

        return null
    }

    private fun inspectDashIndex(indexJson: JSONObject?): Pair<Boolean, String> {
        if (indexJson == null) return false to "DASH"
        var isDrm = false
        var codec = "DASH"

        fun inspectArray(arr: JSONArray?, isVideo: Boolean) {
            if (arr == null || arr.length() == 0) return
            val obj = arr.optJSONObject(0) ?: return
            if (obj.optString("widevinePssh", "").isNotBlank() ||
                obj.optString("bilidrmUri", "").isNotBlank()
            ) {
                isDrm = true
            }
            if (isVideo) {
                codec = when (obj.optInt("codecid", 0)) {
                    13 -> "AV1"
                    12 -> "HEVC"
                    7 -> "AVC"
                    else -> "DASH"
                }
            }
        }

        inspectArray(indexJson.optJSONArray("video"), isVideo = true)
        inspectArray(indexJson.optJSONArray("audio"), isVideo = false)
        return isDrm to codec
    }

    private fun extractSegmentDurations(indexJson: JSONObject?, count: Int): List<Long> {
        val segArray = indexJson?.optJSONArray("segment_list") ?: return emptyList()
        val list = mutableListOf<Long>()
        val limit = minOf(segArray.length(), count)
        for (i in 0 until limit) {
            val dur = segArray.optJSONObject(i)?.optLong("duration", 0L) ?: 0L
            list.add(dur)
        }
        return list
    }

    private fun resolveQualityLabel(
        dirName: String,
        entryTypeTag: String,
        entryQualityDesc: String,
        indexDesc: String
    ): String {
        val mapped = when (dirName) {
            "127" -> "8K"
            "126" -> "杜比视界"
            "125" -> "HDR"
            "120" -> "4K"
            "116" -> "1080P60"
            "112" -> "1080P+"
            "80" -> "1080P"
            "74" -> "720P60"
            "64" -> "720P"
            "32" -> "480P"
            "16" -> "360P"
            else -> ""
        }
        if (mapped.isNotEmpty()) return mapped
        if (dirName == entryTypeTag && entryQualityDesc.isNotEmpty()) return entryQualityDesc
        if (indexDesc.isNotEmpty()) return indexDesc
        return dirName
    }

    private fun mapLegacyTagLabel(dirName: String, extHint: String): String {
        val suffix = dirName.substringAfterLast('.', "")
        return when (suffix) {
            "80" -> "1080P"
            "64" -> "720P"
            "32" -> "480P"
            "16" -> "360P"
            else -> extHint
        }
    }

    private fun hasBangumiSeasonId(entryJson: JSONObject): Boolean {
        val sid = entryJson.opt("season_id") ?: entryJson.opt("seasion_id") ?: return false
        return when (sid) {
            is Number -> sid.toLong() > 0L
            is String -> sid.isNotBlank() && sid != "0"
            else -> false
        }
    }

    private fun normalizeCoverUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val cleaned = raw.replace("\\/", "/")
        return when {
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            cleaned.startsWith("http://", ignoreCase = true) -> "https://" + cleaned.substring(7)
            cleaned.startsWith("//") -> "https:$cleaned"
            else -> cleaned
        }
    }

    internal fun unescapeHtml(input: String): String {
        if (!input.contains('&')) return input
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        out = NUMERIC_ENTITY_REGEX.replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        out = HEX_ENTITY_REGEX.replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        return out.trim()
    }

    fun groupsToJson(groups: List<BiliMediaGroup>): String {
        val root = JSONArray()
        for (g in groups) {
            val gObj = JSONObject().apply {
                put("groupId", g.groupId)
                put("title", g.title)
                put("isBangumi", g.isBangumi)
                put("ownerName", g.ownerName)
                put("localCoverPath", g.localCoverPath ?: JSONObject.NULL)
                put("remoteCoverUrl", g.remoteCoverUrl ?: JSONObject.NULL)
                put("totalBytes", g.totalBytes)
                put("latestUpdateStamp", g.latestUpdateStamp)
                put("hasPlayableEpisode", g.hasPlayableEpisode)
                put("avid", g.avid)
                put("bvid", g.bvid)
                put("createTimeStamp", g.createTimeStamp)
                put("typeTag", g.typeTag)
            }
            val epArr = JSONArray()
            for (ep in g.episodes) {
                val epObj = JSONObject().apply {
                    put("episodeDirName", ep.episodeDirName)
                    put("title", ep.title)
                    put("episodeLabel", ep.episodeLabel)
                    put("sortKey", ep.sortKey)
                    put("totalTimeMillis", ep.totalTimeMillis)
                    put("timeUpdateStamp", ep.timeUpdateStamp)
                    put("isCompleted", ep.isCompleted)
                    put("localCoverPath", ep.localCoverPath ?: JSONObject.NULL)
                    put("remoteCoverUrl", ep.remoteCoverUrl ?: JSONObject.NULL)
                    put("danmakuPath", ep.danmakuPath ?: JSONObject.NULL)
                    put("danmakuCount", ep.danmakuCount)
                    put("hasPlayableMedia", ep.hasPlayableMedia)
                }
                val qArr = JSONArray()
                for (q in ep.qualities) {
                    val qObj = JSONObject().apply {
                        put("qualityDirName", q.qualityDirName)
                        put("qualityLabel", q.qualityLabel)
                        put("totalBytes", q.totalBytes)
                        put("streamType", q.streamType.name)
                        put("videoPath", q.videoPath ?: JSONObject.NULL)
                        put("audioPath", q.audioPath ?: JSONObject.NULL)
                        put("segmentPaths", JSONArray(q.segmentPaths))
                        put("segmentDurationsMs", JSONArray(q.segmentDurationsMs))
                        put("isDrmProtected", q.isDrmProtected)
                        put("codecHint", q.codecHint)
                    }
                    qArr.put(qObj)
                }
                epObj.put("qualities", qArr)
                epArr.put(epObj)
            }
            gObj.put("episodes", epArr)
            root.put(gObj)
        }
        return root.toString()
    }

    fun parseScanJson(json: String): List<BiliMediaGroup> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val groups = mutableListOf<BiliMediaGroup>()
        for (i in 0 until arr.length()) {
            val gObj = arr.getJSONObject(i)
            val epArr = gObj.optJSONArray("episodes") ?: JSONArray()
            val episodes = mutableListOf<BiliEpisode>()
            for (j in 0 until epArr.length()) {
                val epObj = epArr.getJSONObject(j)
                val qArr = epObj.optJSONArray("qualities") ?: JSONArray()
                val qualities = mutableListOf<BiliQualityStream>()
                for (k in 0 until qArr.length()) {
                    val qObj = qArr.getJSONObject(k)
                    val segPathArr = qObj.optJSONArray("segmentPaths") ?: JSONArray()
                    val segPaths = List(segPathArr.length()) { idx -> segPathArr.getString(idx) }
                    val segDurArr = qObj.optJSONArray("segmentDurationsMs") ?: JSONArray()
                    val segDurs = List(segDurArr.length()) { idx -> segDurArr.getLong(idx) }

                    qualities.add(
                        BiliQualityStream(
                            qualityDirName = qObj.getString("qualityDirName"),
                            qualityLabel = qObj.getString("qualityLabel"),
                            totalBytes = qObj.getLong("totalBytes"),
                            streamType = StreamType.valueOf(qObj.getString("streamType")),
                            videoPath = qObj.optStringOrNull("videoPath"),
                            audioPath = qObj.optStringOrNull("audioPath"),
                            segmentPaths = segPaths,
                            segmentDurationsMs = segDurs,
                            isDrmProtected = qObj.optBoolean("isDrmProtected", false),
                            codecHint = qObj.optString("codecHint", "")
                        )
                    )
                }
                episodes.add(
                    BiliEpisode(
                        episodeDirName = epObj.getString("episodeDirName"),
                        title = epObj.getString("title"),
                        episodeLabel = epObj.getString("episodeLabel"),
                        sortKey = epObj.getDouble("sortKey"),
                        totalTimeMillis = epObj.getLong("totalTimeMillis"),
                        timeUpdateStamp = epObj.getLong("timeUpdateStamp"),
                        isCompleted = epObj.getBoolean("isCompleted"),
                        localCoverPath = epObj.optStringOrNull("localCoverPath"),
                        remoteCoverUrl = epObj.optStringOrNull("remoteCoverUrl"),
                        danmakuPath = epObj.optStringOrNull("danmakuPath"),
                        danmakuCount = epObj.optInt("danmakuCount", 0),
                        qualities = qualities,
                        hasPlayableMedia = epObj.optBoolean("hasPlayableMedia", false)
                    )
                )
            }
            groups.add(
                BiliMediaGroup(
                    groupId = gObj.getString("groupId"),
                    title = gObj.getString("title"),
                    isBangumi = gObj.getBoolean("isBangumi"),
                    ownerName = gObj.optString("ownerName", ""),
                    localCoverPath = gObj.optStringOrNull("localCoverPath"),
                    remoteCoverUrl = gObj.optStringOrNull("remoteCoverUrl"),
                    totalBytes = gObj.optLong("totalBytes", 0L),
                    latestUpdateStamp = gObj.optLong("latestUpdateStamp", 0L),
                    episodes = episodes,
                    hasPlayableEpisode = gObj.optBoolean("hasPlayableEpisode", false),
                    avid = gObj.optLong("avid", 0L),
                    bvid = gObj.optString("bvid", ""),
                    createTimeStamp = gObj.optLong("createTimeStamp", 0L),
                    typeTag = gObj.optString("typeTag", "")
                )
            )
        }
        return groups
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "")
        return v.ifEmpty { null }
    }
}
