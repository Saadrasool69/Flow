package io.github.aedev.flow.data.youtubeaccount

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Read-only YouTube Data API v3 access. Never used by the InnerTube playback path. */
class YouTubeAccountDataSource(
    private val httpClient: OkHttpClient = defaultClient,
) {
    suspend fun getGoogleIdentity(accessToken: String): YouTubeGoogleIdentity =
        withContext(Dispatchers.IO) {
            val json = getJson("https://www.googleapis.com/oauth2/v3/userinfo", accessToken, emptyMap())
            YouTubeGoogleIdentity(
                subject = json.optString("sub"),
                name = json.optString("name"),
                email = json.optString("email"),
                pictureUrl = json.optString("picture").takeIf(String::isNotBlank),
            )
        }

    suspend fun getMyChannel(accessToken: String): YouTubeAccountChannel =
        withContext(Dispatchers.IO) {
            val item =
                getJson(
                    "channels",
                    accessToken,
                    mapOf("part" to "snippet,contentDetails,statistics", "mine" to "true", "maxResults" to "1"),
                ).optJSONArray("items")?.optJSONObject(0)
                    ?: throw IOException("No YouTube channel is associated with this Google account")

            val snippet = item.optJSONObject("snippet") ?: JSONObject()
            val thumbnails = snippet.optJSONObject("thumbnails") ?: JSONObject()
            val thumbnail =
                listOf("high", "medium", "default")
                    .firstNotNullOfOrNull { thumbnails.optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank) }

            YouTubeAccountChannel(
                channelId = item.optString("id"),
                title = snippet.optString("title"),
                description = snippet.optString("description"),
                customUrl = snippet.optString("customUrl").takeIf(String::isNotBlank),
                thumbnailUrl = thumbnail,
                subscriberCount = item.optJSONObject("statistics")?.optString("subscriberCount")?.toLongOrNull(),
                videoCount = item.optJSONObject("statistics")?.optString("videoCount")?.toLongOrNull(),
            )
        }

    suspend fun getMySubscriptions(
        accessToken: String,
        pageToken: String? = null,
    ): YouTubeAccountPage<YouTubeAccountSubscription> =
        withContext(Dispatchers.IO) {
            val params = mutableMapOf("part" to "snippet", "mine" to "true", "maxResults" to "50")
            pageToken?.let { params["pageToken"] = it }
            val json = getJson("subscriptions", accessToken, params)
            val items = json.optJSONArray("items")
            val values = buildList {
                if (items != null) {
                    for (index in 0 until items.length()) {
                        val item = items.optJSONObject(index) ?: continue
                        val snippet = item.optJSONObject("snippet") ?: continue
                        val resource = snippet.optJSONObject("resourceId") ?: JSONObject()
                        val thumbnails = snippet.optJSONObject("thumbnails") ?: JSONObject()
                        val image =
                            listOf("high", "medium", "default")
                                .firstNotNullOfOrNull { thumbnails.optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank) }
                        add(
                            YouTubeAccountSubscription(
                                channelId = resource.optString("channelId"),
                                title = snippet.optString("title"),
                                description = snippet.optString("description"),
                                thumbnailUrl = image,
                            ),
                        )
                    }
                }
            }
            YouTubeAccountPage(values, json.optString("nextPageToken").takeIf(String::isNotBlank))
        }

    suspend fun getMyPlaylists(
        accessToken: String,
        pageToken: String? = null,
    ): YouTubeAccountPage<YouTubeAccountPlaylist> =
        withContext(Dispatchers.IO) {
            val params = mutableMapOf("part" to "snippet,contentDetails,status", "mine" to "true", "maxResults" to "50")
            pageToken?.let { params["pageToken"] = it }
            val json = getJson("playlists", accessToken, params)
            val items = json.optJSONArray("items")
            val values = buildList {
                if (items != null) {
                    for (index in 0 until items.length()) {
                        val item = items.optJSONObject(index) ?: continue
                        val snippet = item.optJSONObject("snippet") ?: JSONObject()
                        val thumbnails = snippet.optJSONObject("thumbnails") ?: JSONObject()
                        val image =
                            listOf("high", "medium", "default")
                                .firstNotNullOfOrNull { thumbnails.optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank) }
                        add(
                            YouTubeAccountPlaylist(
                                playlistId = item.optString("id"),
                                title = snippet.optString("title"),
                                description = snippet.optString("description"),
                                thumbnailUrl = image,
                                itemCount = item.optJSONObject("contentDetails")?.optInt("itemCount"),
                                privacyStatus = item.optJSONObject("status")?.optString("privacyStatus"),
                            ),
                        )
                    }
                }
            }
            YouTubeAccountPage(values, json.optString("nextPageToken").takeIf(String::isNotBlank))
        }

    private fun getJson(
        endpoint: String,
        accessToken: String,
        parameters: Map<String, String>,
    ): JSONObject {
        require(accessToken.isNotBlank()) { "Google authorization is required" }
        val query =
            parameters.entries.joinToString("&") { (key, value) ->
                "${encode(key)}=${encode(value)}"
            }
        val request =
            Request.Builder()
                .url(
                    (if (endpoint.startsWith("https://")) endpoint else "$API_BASE/$endpoint") +
                        if (query.isEmpty()) "" else "?$query",
                )
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json")
                .get()
                .build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message =
                    runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
                        .getOrNull()
                        ?.takeIf(String::isNotBlank)
                        ?: "YouTube API request failed (${response.code})"
                throw IOException(message)
            }
            return JSONObject(body)
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        private const val API_BASE = "https://www.googleapis.com/youtube/v3"
        private val defaultClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build()
    }
}

data class YouTubeGoogleIdentity(
    val subject: String,
    val name: String,
    val email: String,
    val pictureUrl: String?,
)

data class YouTubeAccountChannel(
    val channelId: String,
    val title: String,
    val description: String,
    val customUrl: String?,
    val thumbnailUrl: String?,
    val subscriberCount: Long?,
    val videoCount: Long?,
)

data class YouTubeAccountSubscription(
    val channelId: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
)

data class YouTubeAccountPlaylist(
    val playlistId: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val itemCount: Int?,
    val privacyStatus: String?,
)

data class YouTubeAccountPage<T>(
    val items: List<T>,
    val nextPageToken: String?,
)
