package io.github.aedev.flow.ui.screens.youtubeaccount

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.data.local.SubscriptionRepository
import io.github.aedev.flow.data.subscriptions.refreshSubscriptionsAtStartup
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountChannel
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountDataSource
import io.github.aedev.flow.data.youtubeaccount.YouTubeAccountSubscription
import io.github.aedev.flow.data.youtubeaccount.YouTubeDeviceAuthorization
import io.github.aedev.flow.data.youtubeaccount.YouTubeGoogleIdentity
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun YouTubeAccountScreen(onBackClick: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { YouTubeAccountDataSource() }
    val deviceAuth = remember { YouTubeDeviceAuthorization(context) }
    var identity by remember { mutableStateOf<YouTubeGoogleIdentity?>(null) }
    var channel by remember { mutableStateOf<YouTubeAccountChannel?>(null) }
    var subscriptions by remember { mutableStateOf<List<YouTubeAccountSubscription>>(emptyList()) }
    var accessToken by remember { mutableStateOf("") }
    var deviceCode by remember { mutableStateOf<YouTubeDeviceAuthorization.DeviceCode?>(null) }
    var loading by remember { mutableStateOf(false) }
    var accountLoadJob by remember { mutableStateOf<Job?>(null) }
    var accountLoadGeneration by remember { mutableStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }

    fun clearAccountData() {
        accountLoadGeneration += 1
        accountLoadJob?.cancel()
        accountLoadJob = null
        YouTube.oauthAccessToken = null
        YouTube.useLoginForBrowse = false
        identity = null
        channel = null
        subscriptions = emptyList()
        accessToken = ""
        deviceCode = null
        loading = false
        error = null
    }

    fun loadAccountData(token: String) {
        if (accessToken != token) clearAccountData()
        accountLoadJob?.cancel()
        val generation = ++accountLoadGeneration
        accessToken = token
        accountLoadJob =
            scope.launch {
                loading = true
                error = null
                try {
                    if (!deviceAuth.hasStoredRefreshToken()) {
                        if (generation == accountLoadGeneration) clearAccountData()
                        return@launch
                    }
                    if (generation != accountLoadGeneration) return@launch
                    YouTube.oauthAccessToken = token
                    YouTube.useLoginForBrowse = true

                    val loadedIdentity =
                        try {
                            api.getGoogleIdentity(token)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    if (generation != accountLoadGeneration) return@launch
                    identity = loadedIdentity

                    val loadedChannel = api.getMyChannel(token)
                    if (generation != accountLoadGeneration) return@launch
                    channel = loadedChannel

                    val all = mutableListOf<YouTubeAccountSubscription>()
                    var pageToken: String? = null
                    do {
                        val page = api.getMySubscriptions(token, pageToken)
                        if (generation != accountLoadGeneration) return@launch
                        all += page.items
                        pageToken = page.nextPageToken
                    } while (pageToken != null)

                    val importedSubscriptions = all.distinctBy { it.channelId }
                    if (generation != accountLoadGeneration) return@launch
                    subscriptions = importedSubscriptions

                    // Import into Flow's existing subscription store so Home and Subscriptions keep
                    // their native feed, channel filters, playback and caching behavior.
                    SubscriptionRepository.getInstance(context).subscribeAll(
                        importedSubscriptions.map { item ->
                            ChannelSubscription(
                                channelId = item.channelId,
                                channelName = item.title,
                                channelThumbnail = item.thumbnailUrl.orEmpty(),
                            )
                        },
                    )
                    if (generation != accountLoadGeneration) return@launch
                    refreshSubscriptionsAtStartup(context)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (generation == accountLoadGeneration) {
                        error = failure.message ?: "Unable to load YouTube account data"
                    }
                } finally {
                    if (generation == accountLoadGeneration) {
                        loading = false
                        accountLoadJob = null
                    }
                }
            }
    }

    fun connectGoogleAccount() {
        if (!deviceAuth.isConfigured()) {
            error =
                "Google TV OAuth credentials are not configured in this build. Add YOUTUBE_TV_CLIENT_ID and YOUTUBE_TV_CLIENT_SECRET from a Google TVs and Limited Input devices OAuth client to the build environment."
            return
        }
        scope.launch {
            loading = true
            error = null
            try {
                val code = deviceAuth.requestDeviceCode()
                deviceCode = code
                val token = deviceAuth.awaitAuthorization(code)
                deviceCode = null
                loadAccountData(token.accessToken)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                deviceCode = null
                loading = false
                error = failure.message ?: "Google device sign-in failed"
            }
        }
    }

    fun disconnectGoogleAccount() {
        clearAccountData()
        loading = true
        scope.launch {
            try {
                deviceAuth.disconnect()
                clearAccountData()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Unable to disconnect Google account"
            } finally {
                loading = false
            }
        }
    }

    fun unsubscribeFromChannel(subscription: YouTubeAccountSubscription) {
        if (subscription.subscriptionId.isBlank()) return
        scope.launch {
            loading = true
            error = null
            try {
                api.unsubscribe(accessToken, subscription.subscriptionId)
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

    LaunchedEffect(deviceAuth) {
        if (!deviceAuth.isConfigured()) return@LaunchedEffect
        try {
            val token = deviceAuth.refreshAccessToken()
            if (token != null) {
                loadAccountData(token.accessToken)
            } else if (deviceCode == null) {
                clearAccountData()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (deviceCode == null) {
                error = failure.message ?: "Unable to restore the YouTube account session"
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        FlowTopBar(title = "YouTube account", onBack = onBackClick)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Connect your YouTube account using the NewTube-style device-code sign-in. Your account token stays encrypted on this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (accessToken.isBlank()) {
                    Button(onClick = ::connectGoogleAccount, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect YouTube account")
                    }
                } else {
                    OutlinedButton(onClick = ::connectGoogleAccount, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                        Text("Reconnect YouTube account")
                    }
                    OutlinedButton(onClick = ::disconnectGoogleAccount, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                        Text("Disconnect YouTube account")
                    }
                }
                deviceCode?.let { code ->
                    Spacer(Modifier.height(12.dp))
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Enter this code on the Google verification page", style = MaterialTheme.typography.titleSmall)
                            Text(
                                code.userCode,
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                code.verificationUrl,
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("YouTube sign-in code", code.userCode))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Copy code") }
                            Button(
                                onClick = {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code.verificationUrl)))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Open Google authorization page") }
                            Text(
                                "Waiting for approval… Keep Flow open after approving the code.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                if (loading) {
                    Spacer(Modifier.height(12.dp))
                    CircularProgressIndicator()
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
            identity?.let { google ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(google.name.ifBlank { "Google account" }, style = MaterialTheme.typography.titleMedium)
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
                            Text("Channel ID: ${account.channelId}", style = MaterialTheme.typography.bodySmall)
                            Text("Subscribers: ${account.subscriberCount ?: "Hidden"}")
                            Text("Videos: ${account.videoCount ?: "Unknown"}")
                        }
                    }
                }
                item { Text("Your YouTube subscriptions (${subscriptions.size})", style = MaterialTheme.typography.titleMedium) }
                items(subscriptions, key = { it.channelId }) { subscription ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(subscription.title, style = MaterialTheme.typography.titleSmall)
                            Text(subscription.channelId, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = { unsubscribeFromChannel(subscription) },
                                enabled = !loading && subscription.subscriptionId.isNotBlank(),
                            ) { Text("Unsubscribe") }
                        }
                    }
                }
            }
        }
    }
}
