package com.leanbitlab.leantype.gif.providers

import com.leanbitlab.leantype.gif.storage.FetchCache
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaChoiceTest {
    private fun format(url: String, size: Any? = null) = JSONObject().put("url", url).apply { if (size != null) put("size", size) }
    private fun chosen(vararg formats: JSONObject?) = firstThatFits(*formats)?.optString("url")

    @Test
    fun testFirstFormatThatCanBeFetchedIsChosen() {
        // GIPHY sends sizes as text
        assertEquals("medium", chosen(format("original", "20000000"), format("medium", "5000000")))
        assertEquals("original", chosen(format("original", "8388608"), format("medium", "5000000")))
        assertEquals("unknown", chosen(format("unknown"), format("medium", 5)))
        assertEquals("smaller", chosen(format("big", 30_000_000), format("smaller", 10_000_000)))
        assertEquals("medium", chosen(null, format(""), format("medium")))
        assertEquals(null, chosen(null, format("")))
    }

    @Test
    fun testCacheNameFollowsTheUrl() {
        fun name(url: String) = FetchCache.cacheName(url.toHttpUrl())
        assertNotEquals(name("https://static.klipy.com/a/1.gif"), name("https://static.klipy.com/b/1.gif"))
        assertNotEquals(name("https://static.klipy.com/get?id=1"), name("https://static.klipy.com/get?id=2"))
        // the query of a GIPHY address only holds tracking that changes with every search
        assertEquals(name("https://media1.giphy.com/media/x/giphy.gif?cid=1"), name("https://media1.giphy.com/media/x/giphy.gif?cid=2"))
    }
}
