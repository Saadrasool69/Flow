# Google / YouTube account integration

The account screen is available from the profile menu in the **GitHub flavor**. The FOSS flavor keeps a separate informational screen and does not include Google account linking.

## Sign-in and session storage

- Uses Google's OAuth 2.0 **TVs and Limited Input devices** device-code flow: Flow displays the user code and verification URL, then polls until approval, denial or expiry.
- Requires a matching TV / limited-input OAuth client. The Android OAuth client used by older Google Sign-In implementations is not interchangeable.
- Requests the supported YouTube `youtube` scope plus `openid`, `email` and `profile`.
- Stores only the refresh token, encrypted with AES-GCM using an Android Keystore key. The preference name and Keystore alias are profile-specific. Access tokens remain in memory.
- Disconnect attempts to revoke the refresh token and always removes the local credential.
- Signed-in InnerTube requests use an `Authorization: Bearer` header. The OAuth token is never copied into browser cookies.
- Anonymous playback remains available when the account is not connected or the OAuth credentials are not configured.

The TV client secret is required by Google's device-code polling request. Because this is a client-side device flow, the value is packaged into the GitHub APK and **must not be treated as a confidential server secret**. Do not commit it to source control or paste it into chat; configure it through the build environment.

## What is connected

After authorization, Flow reads the user's channel identity and all pages of the YouTube subscription list through YouTube Data API v3. It imports those channel IDs into the active Flow profile's existing subscription repository. Flow's existing subscription feed, channel filters, Shorts loading, cache, and player remain in place; this feature does not replace the playback engine.

The account data source also contains Data API methods for reading owned playlists and liked videos, managing subscriptions and playlist items, rating videos, and reading or posting top-level comments. Not every one of those operations has a corresponding screen control yet; the account screen currently exposes connection, channel/subscription information, and unsubscribe.

## API limitations

The official YouTube Data API v3 does not provide supported endpoints for a user's watch history, Watch Later contents, or personalized Home recommendations. It also does not provide YouTube's personalized Shorts recommendation feed. These must not be represented as implemented by this integration.

Flow can show uploads from the channels imported into its own Subscriptions feed and can use its existing subscribed-channel Shorts loader. That is different from reproducing YouTube's personalized Home or Shorts recommendation algorithms.

## Google Cloud setup

1. Enable **YouTube Data API v3** in the Google Cloud project.
2. Configure the OAuth consent screen and add the account used for testing to the test users while the app is in Testing.
3. Create a separate OAuth client with application type **TVs and Limited Input devices**.
4. Configure these build values:
   - Local `local.properties`: `youtube.tvClientId` and `youtube.tvClientSecret`
   - GitHub Actions secrets: `YOUTUBE_TV_CLIENT_ID` and `YOUTUBE_TV_CLIENT_SECRET`
5. Build and install the GitHub flavor. The FOSS flavor intentionally has no TV OAuth credentials.

A successful build verifies compilation only. Live sign-in still requires the correctly configured TV OAuth client, an enabled YouTube Data API, a permitted test account, and device-level testing.

## Verification commands

```bash
./gradlew spotlessCheck
./gradlew :app:testGithubDebugUnitTest :app:testFossDebugUnitTest :app:compileGithubDebugAndroidTestKotlin
./gradlew :app:lintGithubNightly
./gradlew :app:assembleGithubNightly :app:assembleFossRelease -Pflow.prBuild=true
```
