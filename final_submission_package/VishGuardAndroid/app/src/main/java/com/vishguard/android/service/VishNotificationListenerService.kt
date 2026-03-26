package com.vishguard.android.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log
import com.vishguard.android.data.EventType
import com.vishguard.android.data.IncidentEvent
import com.vishguard.android.data.IncidentRepository
import com.vishguard.android.ui.WarningActivity

class VishNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        try {
            val extras = sbn.notification.extras
            val title = extras.getCharSequence("android.title")?.toString().orEmpty()
            val text = extras.getCharSequence("android.text")?.toString().orEmpty()
            val bigText = extras.getCharSequence("android.bigText")?.toString().orEmpty()
            val combined = listOf(title, text, bigText)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .lowercase()

            val detection = detectEventType(combined)
            val sensitiveRedactionHint = combined.contains("sensitive notification content hidden") ||
                combined.contains("content hidden")

            val finalType = when {
                detection != null -> detection
                sensitiveRedactionHint -> EventType.OTP_EVENT
                else -> null
            }

            if (finalType != null) {
                val snippet = if (combined.isBlank()) "Notification content unavailable" else combined.take(120)
                IncidentRepository.addEvent(
                    IncidentEvent(
                        type = finalType,
                        detail = "${finalType.name} from ${sbn.packageName}: $snippet",
                        sourcePackage = sbn.packageName,
                        simulated = false
                    )
                )
                WarningActivity.maybeLaunch(
                    applicationContext,
                    IncidentRepository.statusLevel,
                    IncidentRepository.statusReason
                )
            }
        } catch (e: Exception) {
            Log.e("VishListener", "Failed to parse notification", e)
        }
    }

    private fun detectEventType(content: String): EventType? {
        if (TextUtils.isEmpty(content)) return null

        if (
            content.contains("otp") ||
            content.contains("one-time") ||
            content.contains("verification code") ||
            content.contains("code is")
        ) {
            return EventType.OTP_EVENT
        }

        if (
            content.contains("password reset") ||
            content.contains("reset your password")
        ) {
            return EventType.RESET_EVENT
        }

        if (
            content.contains("new sign-in") ||
            content.contains("new login") ||
            content.contains("security alert") ||
            content.contains("unusual activity")
        ) {
            return EventType.LOGIN_ALERT_EVENT
        }

        return null
    }
}
