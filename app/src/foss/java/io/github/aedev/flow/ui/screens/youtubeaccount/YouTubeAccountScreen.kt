package io.github.aedev.flow.ui.screens.youtubeaccount

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar

/** Google account device-code sign-in is intentionally not included in the FOSS build. */
@Composable
fun YouTubeAccountScreen(onBackClick: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        FlowTopBar(title = "YouTube account", onBack = onBackClick)
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Google account connection is available in the GitHub build.", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Anonymous browsing and playback continue to work in this FOSS build.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
