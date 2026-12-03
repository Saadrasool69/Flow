# Google / YouTube account integration

The GitHub build now includes a Google account screen reachable from the profile avatar menu: **YouTube account**.

## Included behavior

- Google account authorization through Google Play services Identity AuthorizationClient.
- Requests the YouTube read-only scope plus OpenID, email and profile scopes.
- Displays Google account name/email when the optional user-info scopes are granted.
- Reads the signed-in YouTube channel, subscriber/video counts, subscriptions and owned playlists from YouTube Data API v3.
- Supports loading additional subscription and playlist pages.
- Supports refreshing authorization and disconnecting (revoking this app's Google authorization).
- Keeps access tokens in memory only. It does not persist tokens, log tokens, or copy them into InnerTube cookies.
- Leaves anonymous browsing and the existing InnerTube playback engine unchanged.
- Keeps Google Play services code out of the FOSS flavor. The FOSS screen explains that Google account linking is only in the GitHub build.

## Google Cloud configuration required before live sign-in

1. Create/select a Google Cloud project.
2. Enable **YouTube Data API v3**.
3. Configure the OAuth consent screen. Add the Google accounts you will test with while the app is in Testing.
4. Create an **Android OAuth client** for each build application ID and signing-certificate SHA-1 that you intend to test. Flow uses:
   - GitHub debug: `io.github.aedev.flow.debug`
   - GitHub nightly PR build: `io.github.aedev.flow.nightly.pr`
   - GitHub nightly build: `io.github.aedev.flow.nightly`
   - GitHub release: `io.github.aedev.flow`
5. Run `./gradlew :app:signingReport` and copy the SHA-1 for the exact variant you install into its matching Android OAuth client. Debug/nightly debug keys and the release signing key have different fingerprints.
6. Install the matching GitHub flavor build and test with an account added to the OAuth consent screen's test users.

The app does not need a client secret embedded in the APK. Do not commit client secrets, access tokens or refresh tokens. The YouTube API key is not required for these authenticated `mine=true` requests.

## API and policy notes

- `youtube.readonly` is the only YouTube Data API scope requested; no write scope is requested.
- Google identity fields are optional and the YouTube channel request continues even if the user-info request fails.
- Google access tokens are short-lived. The screen asks AuthorizationClient for a token when the user connects or refreshes; the Google client can return a cached valid token or request consent when needed.
- Google Play services are required for this authorization flow. Devices without compatible Play services cannot use Google account linking, but anonymous Flow playback remains available.
- Google OAuth consent-screen verification and YouTube API quota/policy requirements may apply before public distribution.
