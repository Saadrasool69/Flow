# Google / YouTube account integration

This branch adds the first account-data integration layer without changing Flow's InnerTube playback engine.

## Design

- Anonymous browsing and playback continue to use the existing InnerTube implementation.
- Google authorization is isolated in `data/youtubeaccount/YouTubeGoogleAuthorization.kt`.
- Private account data is read through YouTube Data API v3 using the narrow `youtube.readonly` OAuth scope.
- `YouTubeAccountDataSource` provides the signed-in channel profile, subscriptions, and owned playlists. List methods return the API's next-page token so callers can paginate.
- The access token is passed to the data source by the caller and is not persisted, logged, or added to InnerTube cookies.

## Host Activity authorization flow

The Activity should call `requestAuthorization()`. If the returned `AuthorizationResult.hasResolution()` is true, launch its `pendingIntent` using an Activity Result launcher for `IntentSenderRequest`. On a successful result, pass the returned Intent to `authorizationResultFromIntent()` and use its `accessToken` for API calls. If there is no resolution, the access token is already available. Handle cancellation, missing Play services, and authorization denial without disabling anonymous playback.

When disconnecting, call `revokeAccess()` and clear any in-memory account state and cached private account data.

## Google Cloud setup required before live testing

1. Create/select a Google Cloud project and enable **YouTube Data API v3**.
2. Configure the OAuth consent screen and add test users while the app is in testing.
3. Create an **Android OAuth client** with package name `io.github.aedev.flow` and the SHA-1 signing-certificate fingerprint for the exact build you install. The debug build uses a different signing key from release.
4. Add the Google Play services auth dependency to the GitHub flavor. The FOSS flavor intentionally does not depend on Play services.
5. Verify the OAuth consent screen and YouTube API quota in Google Cloud before public distribution. YouTube API verification and policy requirements may apply.

No Google password, client secret, or API token should be committed to the repository. This integration only requests read-only YouTube access; it does not upload, modify, or delete account data.
