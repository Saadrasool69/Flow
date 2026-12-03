package io.github.aedev.flow.ui.screens.youtubeaccount

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.data.local.SubscriptionRepository
import io.github.aedev.flow.data.subscriptions.refreshSubscriptionsAtStartup
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountChannel
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountDataSource
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountPlaylist
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountSubscription
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountVideo
import io.github.aedev.flow.data.youtubeaccount.YouTubeGoogleAuthorization
import io.github.aedev.flow.data.youtubeaccount.YouTubeGoogleIdentity
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun YouTubeAccountScreen(onBackClick: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val api = remember { YouTubeAccountDataSource() }
    val authorization = remember(activity) { activity?.let(::YouTubeGoogleAuthorization) }
    var identity by remember { mutableStateOf<YouTubeGoogleIdentity?>(null) }
    var channel by remember { mutableStateOf<YouTubeAccountChannel?>(null) }
    var subscriptions by remember { mutableStateOf<List<YouTubeAccountSubscription>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<YouTubeAccountPlaylist>>(emptyList()) }
    var likedVideos by remember { mutableStateOf<List<YouTubeAccountVideo>>(emptyList()) }
    var subscriptionNextToken by remember { mutableStateOf<String?>(null) }
    var playlistNextToken by remember { mutableStateOf<String?>(null) }
    var likedVideosNextToken by remember { mutableStateOf<String?>(null) }
    var lastAccessToken by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Clear account-scoped data together so a failed account switch can never leave the
    // previous channel's subscriptions visible under a newly authorized access token.
    fun clearAccountData() {
        identity = null
        channel = null
        subscriptions = emptyList()
        playlists = emptyList()
        likedVideos = emptyList()
        subscriptionNextToken = null
        playlistNextToken = null
        likedVideosNextToken = null
    }

    fun loadAccountData(accessToken: String) {
        if (lastAccessToken != accessToken) {
            clearAccountData()
        }
        lastAccessToken = accessToken
        scope.launch {
            loading = true
            error = null
            try {
                identity =
                    try {
                        api.getGoogleIdentity(accessToken)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                channel = api.getMyChannel(accessToken)
                // Load every page so the local subscription feed receives the complete Google
                // subscription list, not just the first 50 channels.
                val allSubscriptions = mutableListOf<YouTubeAccountSubscription>()
                var nextSubscriptionPage: String? = null
                do {
                    val page = api.getMySubscriptions(accessToken, nextSubscriptionPage)
                    allSubscriptions += page.items
                    nextSubscriptionPage = page.nextPageToken
                } while (nextSubscriptionPage != null)
                subscriptions = allSubscriptions
                subscriptionNextToken = null

                // Flow Home and Subscriptions already consume this local repository.
                // Import Google subscriptions there, then refresh the existing upload cache.
                SubscriptionRepository.getInstance(context).subscribeAll(
                    allSubscriptions.map { subscription ->
                        ChannelSubscription(
                            channelId = subscription.channelId,
                            channelName = subscription.title,
                            channelThumbnail = subscription.thumbnailUrl.orEmpty(),
                        )
                    },
                )
                refreshSubscriptionsAtStartup(context)

                val playlistPage = api.getMyPlaylists(accessToken)
                playlists = playlistPage.items
                playlistNextToken = playlistPage.nextPageToken
                val likedPage = api.getMyLikedVideos(accessToken)
                likedVideos = likedPage.items
                likedVideosNextToken = likedPage.nextPageToken
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Unable to load YouTube account data"
            } finally {
                loading = false
            }
        }
    }

    fun handleAuthorizationResult(result: AuthorizationResult) {
        val token = result.accessToken
        if (token.isNullOrBlank()) {
            loading = false
            error = "Google did not return a YouTube access token. Please try again."
        } else {
            loadAccountData(token)
        }
    }

    val authorizationLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            loading = false
            val data: Intent? = result.data
            if (data == null) {
                error =
                    if (result.resultCode == Activity.RESULT_CANCELED) {
                        "Google authorization was cancelled or returned no response. Please try again."
                    } else {
                        "Google authorization returned no response (result " + result.resultCode + "). Please try again."
                    }
            } else {
                try {
                    // Parse the returned Intent even when RESULT_OK is absent; Google may
                    // include the actual OAuth failure here instead of a user cancellation.
                    val authResult =
                        authorization?.authorizationResultFromIntent(data)
                            ?: throw IllegalStateException("Google authorization is unavailable")
                    handleAuthorizationResult(authResult)
                } catch (failure: ApiException) {
                    val detail = failure.statusMessage?.takeIf { it.isNotBlank() }
                    error =
                        buildString {
                            append("Google authorization failed (code ${failure.statusCode})")
                            if (detail != null) append(": $detail")
                        }
                } catch (failure: Exception) {
                    error = failure.message ?: "Google authorization failed"
                }
            }
        }

    fun connectGoogleAccount() {
        val client = authorization
        if (client == null) {
            error = "Google Play services are unavailable on this device"
            return
        }
        loading = true
        error = null
        client
            .requestAuthorization()
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent == null) {
                        loading = false
                        error = "Google did not provide an account authorization request"
                    } else {
                        try {
                            authorizationLauncher.launch(
                                IntentSenderRequest.Builder(pendingIntent.intentSender).build(),
                            )
                        } catch (failure: Exception) {
                            loading = false
                            error = failure.message ?: "Unable to open Google sign-in"
                        }
                    }
                } else {
                    handleAuthorizationResult(result)
                }
            }.addOnFailureListener { failure ->
                loading = false
                error = failure.message ?: "Google authorization failed"
            }
    }

    // AuthorizationClient returns a cached/fresh access token without opening consent again
    // when this app already has the requested grant. This restores the account whenever the
    // screen is recreated; the short-lived access token itself remains memory-only.
    LaunchedEffect(authorization) {
        val client = authorization ?: return@LaunchedEffect
        loading = true
        client
            .requestAuthorization()
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    // No grant is currently available. Leave the explicit sign-in button visible.
                    loading = false
                } else {
                    handleAuthorizationResult(result)
                }
            }.addOnFailureListener { failure ->
                loading = false
                error = failure.message ?: "Unable to restore Google authorization"
            }
    }

    fun disconnectGoogleAccount() {
        val client = authorization
        if (client == null) {
            clearAccountData()
            lastAccessToken = ""
            return
        }
        loading = true
        client
            .revokeAccess()
            .addOnSuccessListener {
                clearAccountData()
                lastAccessToken = ""
                error = null
                loading = false
            }.addOnFailureListener { failure ->
                loading = false
                error = failure.message ?: "Unable to disconnect Google account"
            }
    }

    fun unsubscribeFromChannel(subscription: YouTubeAccountSubscription) {
        if (subscription.subscriptionId.isBlank()) {
            error = "YouTube did not return a subscription ID for this channel"
            return
        }
        scope.launch {
            loading = true
            error = null
            try {
                api.unsubscribe(lastAccessToken, subscription.subscriptionId)
                SubscriptionRepository.getInstance(context).unsubscribe(subscription.channelId)
                subscriptions = subscriptions.filterNot { it.subscriptionId == subscription.subscriptionId }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Unable to unsubscribe from this channel"
            } finally {
                loading = false
            }
        }
    }

    fun loadMoreSubscriptions() {
        val token = subscriptionNextToken ?: return
        scope.launch {
            loading = true
            try {
                val page = api.getMySubscriptions(lastAccessToken, token)
                subscriptions = subscriptions + page.items
                subscriptionNextToken = page.nextPageToken
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Unable to load more subscriptions"
            } finally {
                loading = false
            }
        }
    }

    fun loadMoreLikedVideos() {
        val token = likedVideosNextToken ?: return
        scope.launch {
            loading = true
            try {
                val page = api.getMyLikedVideos(lastAccessToken, token)
                likedVideos = likedVideos + page.items
                likedVideosNextToken = page.nextPageToken
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Unable to load more liked videos"
            } finally {
                loading = false
            }
        }
    }

    fun loadMorePlaylists() {
        val token = playlistNextToken ?: return
        scope.launch {
            loading = true
            try {
                val page = api.getMyPlaylists(lastAccessToken, token)
                playlists = playlists + page.items
                playlistNextToken = page.nextPageToken
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Unable to load more playlists"
            } finally {
                loading = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        FlowTopBar(title = "YouTube account", onBack = onBackClick)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                androidx.compose.foundation.layout.PaddingValues(
                    16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Connect your Google account to view your YouTube channel, subscriptions and playlists.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (lastAccessToken.isBlank()) {
                    Button(
                        onClick = ::connectGoogleAccount,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sign in with Google")
                    }
                } else {
                    OutlinedButton(
                        onClick = ::connectGoogleAccount,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Refresh account data")
                    }
                    OutlinedButton(
                        onClick = ::disconnectGoogleAccount,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Disconnect Google account")
                    }
                }
                if (loading) {
                    Spacer(Modifier.height(12.dp))
                    CircularProgressIndicator()
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            identity?.let { google ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                google.name.ifBlank { "Google account" },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(google.email, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            channel?.let { account ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(account.title, style = MaterialTheme.typography.titleLarge)
                            account.customUrl?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                            Text(
                                "Channel ID: ${account.channelId}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text("Subscribers: ${account.subscriberCount ?: "Hidden"}")
                            Text("Videos: ${account.videoCount ?: "Unknown"}")
                            if (account.description.isNotBlank()) {
                                Text(account.description, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                item { Text("Subscriptions", style = MaterialTheme.typography.titleMedium) }
                items(subscriptions, key = { it.channelId }) { subscription ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(subscription.title, style = MaterialTheme.typography.titleSmall)
                            Text(subscription.channelId, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = { unsubscribeFromChannel(subscription) },
                                enabled = !loading && subscription.subscriptionId.isNotBlank(),
                            ) {
                                Text("Unsubscribe")
                            }
                        }
                    }
                }
                if (subscriptionNextToken != null) {
                    item {
                        OutlinedButton(onClick = ::loadMoreSubscriptions, enabled = !loading) {
                            Text("Load more subscriptions")
                        }
                    }
                }
                item { Text("Liked videos", style = MaterialTheme.typography.titleMedium) }
                if (likedVideos.isEmpty()) {
                    item {
                        Text(
                            "No liked videos were returned for this account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(likedVideos, key = { it.videoId }) { video ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(video.title, style = MaterialTheme.typography.titleSmall)
                            Text(video.channelTitle, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (likedVideosNextToken != null) {
                    item {
                        OutlinedButton(onClick = ::loadMoreLikedVideos, enabled = !loading) {
                            Text("Load more liked videos")
                        }
                    }
                }
                item { Text("Your playlists", style = MaterialTheme.typography.titleMedium) }
                items(playlists, key = { it.playlistId }) { playlist ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(playlist.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${playlist.itemCount ?: 0} videos · " +
                                    "${playlist.privacyStatus ?: "unknown privacy"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                if (playlistNextToken != null) {
                    item {
                        OutlinedButton(onClick = ::loadMorePlaylists, enabled = !loading) {
                            Text("Load more playlists")
                        }
                    }
                }
            }
        }
    }
}
