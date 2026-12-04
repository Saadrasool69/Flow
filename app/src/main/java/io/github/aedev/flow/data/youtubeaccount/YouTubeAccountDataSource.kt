package io.github.aedev.flow.data.youtubeaccount

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * YouTube Data API v3 account access.
 *
 * Kept separate from Flow's InnerTube playback path. An OAuth access token is never treated as
 * an InnerTube cookie and is never persisted or logged here.
 */
class YouTubeAccountDataSource(
    private val httpClient: OkHttpClient = defaultClient,
) {
    suspend fun getGoogleIdentity(accessToken: String): YouTubeGoogleIdentity =
        withContext(Dispatchers.IO) {
            val json =
                getJson("https://www.googleapis.com/oauth2/v3/userinfo", accessToken, emptyMap())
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
                    mapOf(
                        "part" to "snippet,contentDetails,statistics",
                        "mine" to "true",
                        "maxResults" to "1",
                    ),
                ).optJSONArray("items")?.optJSONObject(0)
                    ?: throw IOException("No YouTube channel is associated with this Google account")

            val snippet = item.optJSONObject("snippet") ?: JSONObject()
            val thumbnails = snippet.optJSONObject("thumbnails") ?: JSONObject()
            val thumbnail =
                listOf("high", "medium", "default")
                    .firstNotNullOfOrNull {
                        thumbnails
                            .optJSONObject(it)
                            ?.optString("url")
                            ?.takeIf(String::isNotBlank)
                    }
            val related = item.optJSONObject("contentDetails")?.optJSONObject("relatedPlaylists")

            YouTubeAccountChannel(
                channelId = item.optString("id"),
                title = snippet.optString("title"),
                description = snippet.optString("description"),
                customUrl = snippet.optString("customUrl").takeIf(String::isNotBlank),
                thumbnailUrl = thumbnail,
                subscriberCount =
                    item.optJSONObject("statistics")?.optString("subscriberCount")?.toLongOrNull(),
                videoCount =
                    item.optJSONObject("statistics")?.optString("videoCount")?.toLongOrNull(),
                uploadsPlaylistId = related?.optString("uploads")?.takeIf(String::isNotBlank),
                likesPlaylistId = related?.optString("likes")?.takeIf(String::isNotBlank),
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
            val values =
                buildList {
                    if (items != null) {
                        for (index in 0 until items.length()) {
                            val item = items.optJSONObject(index) ?: continue
                            val snippet = item.optJSONObject("snippet") ?: continue
                            val resource = snippet.optJSONObject("resourceId") ?: JSONObject()
                            val channelId = resource.optString("channelId").takeIf(String::isNotBlank) ?: continue
                            val thumbnails = snippet.optJSONObject("thumbnails") ?: JSONObject()
                            val image =
                                listOf("high", "medium", "default")
                                    .firstNotNullOfOrNull {
                                        thumbnails.optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank)
                                    }
                            add(
                                YouTubeAccountSubscription(
                                    channelId = channelId,
                                    title = snippet.optString("title").ifBlank { channelId },
                                    description = snippet.optString("description"),
                                    thumbnailUrl = image,
                                    subscriptionId = item.optString("id"),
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
            val params =
                mutableMapOf(
                    "part" to "snippet,contentDetails,status",
                    "mine" to "true",
                    "maxResults" to "50",
                )
            pageToken?.let { params["pageToken"] = it }
            val json = getJson("playlists", accessToken, params)
            val items = json.optJSONArray("items")
            val values =
                buildList {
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

    /** Returns videos the authenticated user has liked. */
    suspend fun getMyLikedVideos(
        accessToken: String,
        pageToken: String? = null,
    ): YouTubeAccountPage<YouTubeAccountVideo> =
        withContext(Dispatchers.IO) {
            val params =
                mutableMapOf(
                    "part" to "snippet,contentDetails,statistics",
                    "myRating" to "like",
                    "maxResults" to "50",
                )
            pageToken?.let { params["pageToken"] = it }
            val json = getJson("videos", accessToken, params)
            val items = json.optJSONArray("items")
            val videos =
                buildList {
                    if (items != null) {
                        for (index in 0 until items.length()) {
                            val item = items.optJSONObject(index) ?: continue
                            val snippet = item.optJSONObject("snippet") ?: JSONObject()
                            val thumbnails = snippet.optJSONObject("thumbnails") ?: JSONObject()
                            val thumbnail =
                                listOf("maxres", "high", "medium", "default")
                                    .firstNotNullOfOrNull { thumbnails.optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank) }
                            add(
                                YouTubeAccountVideo(
                                    videoId = item.optString("id"),
                                    title = snippet.optString("title"),
                                    channelTitle = snippet.optString("channelTitle"),
                                    thumbnailUrl = thumbnail,
                                    publishedAt = snippet.optString("publishedAt"),
                                    description = snippet.optString("description"),
                                ),
                            )
                        }
                    }
                }
            YouTubeAccountPage(videos, json.optString("nextPageToken").takeIf(String::isNotBlank))
        }

    /** Fetch top-level comments for a video. */
    suspend fun getVideoComments(
        accessToken: String,
        videoId: String,
        pageToken: String? = null,
    ): YouTubeAccountPage<YouTubeAccountComment> =
        withContext(Dispatchers.IO) {
            require(videoId.isNotBlank()) { "Video ID is required" }
            val params =
                mutableMapOf(
                    "part" to "snippet",
                    "videoId" to videoId,
                    "maxResults" to "100",
                    "order" to "relevance",
                    "textFormat" to "plainText",
                )
            pageToken?.let { params["pageToken"] = it }
            val json = getJson("commentThreads", accessToken, params)
            val items = json.optJSONArray("items")
            val comments =
                buildList {
                    if (items != null) {
                        for (index in 0 until items.length()) {
                            val item = items.optJSONObject(index) ?: continue
                            val top =
                                item.optJSONObject("snippet")?.optJSONObject("topLevelComment") ?: continue
                            val snippet = top.optJSONObject("snippet") ?: JSONObject()
                            add(
                                YouTubeAccountComment(
                                    commentId = top.optString("id"),
                                    author = snippet.optString("authorDisplayName"),
                                    authorChannelId =
                                        snippet
                                            .optJSONObject("authorChannelId")
                                            ?.optString("value")
                                            .orEmpty(),
                                    text = snippet.optString("textDisplay"),
                                    likeCount = snippet.optInt("likeCount"),
                                    publishedAt = snippet.optString("publishedAt"),
                                ),
                            )
                        }
                    }
                }
            YouTubeAccountPage(comments, json.optString("nextPageToken").takeIf(String::isNotBlank))
        }

    /**
     * Posts a top-level comment. The API may reject comments when comments are disabled or restricted.
     */
    suspend fun postVideoComment(
        accessToken: String,
        videoId: String,
        text: String,
    ) = withContext(Dispatchers.IO) {
        require(videoId.isNotBlank()) { "Video ID is required" }
        require(text.isNotBlank()) { "Comment cannot be empty" }
        val body =
            JSONObject()
                .put(
                    "snippet",
                    JSONObject()
                        .put("videoId", videoId)
                        .put(
                            "topLevelComment",
                            JSONObject().put("snippet", JSONObject().put("textOriginal", text)),
                        ),
                )
        postJson("commentThreads", accessToken, mapOf("part" to "snippet"), body)
    }

    /** Like, dislike, or clear the rating on a video. */
    suspend fun rateVideo(
        accessToken: String,
        videoId: String,
        rating: VideoRating,
    ) = withContext(Dispatchers.IO) {
        require(videoId.isNotBlank()) { "Video ID is required" }
        postJson(
            "videos/rate",
            accessToken,
            mapOf("id" to videoId, "rating" to rating.apiValue),
            JSONObject(),
        )
    }

    /** Subscribe to a channel. Returns the created subscription resource ID. */
    suspend fun subscribeToChannel(
        accessToken: String,
        channelId: String,
    ): String =
        withContext(Dispatchers.IO) {
            require(channelId.isNotBlank()) { "Channel ID is required" }
            val body =
                JSONObject().put(
                    "snippet",
                    JSONObject().put(
                        "resourceId",
                        JSONObject().put("kind", "youtube#channel").put("channelId", channelId),
                    ),
                )
            postJson("subscriptions", accessToken, mapOf("part" to "snippet"), body).optString("id")
        }

    /** Remove a subscription using the subscription resource ID returned by subscriptions.list. */
    suspend fun unsubscribe(
        accessToken: String,
        subscriptionId: String,
    ) = withContext(Dispatchers.IO) {
        require(subscriptionId.isNotBlank()) { "Subscription ID is required" }
        deleteJson("subscriptions", accessToken, mapOf("id" to subscriptionId))
    }

    /** Add a video to one of the user's editable playlists. */
    suspend fun addVideoToPlaylist(
        accessToken: String,
        playlistId: String,
        videoId: String,
    ) = withContext(Dispatchers.IO) {
        require(playlistId.isNotBlank() && videoId.isNotBlank()) {
            "Playlist and video IDs are required"
        }
        val body =
            JSONObject().put(
                "snippet",
                JSONObject()
                    .put("playlistId", playlistId)
                    .put(
                        "resourceId",
                        JSONObject().put("kind", "youtube#video").put("videoId", videoId),
                    ),
            )
        postJson("playlistItems", accessToken, mapOf("part" to "snippet"), body)
    }

    /** Remove a video from a playlist using its playlist-item resource ID. */
    suspend fun removeVideoFromPlaylist(
        accessToken: String,
        playlistItemId: String,
    ) = withContext(Dispatchers.IO) {
        require(playlistItemId.isNotBlank()) { "Playlist item ID is required" }
        deleteJson("playlistItems", accessToken, mapOf("id" to playlistItemId))
    }

    private fun getJson(
        endpoint: String,
        accessToken: String,
        parameters: Map<String, String>,
    ): JSONObject = executeJson("GET", endpoint, accessToken, parameters, null)

    private fun postJson(
        endpoint: String,
        accessToken: String,
        parameters: Map<String, String>,
        body: JSONObject,
    ): JSONObject = executeJson("POST", endpoint, accessToken, parameters, body)

    private fun deleteJson(
        endpoint: String,
        accessToken: String,
        parameters: Map<String, String>,
    ): JSONObject = executeJson("DELETE", endpoint, accessToken, parameters, null)

    private fun executeJson(
        method: String,
        endpoint: String,
        accessToken: String,
        parameters: Map<String, String>,
        body: JSONObject?,
    ): JSONObject {
        require(accessToken.isNotBlank()) { "Google authorization is required" }
        val query =
            parameters.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
        val url =
            (if (endpoint.startsWith("https://")) endpoint else "$API_BASE/$endpoint") +
                if (query.isEmpty()) "" else "?$query"
        val requestBody =
            when {
                method == "GET" || method == "DELETE" -> null
                body != null -> body.toString().toRequestBody(JSON_MEDIA_TYPE)
                else -> "{}".toRequestBody(JSON_MEDIA_TYPE)
            }
        val request =
            Request
                .Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json")
                .method(method, requestBody)
                .build()
        httpClient.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message =
                    runCatching {
                        JSONObject(responseText).optJSONObject("error")?.optString("message")
                    }.getOrNull()
                        ?.takeIf(String::isNotBlank)
                        ?: "YouTube API request failed (${response.code})"
                throw IOException(message)
            }
            return if (responseText.isBlank()) JSONObject() else JSONObject(responseText)
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        private const val API_BASE = "https://www.googleapis.com/youtube/v3"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val defaultClient =
            OkHttpClient
                .Builder()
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
    val uploadsPlaylistId: String? = null,
    val likesPlaylistId: String? = null,
)

data class YouTubeAccountSubscription(
    val channelId: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val subscriptionId: String = "",
)

data class YouTubeAccountPlaylist(
    val playlistId: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val itemCount: Int?,
    val privacyStatus: String?,
)

data class YouTubeAccountVideo(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String?,
    val publishedAt: String,
    val description: String,
)

data class YouTubeAccountComment(
    val commentId: String,
    val author: String,
    val authorChannelId: String,
    val text: String,
    val likeCount: Int,
    val publishedAt: String,
)

enum class VideoRating(
    val apiValue: String,
) {
    LIKE("like"),
    DISLIKE("dislike"),
    NONE("none"),
}

data class YouTubeAccountPage<T>(
    val items: List<T>,
    val nextPageToken: String?,
)
