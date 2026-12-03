# Google / YouTube account integration

The GitHub build includes a Google account screen reachable from the profile avatar menu: **YouTube account**.

## Implemented in the GitHub flavor

- Google authorization through Google Play services Identity AuthorizationClient.
- Requests the YouTube Data API `youtube.force-ssl` scope plus OpenID, email and profile scopes. This permits user-authorized account reads and write operations.
- Displays Google account name/email when the optional user-info scopes are granted.
- Reads the signed-in YouTube channel, subscriber/video counts, subscriptions, owned playlists and liked videos from YouTube Data API v3.
- Supports pagination for subscriptions, playlists and liked videos.
- Account data source includes user-authorized operations for liking/disliking/clearing a video's rating, subscribing/unsubscribing, adding/removing playlist items, and reading/posting top-level comments.
- Supports refreshing authorization and disconnecting (revoking this app's Google authorization).
- Keeps access tokens in memory only. It does not persist tokens, log tokens, or copy them into InnerTube cookies.
- Leaves anonymous browsing and the existing InnerTube playback engine unchanged.
- Keeps Google Play services code out of the FOSS flavor. The FOSS screen explains that Google account linking is only in the GitHub build.

The write methods are API/data-layer foundations; the existing video/player UI is not yet wired to expose every like, comment, subscribe or playlist action.

## NewTube / SmartTube sign-in comparison

NewTube's account sign-in is not the same as Android's Google Identity AuthorizationClient flow used by this initial account screen. NewTube delegates to SmartTube's YouTube TV-style device-code flow: request a user code, ask the user to approve it in a browser, poll for a token, then refresh that token and attach it as an authorization header to YouTube/InnerTube requests. It is a separate account-session layer, not a Google Sign-In button that automatically supplies InnerTube cookies.

Google's official TV/limited-input device flow only permits the `youtube` and `youtube.readonly` YouTube scopes; it does not permit `youtube.force-ssl`. The current GitHub account screen uses the Android app authorization flow with `youtube.force-ssl` for the Data API write methods. A future TV-style InnerTube session must therefore be implemented as a separate, explicitly configured flow (or the scopes and supported operations must be redesigned). Do not copy an access token into cookies or reuse the wrong OAuth client type.

## Important YouTube API limitations

The official YouTube Data API v3 does **not** provide a supported endpoint for retrieving a user's watch history or Watch Later contents. Its `playlistItems.list` documentation explicitly identifies those collections as inaccessible. The Data API also does not provide a supported personalized Home recommendations feed. These features cannot honestly be marked complete using this API.

To deliver signed-in Home recommendations and actual watch history, Flow would need a separate supported account-session integration compatible with InnerTube (including cookie/session lifecycle, consent, expiry and logout handling). A Google OAuth access token must not be copied into InnerTube cookies. That integration is not included in this branch yet.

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

The app does not need a client secret embedded in the APK. Do not commit client secrets, access tokens or refresh tokens. The YouTube API key is not required for authenticated account requests.

## Security and distribution notes

- `youtube.force-ssl` is a broader scope than read-only access. Google consent clearly requests account permissions; keep the scope limited to this GitHub build and only expose write actions after explicit user interaction.
- Google identity fields are optional and the YouTube channel request continues even if the user-info request fails.
- Google access tokens are short-lived. The screen asks AuthorizationClient for a token when the user connects or refreshes; the Google client can return a cached valid token or request consent when needed.
- Google Play services are required for this authorization flow. Devices without compatible Play services cannot use Google account linking, but anonymous Flow playback remains available.
- Google OAuth consent-screen verification and YouTube API quota/policy requirements may apply before public distribution.

## Build and verification

From the repository root, use the same checks configured by the Android CI workflow:

```bash
./gradlew spotlessCheck
./gradlew :app:testGithubDebugUnitTest :app:testFossDebugUnitTest :app:compileGithubDebugAndroidTestKotlin
./gradlew :app:lintGithubNightly
./gradlew :app:assembleGithubNightly :app:assembleFossRelease -Pflow.prBuild=true
```

The GitHub account feature must be verified in both GitHub and FOSS variants: Google Identity classes belong only to the GitHub source set, while the FOSS source set must continue compiling without Google Play services. A successful compile does not validate OAuth configuration; live sign-in, channel lookup, pagination and write operations still require a configured Google Cloud project and a test account.
