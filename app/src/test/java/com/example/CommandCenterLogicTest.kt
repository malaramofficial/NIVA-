package com.example

import com.example.data.model.CreatorGoal
import com.example.data.remote.MarketNewsFetcher
import com.example.notifications.MorningBriefScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CommandCenterLogicTest {

    @Test
    fun parsesBusinessRssFeedXmlCleanlyAndRespectsLimit() {
        val sampleRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Business</title>
                <item>
                  <title>Nifty and Sensex open higher on global cues - Economic Times</title>
                  <link>https://example.com/news/1</link>
                  <pubDate>Wed, 02 Dec 2026 03:30:00 GMT</pubDate>
                  <source url="https://economictimes.com">Economic Times</source>
                </item>
                <item>
                  <title>IT and banking stocks lead early gains - Mint</title>
                  <link>https://example.com/news/2</link>
                  <pubDate>Wed, 02 Dec 2026 03:15:00 GMT</pubDate>
                </item>
                <item>
                  <title>Third headline ignored by limit - Moneycontrol</title>
                  <link>https://example.com/news/3</link>
                  <pubDate>Wed, 02 Dec 2026 03:00:00 GMT</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = MarketNewsFetcher.parseRssXml(sampleRss, limit = 2)
        assertEquals(2, items.size)
        assertEquals("Nifty and Sensex open higher on global cues", items[0].title)
        assertEquals("Economic Times", items[0].source)
        assertEquals("https://example.com/news/1", items[0].link)
        assertEquals("IT and banking stocks lead early gains", items[1].title)
        assertEquals("Mint", items[1].source)
    }

    @Test
    fun calculatesNextMorningTriggerSameDayWhenTimeInFuture() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 2)
            set(Calendar.HOUR_OF_DAY, 7)
            set(Calendar.MINUTE, 15)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val next = MorningBriefScheduler.nextTriggerMillis(9, 0, nowMillis = now)
        assertTrue(next > now)
        val nextCal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(2, nextCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, nextCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, nextCal.get(Calendar.MINUTE))
    }

    @Test
    fun calculatesNextMorningTriggerNextDayWhenTimePassed() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 2)
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val next = MorningBriefScheduler.nextTriggerMillis(9, 0, nowMillis = now)
        assertTrue(next > now)
        val nextCal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(3, nextCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, nextCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, nextCal.get(Calendar.MINUTE))
    }

    @Test
    fun creatorGoalDefaultsAreReasonableAndNonFake() {
        val goal = CreatorGoal()
        assertEquals(3, goal.targetVideosPerWeek)
        assertEquals(0, goal.videosDoneThisWeek)
        assertEquals("", goal.channelNiche)
    }
}
