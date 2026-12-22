package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors real device connectivity using ConnectivityManager so offline banners
 * and draft synchronization respond immediately without fake state.
 */
class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOnline.value = checkCurrentlyOnline()
        }

        override fun onLost(network: Network) {
            _isOnline.value = checkCurrentlyOnline()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _isOnline.value = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }

    init {
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, callback)
        }
    }

    fun checkCurrentlyOnline(): Boolean = runCatching {
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    fun unregister() {
        runCatching { cm.unregisterNetworkCallback(callback) }
    }
}

/**
 * Displays real Android system notifications with category-specific channels,
 * action buttons, and deep-link PendingIntents opening the exact bill, payment,
 * account, field visit, or offer screen inside MainActivity.
 */
object LocalNotificationHelper {
    const val CHANNEL_ID = "skas_account_alerts"
    const val CHANNEL_BILLS_PAYMENTS = "skas_bills_payments"
    const val CHANNEL_CREDIT = "skas_credit_reminders"
    const val CHANNEL_VISITS = "skas_field_visits"
    const val CHANNEL_OFFERS = "skas_offers_announcements"

    const val EXTRA_NOTIFICATION_ID = "skas_notification_id"
    const val EXTRA_TARGET_TYPE = "skas_target_type"
    const val EXTRA_TARGET_ID = "skas_target_id"
    const val EXTRA_CATEGORY = "skas_category"

    fun channelForEvent(eventType: String): String = when (eventType) {
        "new_purchase", "bill_generated", "bill_corrected", "payment_received", "order_ready" -> CHANNEL_BILLS_PAYMENTS
        "credit_due", "payment_reminder", "credit_limit_changed" -> CHANNEL_CREDIT
        "field_visit_approved", "field_visit_scheduled", "field_visit_completed" -> CHANNEL_VISITS
        "new_offer", "seasonal_offer", "shop_announcement", "statement_available" -> CHANNEL_OFFERS
        else -> CHANNEL_ID
    }

    fun ensureAllChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val specs = listOf(
                Triple(CHANNEL_BILLS_PAYMENTS, "Bills, Purchases & Payments", NotificationManager.IMPORTANCE_HIGH),
                Triple(CHANNEL_CREDIT, "Credit & Payment Reminders", NotificationManager.IMPORTANCE_DEFAULT),
                Triple(CHANNEL_VISITS, "Field Visits", NotificationManager.IMPORTANCE_DEFAULT),
                Triple(CHANNEL_OFFERS, "Offers & Announcements", NotificationManager.IMPORTANCE_DEFAULT),
                Triple(CHANNEL_ID, "Account Alerts", NotificationManager.IMPORTANCE_DEFAULT),
            )
            specs.forEach { (id, name, importance) ->
                if (nm.getNotificationChannel(id) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(id, name, importance).apply {
                            description = "Sri Kumaran Agro Service — $name"
                            enableVibration(true)
                        },
                    )
                }
            }
        }
    }

    fun ensureChannel(context: Context) = ensureAllChannels(context)

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun showAlert(
        context: Context,
        id: Int,
        title: String,
        body: String,
        eventType: String = "general",
        notificationId: String = "",
        category: String = "general",
        targetType: String = "",
        targetId: String = "",
        actionLabel: String = "",
        highPriority: Boolean = false,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureAllChannels(context)
        val channelId = channelForEvent(eventType)
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_CATEGORY, category)
            putExtra(EXTRA_TARGET_TYPE, targetType)
            putExtra(EXTRA_TARGET_ID, targetId)
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, id, tapIntent, piFlags)

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)

        if (actionLabel.isNotBlank()) {
            builder.addAction(0, actionLabel, pendingIntent)
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(id, builder.build())
        }
    }
}
