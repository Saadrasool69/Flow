package io.github.aedev.flow.data.youtubeaccount

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

class YouTubeAccountDataSourceTest {
    @Test
    fun `subscriptions send bearer token and ignore malformed channel resources`() =
        runBlocking {
            val captured = AtomicReference<Request?>()
            val responseJson =
                """
                {
                  "items": [
                    {
                      "id": "subscription-1",
                      "snippet": {
                        "title": "Example Channel",
                        "resourceId": {"kind": "youtube#channel", "channelId": "UCexample123"},
                        "thumbnails": {"high": {"url": "https://example.com/channel.jpg"}}
                      }
                    },
                    {
                      "id": "malformed",
                      "snippet": {
                        "title": "No channel id",
                        "resourceId": {"kind": "youtube#video"}
                      }
                    }
                  ],
                  "nextPageToken": "next-page"
                }
                """.trimIndent()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        captured.set(chain.request())
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(responseJson.toResponseBody("application/json".toMediaType()))
                            .build()
                    }.build()

            val page = YouTubeAccountDataSource(client).getMySubscriptions("test-access-token")

            assertThat(page.items).containsExactly(
                YouTubeAccountSubscription(
                    channelId = "UCexample123",
                    title = "Example Channel",
                    description = "",
                    thumbnailUrl = "https://example.com/channel.jpg",
                    subscriptionId = "subscription-1",
                ),
            )
            assertThat(page.nextPageToken).isEqualTo("next-page")
            assertThat(captured.get()?.header("Authorization")).isEqualTo("Bearer test-access-token")
            assertThat(captured.get()?.url?.queryParameter("mine")).isEqualTo("true")
            assertThat(captured.get()?.url?.queryParameter("maxResults")).isEqualTo("50")
        }

    @Test
    fun `API errors surface server message without exposing authorization header`() =
        runBlocking {
            val captured = AtomicReference<Request?>()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        captured.set(chain.request())
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(403)
                            .message("Forbidden")
                            .body(
                                """{"error":{"message":"quota exceeded"}}"""
                                    .toResponseBody("application/json".toMediaType()),
                            ).build()
                    }.build()

            val failure =
                try {
                    YouTubeAccountDataSource(client).getMySubscriptions("private-token")
                    throw AssertionError("Expected API request to fail")
                } catch (error: IOException) {
                    error
                }

            assertThat(failure).hasMessageThat().isEqualTo("quota exceeded")
            assertThat(failure.message).doesNotContain("private-token")
            assertThat(captured.get()?.header("Authorization")).isEqualTo("Bearer private-token")
        }
}
