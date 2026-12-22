package com.example.push

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Safely manages Android FCM device tokens for push transport only.
 * All tokens, preferences, notifications, and logs are stored in Supabase PostgreSQL
 * via the Render Node.js backend. Never crashes if google-services.json is absent.
 */
object PushTokenManager {
    private const val PREFS_NAME = "skas_push_prefs"
    private const val KEY_DEVICE_TOKEN = "fcm_device_token"
    private const val KEY_REGISTERED_FOR_USER = "registered_user_id"

    enum class PushCapability {
        READY,
        CONFIG_MISSING,
    }

    fun isFirebaseMessagingInitialized(context: Context): Boolean =
        runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    fun capability(context: Context): PushCapability =
        if (isFirebaseMessagingInitialized(context)) PushCapability.READY else PushCapability.CONFIG_MISSING

    fun saveLocalToken(context: Context, token: String) {
        if (token.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEVICE_TOKEN, token)
            .apply()
    }

    fun getLocalToken(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DEVICE_TOKEN, null)
            ?.takeIf { it.isNotBlank() }

    fun markRegisteredForUser(context: Context, userId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REGISTERED_FOR_USER, userId)
            .apply()
    }

    fun clearRegistrationFlag(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_REGISTERED_FOR_USER)
            .apply()
    }

    fun deviceLabel(): String {
        val mfg = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return "$mfg $model (Android ${Build.VERSION.RELEASE})".trim().take(100)
    }

    fun appVersionName(): String = BuildConfig.VERSION_NAME

    suspend fun fetchCurrentToken(context: Context): String? {
        if (!isFirebaseMessagingInitialized(context)) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (!token.isNullOrBlank()) saveLocalToken(context, token)
                        if (cont.isActive) cont.resume(token?.takeIf { it.isNotBlank() })
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(getLocalToken(context))
                    }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }
}
