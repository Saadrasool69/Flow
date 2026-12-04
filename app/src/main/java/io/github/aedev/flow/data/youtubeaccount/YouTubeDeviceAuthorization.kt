package io.github.aedev.flow.data.youtubeaccount

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.data.profile.ActiveProfile
import io.github.aedev.flow.data.profile.ProfileFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Google TV / limited-input device authorization used by NewTube-style clients.
 * OAuth credentials are injected at build time; refresh tokens are encrypted with Android Keystore.
 */
class YouTubeDeviceAuthorization(
    context: Context,
    private val http: OkHttpClient = OkHttpClient(),
) {
    private val appContext = context.applicationContext
    private val profile = ActiveProfile.get(appContext)
    private val preferences =
        appContext.getSharedPreferences(
            ProfileFiles.sharedPreferencesName(appContext, PREFS),
            Context.MODE_PRIVATE,
        )
    private val keyAlias = if (profile.isDefault) KEY_ALIAS else "${KEY_ALIAS}_${profile.id}"

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val expiresInSeconds: Long,
        val intervalSeconds: Long,
    )

    data class Token(
        val accessToken: String,
        val refreshToken: String,
        val expiresInSeconds: Long,
    )

    fun isConfigured(): Boolean = BuildConfig.YOUTUBE_TV_CLIENT_ID.isNotBlank() && BuildConfig.YOUTUBE_TV_CLIENT_SECRET.isNotBlank()

    suspend fun hasStoredRefreshToken(): Boolean =
        withContext(Dispatchers.IO) { !loadRefreshToken().isNullOrBlank() }

    suspend fun requestDeviceCode(): DeviceCode =
        withContext(Dispatchers.IO) {
            check(isConfigured()) {
                "NewTube-style sign-in needs both credentials from a Google OAuth client of type TVs and Limited Input devices."
            }
            val response =
                postForm(
                    DEVICE_CODE_URL,
                    mapOf("client_id" to BuildConfig.YOUTUBE_TV_CLIENT_ID, "scope" to YOUTUBE_SCOPE),
                )
            DeviceCode(
                deviceCode = response.required("device_code"),
                userCode = response.required("user_code"),
                verificationUrl = response.required("verification_url"),
                expiresInSeconds = response.optLong("expires_in", 1800L).coerceAtLeast(1L),
                intervalSeconds = response.optLong("interval", 5L).coerceAtLeast(1L),
            )
        }

    suspend fun awaitAuthorization(code: DeviceCode): Token =
        withContext(Dispatchers.IO) {
            val deadline = SystemClock.elapsedRealtime() + code.expiresInSeconds * 1000L
            var interval = code.intervalSeconds
            while (SystemClock.elapsedRealtime() < deadline) {
                delay(interval * 1000L)
                val form =
                    linkedMapOf(
                        "client_id" to BuildConfig.YOUTUBE_TV_CLIENT_ID,
                        "device_code" to code.deviceCode,
                        "grant_type" to DEVICE_GRANT,
                    )
                if (BuildConfig.YOUTUBE_TV_CLIENT_SECRET.isNotBlank()) {
                    form["client_secret"] = BuildConfig.YOUTUBE_TV_CLIENT_SECRET
                }
                val response = postFormAllowOAuthErrors(TOKEN_URL, form)
                when (val error = response.optString("error")) {
                    "authorization_pending" -> {
                        continue
                    }

                    "slow_down" -> {
                        interval += 5L
                        continue
                    }

                    "access_denied" -> {
                        throw IOException("Google sign-in was denied.")
                    }

                    "expired_token" -> {
                        throw IOException("The Google sign-in code expired. Please try again.")
                    }

                    "" -> {
                        val access = response.optString("access_token")
                        if (access.isBlank()) throw IOException("Google returned no access token.")
                        val refresh =
                            response.optString("refresh_token").takeIf(String::isNotBlank)
                                ?: throw IOException("Google did not return a refresh token. Please restart sign-in.")
                        saveRefreshToken(refresh)
                        return@withContext Token(access, refresh, response.optLong("expires_in", 3600L).coerceAtLeast(1L))
                    }

                    else -> {
                        throw IOException(response.optString("error_description").ifBlank { "Google authorization failed: $error" })
                    }
                }
            }
            throw IOException("The Google sign-in code expired. Please try again.")
        }

    suspend fun refreshAccessToken(): Token? =
        withContext(Dispatchers.IO) {
            val refresh = loadRefreshToken() ?: return@withContext null
            val form =
                linkedMapOf(
                    "client_id" to BuildConfig.YOUTUBE_TV_CLIENT_ID,
                    "refresh_token" to refresh,
                    "grant_type" to "refresh_token",
                )
            if (BuildConfig.YOUTUBE_TV_CLIENT_SECRET.isNotBlank()) form["client_secret"] = BuildConfig.YOUTUBE_TV_CLIENT_SECRET
            val response = postFormAllowOAuthErrors(TOKEN_URL, form)
            when (val error = response.optString("error")) {
                "invalid_grant" -> {
                    clearStoredRefreshToken()
                    return@withContext null
                }

                "" -> {
                    Unit
                }

                else -> {
                    throw IOException(
                        response.optString("error_description").ifBlank {
                            "Google could not refresh the YouTube session ($error)."
                        },
                    )
                }
            }
            val access = response.optString("access_token")
            if (access.isBlank()) throw IOException("Google could not refresh the YouTube session.")
            Token(access, refresh, response.optLong("expires_in", 3600L).coerceAtLeast(1L))
        }

    suspend fun disconnect() =
        withContext(NonCancellable + Dispatchers.IO) {
            val refresh = loadRefreshToken()
            if (!refresh.isNullOrBlank()) {
                runCatching {
                    postForm("https://oauth2.googleapis.com/revoke", mapOf("token" to refresh))
                }
            }
            clearStoredRefreshToken()
        }

    private fun clearStoredRefreshToken() {
        preferences.edit().remove(TOKEN_KEY).apply()
        runCatching {
            KeyStore.getInstance(ANDROID_KEY_STORE).apply {
                load(null)
                deleteEntry(keyAlias)
            }
        }
    }

    private fun saveRefreshToken(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        preferences.edit().putString(TOKEN_KEY, Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).apply()
    }

    private fun loadRefreshToken(): String? {
        val encoded = preferences.getString(TOKEN_KEY, null) ?: return null
        return runCatching {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            require(payload.size > 12) { "Invalid encrypted refresh token" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
            String(cipher.doFinal(payload.copyOfRange(12, payload.size)), Charsets.UTF_8)
        }.getOrElse {
            clearStoredRefreshToken()
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec
                .Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun postForm(
        url: String,
        values: Map<String, String>,
    ): JSONObject {
        val response = postFormAllowOAuthErrors(url, values)
        val error = response.optString("error").ifBlank { response.optString("error_code") }
        if (error.isNotBlank()) {
            val message =
                if (error == "rate_limit_exceeded") {
                    "Google is rate-limiting sign-in requests. Wait a few minutes before trying again."
                } else {
                    response.optString("error_description").ifBlank { error }
                }
            throw IOException(message)
        }
        return response
    }

    private fun postFormAllowOAuthErrors(
        url: String,
        values: Map<String, String>,
    ): JSONObject {
        val body = FormBody.Builder().apply { values.forEach { (key, value) -> add(key, value) } }.build()
        val request =
            Request
                .Builder()
                .url(url)
                .post(body)
                .header("Accept", "application/json")
                .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json =
                if (text.isBlank() && response.isSuccessful) {
                    JSONObject()
                } else {
                    runCatching { JSONObject(text) }.getOrElse {
                        throw IOException("Google returned an invalid response (${response.code}).")
                    }
                }
            if (
                !response.isSuccessful &&
                json.optString("error").isBlank() &&
                json.optString("error_code").isBlank()
            ) {
                throw IOException("Google authorization request failed (${response.code}).")
            }
            return json
        }
    }

    private fun JSONObject.required(name: String): String =
        optString(name).takeIf(String::isNotBlank) ?: throw IOException("Google response is missing $name.")

    companion object {
        private const val PREFS = "youtube_device_oauth"
        private const val TOKEN_KEY = "encrypted_refresh_token"
        private const val KEY_ALIAS = "flow_youtube_device_oauth_key"
        private const val DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code"
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        private const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube openid email profile"
    }
}
