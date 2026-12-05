package com.rin.bilicacheplayer.data

import com.rin.bilicacheplayer.model.BiliMediaGroup
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

sealed interface OnlineInfoResult {
    data object Idle : OnlineInfoResult
    data object Loading : OnlineInfoResult

    data class VideoOnline(
        val title: String,
        val bvid: String,
        val avid: Long,
        val ownerName: String,
        val ownerMid: Long,
        val tname: String,
        val pubDateSec: Long,
        val view: Long,
        val danmaku: Long,
        val like: Long,
        val coin: Long,
        val favorite: Long,
        val reply: Long,
        val desc: String
    ) : OnlineInfoResult

    data class BangumiOnline(
        val title: String,
        val seasonId: String,
        val badge: String,
        val statusText: String,
        val score: Double,
        val scoreCount: Long,
        val views: Long,
        val favorites: Long,
        val episodeCount: Int,
        val evaluate: String
    ) : OnlineInfoResult

    data class Unavailable(
        val code: Int,
        val reason: String
    ) : OnlineInfoResult

    data class Error(
        val message: String
    ) : OnlineInfoResult
}

object BiliOnlineInfoFetcher {

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val WBI_KEY_TTL_MS = 2L * 60L * 60L * 1000L

    private val MIXIN_KEY_ENC_TAB = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    )

    private val cache = ConcurrentHashMap<String, OnlineInfoResult>()

    @Volatile
    private var cachedGuestCookie: String? = null

    @Volatile
    private var cachedWbiMixinKey: String? = null

    @Volatile
    private var cachedWbiKeyAtMs: Long = 0L

    fun fetch(group: BiliMediaGroup, forceRefresh: Boolean = false): OnlineInfoResult {
        if (!forceRefresh) {
            cache[group.groupId]?.let { return it }
        }

        val result = try {
            if (group.isBangumi) {
                fetchBangumi(group)
            } else {
                fetchVideo(group)
            }
        } catch (t: Throwable) {
            OnlineInfoResult.Error(t.message ?: "网络请求失败")
        }

        if (result is OnlineInfoResult.VideoOnline ||
            result is OnlineInfoResult.BangumiOnline ||
            result is OnlineInfoResult.Unavailable
        ) {
            cache[group.groupId] = result
        }
        return result
    }

    fun buildBilibiliUrl(group: BiliMediaGroup): String? {
        return if (group.isBangumi) {
            val sid = group.groupId.removePrefix("s_")
            if (sid.isNotBlank()) "https://www.bilibili.com/bangumi/play/ss$sid" else null
        } else {
            when {
                group.bvid.isNotBlank() -> "https://www.bilibili.com/video/${group.bvid}"
                group.avid > 0L -> "https://www.bilibili.com/video/av${group.avid}"
                else -> group.groupId.toLongOrNull()?.let { "https://www.bilibili.com/video/av$it" }
            }
        }
    }

    private fun fetchVideo(group: BiliMediaGroup): OnlineInfoResult {
        val params: Map<String, String>
        val query: String
        when {
            group.bvid.isNotBlank() -> {
                params = mapOf("bvid" to group.bvid)
                query = "bvid=${URLEncoder.encode(group.bvid, "UTF-8")}"
            }
            group.avid > 0L -> {
                params = mapOf("aid" to group.avid.toString())
                query = "aid=${group.avid}"
            }
            else -> {
                val idNum = group.groupId.toLongOrNull()
                    ?: return OnlineInfoResult.Error("无法识别该视频的 av/BV 号")
                params = mapOf("aid" to idNum.toString())
                query = "aid=$idNum"
            }
        }

        var response: Pair<Int, String>? = null

        val initialKey = ensureWbiMixinKey(forceRefresh = false)
        if (!initialKey.isNullOrBlank()) {
            val signedQuery = signWbiQuery(params, initialKey)
            response = httpGet("https://api.bilibili.com/x/web-interface/wbi/view?$signedQuery")
        }

        if (response == null || response.first == 412) {
            ensureGuestCookie(forceRefresh = true)
            val refreshedKey = ensureWbiMixinKey(forceRefresh = true)
            if (!refreshedKey.isNullOrBlank()) {
                val signedQuery = signWbiQuery(params, refreshedKey)
                response = httpGet("https://api.bilibili.com/x/web-interface/wbi/view?$signedQuery")
            }
        }

        if (response == null || response.first == 412) {
            response = httpGet("https://api.bilibili.com/x/web-interface/view?$query")
        }

        val (code, body) = response
        if (code == 412) {
            return OnlineInfoResult.Error("B站接口触发临时风控 (412)，请检查代理或稍后重试")
        }
        if (code !in 200..299) {
            return OnlineInfoResult.Error("请求失败 (HTTP $code)")
        }
        return parseVideoApiJson(body)
    }

    private fun fetchBangumi(group: BiliMediaGroup): OnlineInfoResult {
        val seasonId = group.groupId.removePrefix("s_")
        if (seasonId.isBlank()) return OnlineInfoResult.Error("无效的番剧 season_id")
        val url = "https://api.bilibili.com/pgc/view/web/season?season_id=${URLEncoder.encode(seasonId, "UTF-8")}"
        var (code, body) = httpGet(url)
        if (code == 412) {
            val retry = httpGet(url, forceRefreshCookie = true)
            code = retry.first
            body = retry.second
        }
        if (code == 412) {
            return OnlineInfoResult.Error("B站接口触发临时风控 (412)，请检查代理或稍后重试")
        }
        if (code !in 200..299) {
            return OnlineInfoResult.Error("请求失败 (HTTP $code)")
        }
        return parseBangumiApiJson(body, seasonId)
    }

    internal fun deriveMixinKey(imgUrl: String, subUrl: String): String {
        fun extractStem(url: String): String {
            val file = url.substringAfterLast('/').substringBefore('?')
            return file.substringBeforeLast('.')
        }
        val raw = extractStem(imgUrl) + extractStem(subUrl)
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(32)
        for (i in 0 until 32) {
            val idx = MIXIN_KEY_ENC_TAB[i]
            if (idx < raw.length) {
                sb.append(raw[idx])
            }
        }
        return sb.toString()
    }

    internal fun signWbiQuery(
        params: Map<String, String>,
        mixinKey: String,
        wtsSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val sorted = TreeMap<String, String>(params)
        sorted["wts"] = wtsSec.toString()
        val encoded = sorted.entries.joinToString("&") { (k, v) ->
            val cleanVal = v.filterNot { it == '!' || it == '\'' || it == '(' || it == ')' || it == '*' }
            val ek = URLEncoder.encode(k, "UTF-8").replace("+", "%20")
            val ev = URLEncoder.encode(cleanVal, "UTF-8").replace("+", "%20")
            "$ek=$ev"
        }
        val digest = MessageDigest.getInstance("MD5").digest((encoded + mixinKey).toByteArray(Charsets.UTF_8))
        val wRid = digest.joinToString("") { "%02x".format(it) }
        return "$encoded&w_rid=$wRid"
    }

    private fun ensureGuestCookie(forceRefresh: Boolean = false): String? {
        if (forceRefresh) {
            cachedGuestCookie = null
        } else {
            cachedGuestCookie?.let { return it }
        }

        val cookies = LinkedHashMap<String, String>()

        // 1. Visit bilibili.com homepage without redirects to capture b_nut & initial buvid3 cookies
        try {
            val homeConn = (URL("https://www.bilibili.com/").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            }
            homeConn.responseCode
            for ((headerName, values) in homeConn.headerFields) {
                if (headerName != null && headerName.equals("set-cookie", ignoreCase = true)) {
                    for (rawCookie in values) {
                        val pair = rawCookie.substringBefore(';')
                        val eqIdx = pair.indexOf('=')
                        if (eqIdx > 0) {
                            val name = pair.substring(0, eqIdx).trim()
                            val value = pair.substring(eqIdx + 1).trim()
                            if (name.isNotBlank() && value.isNotBlank()) {
                                cookies[name] = value
                            }
                        }
                    }
                }
            }
            homeConn.disconnect()
        } catch (_: Throwable) {
        }

        // 2. Fetch buvid3 / buvid4 from finger/spi to complement guest cookies
        try {
            val spiConn = (URL("https://api.bilibili.com/x/frontend/finger/spi").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                applyBrowserHeaders(this)
                if (cookies.isNotEmpty()) {
                    setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                }
            }
            if (spiConn.responseCode in 200..299) {
                val txt = spiConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val data = JSONObject(txt).optJSONObject("data")
                val b3 = data?.optString("b_3", "").orEmpty()
                val b4 = data?.optString("b_4", "").orEmpty()
                if (b3.isNotBlank() && cookies["buvid3"].isNullOrBlank()) {
                    cookies["buvid3"] = b3
                }
                if (b4.isNotBlank()) {
                    cookies["buvid4"] = b4
                }
            }
            spiConn.disconnect()
        } catch (_: Throwable) {
        }

        val merged = cookies.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString("; ") { "${it.key}=${it.value}" }
            .ifBlank { null }

        if (merged != null) {
            cachedGuestCookie = merged
        }
        return merged
    }

    private fun ensureWbiMixinKey(forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cachedWbiMixinKey
            if (!cached.isNullOrBlank() && (now - cachedWbiKeyAtMs) < WBI_KEY_TTL_MS) {
                return cached
            }
        } else {
            cachedWbiMixinKey = null
        }

        return try {
            val (code, body) = httpGet("https://api.bilibili.com/x/web-interface/nav", forceRefreshCookie = false)
            if (code !in 200..299 || body.isBlank()) return null
            val wbiImg = JSONObject(body).optJSONObject("data")?.optJSONObject("wbi_img") ?: return null
            val imgUrl = wbiImg.optString("img_url", "")
            val subUrl = wbiImg.optString("sub_url", "")
            val derived = deriveMixinKey(imgUrl, subUrl)
            if (derived.isNotBlank()) {
                cachedWbiMixinKey = derived
                cachedWbiKeyAtMs = System.currentTimeMillis()
                derived
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun applyBrowserHeaders(conn: HttpURLConnection) {
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Origin", "https://www.bilibili.com")
        conn.setRequestProperty("Referer", "https://www.bilibili.com/")
        conn.setRequestProperty("Accept", "application/json, text/plain, */*")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        conn.setRequestProperty("Sec-Fetch-Site", "same-site")
        conn.setRequestProperty("Sec-Fetch-Mode", "cors")
        conn.setRequestProperty("Sec-Fetch-Dest", "empty")
    }

    private fun httpGet(urlStr: String, forceRefreshCookie: Boolean = false): Pair<Int, String> {
        val cookie = ensureGuestCookie(forceRefresh = forceRefreshCookie)
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 8000
            requestMethod = "GET"
            applyBrowserHeaders(this)
            if (!cookie.isNullOrBlank()) {
                setRequestProperty("Cookie", cookie)
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to body
    }

    internal fun parseVideoApiJson(json: String): OnlineInfoResult {
        if (json.isBlank()) return OnlineInfoResult.Error("B站返回内容为空")
        val root = JSONObject(json)
        val apiCode = root.optInt("code", -1)
        val msg = root.optString("message", "").ifBlank { "未知状态" }
        if (apiCode != 0) {
            return OnlineInfoResult.Unavailable(apiCode, msg)
        }
        val data = root.optJSONObject("data")
            ?: return OnlineInfoResult.Unavailable(-1, "无视频详情数据")
        val owner = data.optJSONObject("owner")
        val stat = data.optJSONObject("stat")
        return OnlineInfoResult.VideoOnline(
            title = data.optString("title", ""),
            bvid = data.optString("bvid", ""),
            avid = data.optLong("aid", 0L),
            ownerName = owner?.optString("name", "").orEmpty(),
            ownerMid = owner?.optLong("mid", 0L) ?: 0L,
            tname = data.optString("tname", "").ifBlank { data.optString("tname_v2", "") },
            pubDateSec = data.optLong("pubdate", 0L),
            view = stat?.optLong("view", 0L) ?: 0L,
            danmaku = stat?.optLong("danmaku", 0L) ?: 0L,
            like = stat?.optLong("like", 0L) ?: 0L,
            coin = stat?.optLong("coin", 0L) ?: 0L,
            favorite = stat?.optLong("favorite", 0L) ?: 0L,
            reply = stat?.optLong("reply", 0L) ?: 0L,
            desc = data.optString("desc", "").trim()
        )
    }

    internal fun parseBangumiApiJson(json: String, fallbackSeasonId: String = ""): OnlineInfoResult {
        if (json.isBlank()) return OnlineInfoResult.Error("B站返回内容为空")
        val root = JSONObject(json)
        val apiCode = root.optInt("code", -1)
        val msg = root.optString("message", "").ifBlank { "未知状态" }
        if (apiCode != 0) {
            return OnlineInfoResult.Unavailable(apiCode, msg)
        }
        val res = root.optJSONObject("result")
            ?: return OnlineInfoResult.Unavailable(-1, "无番剧详情数据")
        val rating = res.optJSONObject("rating")
        val stat = res.optJSONObject("stat")
        val publish = res.optJSONObject("publish")
        val episodesArr = res.optJSONArray("episodes")
        val seasonId = res.optLong("season_id", 0L).let {
            if (it > 0L) it.toString() else fallbackSeasonId
        }
        return OnlineInfoResult.BangumiOnline(
            title = res.optString("title", ""),
            seasonId = seasonId,
            badge = res.optString("badge", ""),
            statusText = publish?.optString("pub_time_show", "")?.ifBlank {
                res.optString("subtitle", "")
            }.orEmpty(),
            score = rating?.optDouble("score", 0.0) ?: 0.0,
            scoreCount = rating?.optLong("count", 0L) ?: 0L,
            views = stat?.optLong("views", 0L) ?: 0L,
            favorites = stat?.optLong("favorites", 0L) ?: 0L,
            episodeCount = episodesArr?.length() ?: 0,
            evaluate = res.optString("evaluate", "").trim()
        )
    }
}
