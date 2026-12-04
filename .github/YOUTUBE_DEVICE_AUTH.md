# Google device-code sign-in (NewTube-style)

The GitHub build uses Google's OAuth 2.0 **TVs and Limited Input devices** flow. The existing Android OAuth client is not compatible with this flow; create a separate TV client in the same Google Cloud project.

## Google Cloud setup

1. Open Google Cloud Console and select the project with YouTube Data API v3 enabled.
2. Open Google Auth Platform → Clients → Create client.
3. Choose **TVs and Limited Input devices**.
4. Create the client and copy its Client ID and Client Secret.
5. Ensure the OAuth consent screen is configured for the intended test users. While the app is in Testing, add the Google account used for sign-in as a test user.

The app requests the YouTube scope plus OpenID identity scopes. Google limits device-flow scopes; this is why the Android client's `youtube.force-ssl` scope is not reused.

## Build configuration

For local builds, add these entries to the untracked root `local.properties` file:

```properties
youtube.tvClientId=YOUR_TV_CLIENT_ID
youtube.tvClientSecret=YOUR_TV_CLIENT_SECRET
```

For GitHub Actions, add repository Actions secrets with these exact names:

- `YOUTUBE_TV_CLIENT_ID`
- `YOUTUBE_TV_CLIENT_SECRET`

The workflow passes them into GitHub debug/nightly and release APK builds. Never commit OAuth credentials to source files. A TV/device OAuth client is a public-client credential: the app must contain the client information to complete the device flow, so its client secret must not be treated as a server-side secret. The encrypted refresh token is stored in profile-specific SharedPreferences and protected by a profile-specific Android Keystore key; switching Flow profiles restores only that profile's Google session. The credential is excluded from Android backup.

## Runtime behavior

Flow displays Google's user code and verification URL, polls at Google's returned interval, handles `authorization_pending`, `slow_down`, denial and expiry, then encrypts the refresh token using an Android Keystore AES-GCM key. The access token remains in memory. Disconnect attempts token revocation and clears the local token.

After authorization, Flow imports the account's subscriptions into its existing subscription repository and refreshes its existing channel-upload feed. The existing subscribed-channel Shorts loader already reads from that repository, so it can use the imported account subscriptions without replacing the Shorts engine or player.

## Google platform constraints

- Google's device authorization flow is officially intended for TVs and devices with limited input or no browser. Flow is a phone app, so Google may reject or restrict this client type for the app's use case. Validate the real sign-in with the separate TV client before relying on it; the compliant fallback for a phone app is Android OAuth authorization code with PKCE.
- If the OAuth consent screen is External and remains in Testing, Google refresh tokens for YouTube scopes expire after seven days. Long-lived sign-in requires publishing the consent screen to Production and completing any required Google verification for the YouTube scope.
