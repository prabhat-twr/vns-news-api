package com.banarasbuzz.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsTest {
    private val json = """
        {"updatedAt":"2026-12-13T19:16:08Z","shorts":[
          {"id":"old1","title":"Ghat","channel":"A","publishedAt":"2026-12-10T05:00:00Z","durationSec":30,"views":1500,"thumbnail":"https://i.ytimg.com/vi/old1/hq.jpg"},
          {"id":"new1","title":"Aarti","channel":"B","publishedAt":"2026-12-13T05:00:00Z","durationSec":12,"views":0},
          {"id":"new1","title":"duplicate","channel":"B","publishedAt":"2026-12-13T05:00:00Z"},
          {"title":"no id"}
        ]}
    """.trimIndent()

    @Test
    fun parsesNewestFirstWithoutDuplicates() {
        val shorts = parseShorts(json)
        assertEquals(listOf("new1", "old1"), shorts.map { it.id })
        assertEquals(1500L, shorts[1].views)
        assertTrue(shorts[0].publishedMillis > shorts[1].publishedMillis)
    }

    @Test
    fun badOrMissingFileGivesEmptyList() {
        assertTrue(parseShorts(null).isEmpty())
        assertTrue(parseShorts("not json").isEmpty())
    }

    @Test
    fun feedPicksUpShortsFile() {
        val feed = assembleFeed { name -> if (name == "shorts.json") json else null }
        assertEquals(2, feed.shorts.size)
    }

    @Test
    fun embedKeepsOnlySafeIdCharacters() {
        val html = embedHtml("abc_-1\"><script>")
        assertTrue(html.contains("embed/abc_-1script?"))
        assertFalse(html.contains("abc_-1\"><script>"))
        assertTrue(html.contains("controls=0"))
    }

    @Test
    fun compactViewCounts() {
        assertEquals("950", compactViews(950))
        assertEquals("1.5K", compactViews(1500))
        assertEquals("2M", compactViews(2_000_000))
    }
}

class NewsReelsTest {
    private fun item(id: String, city: String, t: Long) =
        NewsItem(id, "t$id", "", city, city, "", null, null, "", false, t)

    @Test
    fun onlyVaranasiNewestFirst() {
        val list = varanasiNews(listOf(item("a", "varanasi", 1), item("b", "prayagraj", 5), item("c", "varanasi", 9)))
        assertEquals(listOf("c", "a"), list.map { it.id })
    }
}

class AssistantTest {
    @Test
    fun groundingWorksWithEmptyFeedAndNamesVaranasiNews() {
        assertTrue(groundingPrompt(Feed()).contains("not loaded"))
        val n = NewsItem("1", "गंगा घाट पर सफाई अभियान", "", "varanasi", "varanasi", "", null, null, "", false, 5)
        assertTrue(groundingPrompt(Feed(news = listOf(n))).contains("गंगा घाट पर सफाई अभियान"))
    }
}

class VoiceTest {
    @Test
    fun speechTextHasNoMarkdownLinksOrEmoji() {
        val out = cleanForSpeech("**गंगा आरती** शाम 6 बजे 🙏✨ देखें https://x.com/a #kashi")
        assertEquals("गंगा आरती शाम 6 बजे देखें kashi", out)
    }

    @Test
    fun voiceStyleAsksForSpokenAnswers() {
        assertTrue(VOICE_STYLE.contains("SPOKEN"))
    }
}
