package com.example.data.remote

import android.util.Log
import com.example.data.model.MarketHeadline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

class MarketNewsFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetchLiveMarketHeadlines(limit: Int = 8): Result<List<MarketHeadline>> =
        withContext(Dispatchers.IO) {
            var lastError: Throwable? = null
            for (url in FEED_URLS) {
                val attempt = runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "NIVA-Companion/1.0")
                        .get()
                        .build()
                    client.newCall(req).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException("Market feed HTTP ${response.code}")
                        }
                        val xml = response.body?.string().orEmpty()
                        val items = parseRssXml(xml, limit)
                        if (items.isEmpty()) {
                            throw IllegalStateException("No market headlines found in feed")
                        }
                        items
                    }
                }
                if (attempt.isSuccess) {
                    return@withContext attempt
                } else {
                    lastError = attempt.exceptionOrNull()
                    Log.w(TAG, "Feed failed ($url): ${lastError?.localizedMessage}")
                }
            }
            Result.failure(
                lastError ?: IllegalStateException("लाइव मार्केट समाचार लोड नहीं हो सके। इंटरनेट कनेक्शन जांचें।")
            )
        }

    companion object {
        private const val TAG = "MarketNewsFetcher"
        private val FEED_URLS = listOf(
            "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=hi&gl=IN&ceid=IN:hi",
            "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=en-IN&gl=IN&ceid=IN:en"
        )

        fun parseRssXml(xml: String, limit: Int = 8): List<MarketHeadline> {
            if (xml.isBlank()) return emptyList()
            val results = mutableListOf<MarketHeadline>()
            val factory = DocumentBuilderFactory.newInstance().apply {
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(InputSource(StringReader(xml)))
            val items = doc.getElementsByTagName("item")

            for (i in 0 until items.length) {
                if (results.size >= limit) break
                val itemEl = items.item(i) as? Element ?: continue
                val rawTitle = firstChildText(itemEl, "title")
                val cleanTitle = cleanHeadlineTitle(rawTitle)
                if (cleanTitle.isBlank()) continue

                val source = firstChildText(itemEl, "source")
                    .ifEmpty { extractSourceFromTitle(rawTitle) }
                    .ifEmpty { "Market News" }
                val pubDate = firstChildText(itemEl, "pubDate")
                val link = firstChildText(itemEl, "link")

                results.add(
                    MarketHeadline(
                        title = cleanTitle,
                        source = source,
                        publishedAt = pubDate,
                        link = link
                    )
                )
            }
            return results
        }

        private fun firstChildText(parent: Element, tag: String): String {
            val list = parent.getElementsByTagName(tag)
            if (list.length == 0) return ""
            return list.item(0)?.textContent?.trim().orEmpty()
        }

        private fun cleanHeadlineTitle(raw: String): String {
            val idx = raw.lastIndexOf(" - ")
            return if (idx > 12) raw.substring(0, idx).trim() else raw.trim()
        }

        private fun extractSourceFromTitle(raw: String): String {
            val idx = raw.lastIndexOf(" - ")
            return if (idx in 1 until raw.length - 3) raw.substring(idx + 3).trim() else ""
        }
    }
}
