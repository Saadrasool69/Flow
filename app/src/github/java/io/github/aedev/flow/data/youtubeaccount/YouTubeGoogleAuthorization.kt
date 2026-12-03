package io.github.aedev.flow.data.youtubeaccount

import android.app.Activity
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task

/**
 * Google authorization for YouTube account operations.
 *
 * This is deliberately separate from InnerTube: public/anonymous playback must not depend on
 * Google Play services or an authenticated YouTube session.
 *
 * The host Activity owns the PendingIntent result flow:
 * 1. call requestAuthorization()
 * 2. if hasResolution(), launch result.pendingIntent
 * 3. pass the returned Intent to authorizationResultFromIntent()
 */
class YouTubeGoogleAuthorization(activity: Activity) {
    private val client = Identity.getAuthorizationClient(activity)

    fun requestAuthorization(): Task<AuthorizationResult> {
        val request =
            AuthorizationRequest
                .builder()
                .setRequestedScopes(
                    listOf(
                        Scope(YOUTUBE_FULL_ACCESS_SCOPE),
                        Scope("openid"),
                        Scope("email"),
                        Scope("profile"),
                    ),
                )
                .build()
        return client.authorize(request)
    }

    fun authorizationResultFromIntent(data: Intent): AuthorizationResult =
        client.getAuthorizationResultFromIntent(data)

    /** Revoke this app's Google authorization when the user disconnects their account. */
    fun revokeAccess() =
        client.revokeAccess(
            RevokeAccessRequest
                .builder()
                .setScopes(
                    listOf(
                        Scope(YOUTUBE_FULL_ACCESS_SCOPE),
                        Scope("openid"),
                        Scope("email"),
                        Scope("profile"),
                    ),
                ).build(),
        )

    companion object {
        /**
         * Needed for account reads and user-authorized actions such as rating videos,
         * subscribing to channels, and managing playlist items/comments.
         */
        const val YOUTUBE_FULL_ACCESS_SCOPE = "https://www.googleapis.com/auth/youtube.force-ssl"
    }
}
