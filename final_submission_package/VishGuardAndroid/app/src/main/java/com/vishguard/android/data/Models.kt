package com.vishguard.android.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class EventType {
    CALL_INTEL,
    CALL_STARTED,
    CALL_ENDED,
    AUTO_SYNC,
    OTP_EVENT,
    RESET_EVENT,
    LOGIN_ALERT_EVENT,
    USER_SIMULATED
}

enum class StatusLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
}

data class IncidentEvent(
    val id: String = UUID.randomUUID().toString(),
    val type: EventType,
    val timestamp: Long = System.currentTimeMillis(),
    val detail: String,
    val sourcePackage: String? = null,
    val simulated: Boolean = false
) {
    fun formattedTime(): String {
        val format = SimpleDateFormat("HH:mm:ss", Locale.US)
        return format.format(Date(timestamp))
    }
}
