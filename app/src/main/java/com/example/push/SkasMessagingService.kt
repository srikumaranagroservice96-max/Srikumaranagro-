package com.example.push

import com.example.util.LocalNotificationHelper
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Handles real background/killed Android push notifications and FCM token refresh.
 * Transport only — all notification history and device tokens live in Supabase PostgreSQL.
 */
class SkasMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        PushTokenManager.saveLocalToken(applicationContext, token)
        PushTokenManager.clearRegistrationFlag(applicationContext)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val title = remoteMessage.notification?.title ?: data["title"] ?: "Sri Kumaran Agro Service"
        val body = remoteMessage.notification?.body ?: data["body"] ?: ""
        if (body.isBlank()) return

        val notificationId = data["notification_id"].orEmpty()
        val eventType = data["event_type"] ?: "general"
        val category = data["category"] ?: "general"
        val targetType = data["target_type"].orEmpty()
        val targetId = data["target_id"].orEmpty()
        val actionLabel = data["action_label"].orEmpty()
        val displayId = if (notificationId.isNotBlank()) notificationId.hashCode() else (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
        val isHigh = eventType in setOf(
            "new_purchase",
            "bill_generated",
            "bill_corrected",
            "payment_received",
            "credit_limit_changed",
            "order_ready",
        )

        LocalNotificationHelper.showAlert(
            context = applicationContext,
            id = displayId,
            title = title,
            body = body,
            eventType = eventType,
            notificationId = notificationId,
            category = category,
            targetType = targetType,
            targetId = targetId,
            actionLabel = actionLabel,
            highPriority = isHigh,
        )
    }
}
