package com.rin.bilicacheplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliOnlineInfoFetcherTest {

    @Test
    fun parseVideoApiJsonHandlesSuccessAndUnavailable() {
        val okJson = """
            {
              "code": 0,
              "message": "0",
              "data": {
                "bvid": "BV1xx411c7mD",
                "aid": 47,
                "tname": "音乐综合",
                "title": "汤姆的钢琴演奏",
                "pubdate": 1300000000,
                "desc": "经典老视频",
                "owner": { "mid": 12345, "name": "UP主测试" },
                "stat": { "view": 150000, "danmaku": 3200, "reply": 450, "favorite": 8900, "coin": 1200, "like": 6700 }
              }
            }
        """.trimIndent()

        val ok = BiliOnlineInfoFetcher.parseVideoApiJson(okJson)
        assertTrue(ok is OnlineInfoResult.VideoOnline)
        val v = ok as OnlineInfoResult.VideoOnline
        assertEquals("BV1xx411c7mD", v.bvid)
        assertEquals(47L, v.avid)
        assertEquals("UP主测试", v.ownerName)
        assertEquals(12345L, v.ownerMid)
        assertEquals(150000L, v.view)
        assertEquals(6700L, v.like)

        val deletedJson = """{"code":-404,"message":"啥都木有","ttl":1}"""
        val unavail = BiliOnlineInfoFetcher.parseVideoApiJson(deletedJson)
        assertTrue(unavail is OnlineInfoResult.Unavailable)
        val u = unavail as OnlineInfoResult.Unavailable
        assertEquals(-404, u.code)
        assertEquals("啥都木有", u.reason)
    }

    @Test
    fun parseBangumiApiJsonHandlesSuccessAndUnavailable() {
        val okJson = """
            {
              "code": 0,
              "message": "success",
              "result": {
                "season_id": 2539,
                "title": "魔法少女小圆",
                "badge": "独家",
                "evaluate": "神作",
                "publish": { "pub_time_show": "2011年1月7日开播" },
                "rating": { "score": 9.8, "count": 120000 },
                "stat": { "views": 146433727, "favorites": 4500000 },
                "episodes": [ {}, {}, {} ]
              }
            }
        """.trimIndent()

        val ok = BiliOnlineInfoFetcher.parseBangumiApiJson(okJson, "2539")
        assertTrue(ok is OnlineInfoResult.BangumiOnline)
        val b = ok as OnlineInfoResult.BangumiOnline
        assertEquals("魔法少女小圆", b.title)
        assertEquals("独家", b.badge)
        assertEquals(9.8, b.score, 0.01)
        assertEquals(3, b.episodeCount)

        val goneJson = """{"code":62002,"message":"稿件不可见"}"""
        val unavail = BiliOnlineInfoFetcher.parseVideoApiJson(goneJson)
        assertTrue(unavail is OnlineInfoResult.Unavailable)
        assertEquals(62002, (unavail as OnlineInfoResult.Unavailable).code)
    }

    @Test
    fun wbiSigningMatchesBilibiliReferenceVector() {
        val mixinKey = BiliOnlineInfoFetcher.deriveMixinKey(
            imgUrl = "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
            subUrl = "https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"
        )
        assertEquals("ea1db124af3c7062474693fa704f4ff8", mixinKey)

        val signed = BiliOnlineInfoFetcher.signWbiQuery(
            params = linkedMapOf("foo" to "114", "bar" to "514", "baz" to "1919810!()*"),
            mixinKey = mixinKey,
            wtsSec = 1702204169L
        )
        assertEquals(
            "bar=514&baz=1919810&foo=114&wts=1702204169&w_rid=6149fdadf571698ca7e6a567265cd0ee",
            signed
        )
    }
}
