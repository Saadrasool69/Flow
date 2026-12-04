package io.github.aedev.flow.data.local

import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Before
import org.junit.Test

class SubscriptionRepositoryTest {
    private lateinit var repository: SubscriptionRepository

    @Before
    fun setup() {
        repository = SubscriptionRepository.getInstance(mockk(relaxed = true))
    }

    @After
    fun teardown() {
        unmockkAll()
    }

    @Test
    fun `serialize and deserialize channel subscription correctly`() {
        val subscription =
            ChannelSubscription(
                channelId = "UC123",
                channelName = "Test Channel",
                channelThumbnail = "thumb_url",
                subscribedAt = 123456789L,
                lastVideoId = "vid99",
                lastCheckTime = 987654321L,
            )

        // Access private methods via reflection
        val serializeMethod = SubscriptionRepository::class.java.getDeclaredMethod("serializeChannel", ChannelSubscription::class.java)
        serializeMethod.isAccessible = true
        val serialized = serializeMethod.invoke(repository, subscription) as String

        assertThat(serialized).contains("UC123")
        assertThat(serialized).contains("Test Channel")
        assertThat(serialized).contains("vid99")

        val deserializeMethod = SubscriptionRepository::class.java.getDeclaredMethod("deserializeChannel", String::class.java)
        deserializeMethod.isAccessible = true
        val deserialized = deserializeMethod.invoke(repository, serialized) as ChannelSubscription?

        assertThat(deserialized).isNotNull()
        assertThat(deserialized?.channelId).isEqualTo(subscription.channelId)
        assertThat(deserialized?.channelName).isEqualTo(subscription.channelName)
        assertThat(deserialized?.lastVideoId).isEqualTo(subscription.lastVideoId)
        assertThat(deserialized?.lastCheckTime).isEqualTo(subscription.lastCheckTime)
    }

    @Test
    fun `deserializeChannel handles corrupted data gracefully`() {
        val deserializeMethod = SubscriptionRepository::class.java.getDeclaredMethod("deserializeChannel", String::class.java)
        deserializeMethod.isAccessible = true
        val result = deserializeMethod.invoke(repository, "corrupted|data|only") as ChannelSubscription?
        assertThat(result).isNull()
    }

    @Test
    fun `refreshing imported channel metadata preserves local subscription state`() {
        val existing =
            ChannelSubscription(
                channelId = "UC123",
                channelName = "Old channel name",
                channelThumbnail = "https://example.com/old.jpg",
                subscribedAt = 1234L,
                lastVideoId = "last-video",
                lastCheckTime = 5678L,
                isNotificationEnabled = true,
                isMusic = true,
                lastFeedFetchAt = 9012L,
            )
        val imported =
            ChannelSubscription(
                channelId = "UC123",
                channelName = "Updated channel name",
                channelThumbnail = "https://example.com/new.jpg",
                subscribedAt = 9999L,
                lastVideoId = null,
                lastCheckTime = 0L,
                isNotificationEnabled = false,
                isMusic = false,
                lastFeedFetchAt = 0L,
            )

        val refreshed = imported.preserveExistingLocalState(existing)

        assertThat(refreshed.channelName).isEqualTo("Updated channel name")
        assertThat(refreshed.channelThumbnail).isEqualTo("https://example.com/new.jpg")
        assertThat(refreshed.subscribedAt).isEqualTo(existing.subscribedAt)
        assertThat(refreshed.lastVideoId).isEqualTo(existing.lastVideoId)
        assertThat(refreshed.lastCheckTime).isEqualTo(existing.lastCheckTime)
        assertThat(refreshed.isNotificationEnabled).isTrue()
        assertThat(refreshed.isMusic).isTrue()
        assertThat(refreshed.lastFeedFetchAt).isEqualTo(existing.lastFeedFetchAt)

        val withoutThumbnail =
            imported.copy(channelThumbnail = "").preserveExistingLocalState(existing)
        assertThat(withoutThumbnail.channelThumbnail).isEqualTo(existing.channelThumbnail)
    }
}
