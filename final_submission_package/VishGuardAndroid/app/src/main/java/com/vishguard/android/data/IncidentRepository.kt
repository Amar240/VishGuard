package com.vishguard.android.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.roundToInt

object IncidentRepository {
    // Demo-tuned thresholds to make incident escalation visible in short calls.
    private const val HIGH_CALL_RISK_THRESHOLD = 20
    private const val LONG_CALL_SECONDS = 60
    private const val HIGH_CALL_RISK_BONUS = 50
    private const val LONG_CALL_BONUS = 20
    private const val UNKNOWN_CALLER_BONUS = 10
    private const val OTP_WINDOW_BONUS = 30
    private const val ACCOUNT_ALERT_BONUS = 20

    private val mainHandler = Handler(Looper.getMainLooper())
    val events = mutableStateListOf<IncidentEvent>()

    var currentCallRisk by mutableStateOf(0)
        private set

    var currentAtoRisk by mutableStateOf(0)
        private set

    var statusLevel by mutableStateOf(StatusLevel.LOW)
        private set

    var statusReason by mutableStateOf("No high-risk correlations yet.")
        private set

    var scamType by mutableStateOf("unknown")
        private set

    var latestTranscript by mutableStateOf("No speech captured yet.")
        private set

    var laptopBaseUrl by mutableStateOf("http://192.168.1.2:8000")
        private set

    var autoSyncEnabled by mutableStateOf(false)
        private set

    var lastSyncMessage by mutableStateOf("Auto-sync idle")
        private set

    var lastCallDurationSec by mutableStateOf(0)
        private set

    var lastCallerKnown by mutableStateOf(true)
        private set

    var micCaptureSeconds by mutableStateOf(45)
        private set

    private var lastCallIntelAt: Long? = null
    private var activeCallStartedAt: Long? = null
    private val livePolling = AtomicBoolean(false)
    private var sessionPeakRisk = 0
    private var sessionPeakScamType = "unknown"
    private var sessionPeakTranscript = "No speech captured yet."

    @Synchronized
    fun importCallIntel(json: String): Result<Unit> {
        return try {
            val obj = JSONObject(json)
            val callRiskRaw = obj.optDouble("call_risk", Double.NaN)
            if (callRiskRaw.isNaN()) {
                return Result.failure(IllegalArgumentException("Missing call_risk"))
            }

            val normalizedCallRisk = normalizeRisk(callRiskRaw)
            val parsedScamType = obj.optString("scam_type", "unknown")
            val redFlags = obj.optJSONArray("red_flags").toListSafe().take(3)
            val summary = obj.optString("summary", "No summary provided")
            val transcript = obj.optString("transcript", "").trim()
            val timestamp = parseTimestamp(obj.opt("timestamp"))

            val inActiveCall = activeCallStartedAt != null
            if (inActiveCall) {
                if (normalizedCallRisk >= sessionPeakRisk) {
                    sessionPeakRisk = normalizedCallRisk
                    sessionPeakScamType = parsedScamType
                    if (transcript.isNotBlank()) {
                        sessionPeakTranscript = transcript
                    }
                }
                currentCallRisk = sessionPeakRisk
                scamType = sessionPeakScamType
                latestTranscript = sessionPeakTranscript
            } else {
                currentCallRisk = normalizedCallRisk
                scamType = parsedScamType
                if (transcript.isNotBlank()) {
                    latestTranscript = transcript
                }
            }
            lastCallIntelAt = timestamp

            addEventInternal(
                IncidentEvent(
                    type = EventType.CALL_INTEL,
                    timestamp = timestamp,
                    detail = "chunk_risk=$normalizedCallRisk, peak_risk=$currentCallRisk, type=$scamType, flags=${redFlags.joinToString()} | $summary | speech=\"${latestTranscript.take(120)}\"",
                    simulated = false
                )
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @Synchronized
    fun addEvent(event: IncidentEvent) {
        addEventInternal(event)
    }

    @Synchronized
    fun updateLaptopBaseUrl(url: String) {
        laptopBaseUrl = url.trim()
    }

    @Synchronized
    fun updateAutoSyncEnabled(enabled: Boolean) {
        autoSyncEnabled = enabled
        lastSyncMessage = if (enabled) "Auto-sync enabled" else "Auto-sync disabled"
    }

    @Synchronized
    fun updateMicCaptureSeconds(seconds: Int) {
        micCaptureSeconds = seconds.coerceIn(45, 60)
        lastSyncMessage = "Mic capture duration set to ${micCaptureSeconds}s"
    }

    @Synchronized
    fun onCallStarted(phoneNumber: String?) {
        activeCallStartedAt = System.currentTimeMillis()
        lastCallDurationSec = 0
        lastCallerKnown = !phoneNumber.isNullOrBlank()
        sessionPeakRisk = 0
        sessionPeakScamType = "unknown"
        sessionPeakTranscript = "No speech captured yet."
        currentCallRisk = 0
        scamType = "unknown"
        latestTranscript = "No speech captured yet."
        val numberText = if (lastCallerKnown) phoneNumber else "unknown number"
        addEventInternal(
            IncidentEvent(
                type = EventType.CALL_STARTED,
                detail = "Call started ($numberText)"
            )
        )
    }

    @Synchronized
    fun onCallEnded() {
        val startedAt = activeCallStartedAt
        activeCallStartedAt = null
        if (startedAt == null) return

        val durationSec = ((System.currentTimeMillis() - startedAt) / 1000L).toInt().coerceAtLeast(1)
        lastCallDurationSec = durationSec
        currentCallRisk = sessionPeakRisk
        scamType = sessionPeakScamType
        latestTranscript = sessionPeakTranscript
        addEventInternal(
            IncidentEvent(
                type = EventType.CALL_ENDED,
                detail = "Call ended. Duration=${durationSec}s, caller=${if (lastCallerKnown) "known" else "unknown"}"
            )
        )
    }

    fun triggerLaptopMicAnalysis(seconds: Int, onDone: (Boolean, String) -> Unit) {
        val baseUrl = laptopBaseUrl
        thread {
            runOnMain {
                addEvent(
                    IncidentEvent(
                        type = EventType.AUTO_SYNC,
                        detail = "Auto-sync: requesting laptop analysis ($seconds s)",
                        simulated = false
                    )
                )
            }

            val result = LaptopSyncClient.triggerMicAnalysis(baseUrl, seconds)
            if (result.isFailure) {
                val msg = result.exceptionOrNull()?.message ?: "Laptop analysis failed"
                runOnMain {
                    lastSyncMessage = msg
                    addEvent(
                        IncidentEvent(
                            type = EventType.AUTO_SYNC,
                            detail = "Auto-sync failed: $msg"
                        )
                    )
                    onDone(false, msg)
                }
                return@thread
            }

            runOnMain {
                val importResult = importCallIntel(result.getOrThrow())
                if (importResult.isFailure) {
                    val msg = importResult.exceptionOrNull()?.message ?: "Import failed"
                    lastSyncMessage = msg
                    addEvent(
                        IncidentEvent(
                            type = EventType.AUTO_SYNC,
                            detail = "Auto-sync import failed: $msg"
                        )
                    )
                    onDone(false, msg)
                    return@runOnMain
                }

                val msg = "Auto-sync success"
                lastSyncMessage = msg
                addEvent(
                    IncidentEvent(
                        type = EventType.AUTO_SYNC,
                        detail = "Auto-sync success: CALL_INTEL imported"
                    )
                )
                onDone(true, msg)
            }
        }
    }

    fun fetchLatestFromLaptop(onDone: (Boolean, String) -> Unit) {
        val baseUrl = laptopBaseUrl
        thread {
            val fetchResult = LaptopSyncClient.fetchLatestCallIntel(baseUrl)
            if (fetchResult.isFailure) {
                val msg = fetchResult.exceptionOrNull()?.message ?: "Fetch failed"
                runOnMain {
                    lastSyncMessage = msg
                    onDone(false, msg)
                }
                return@thread
            }

            runOnMain {
                val importResult = importCallIntel(fetchResult.getOrThrow())
                if (importResult.isFailure) {
                    val msg = importResult.exceptionOrNull()?.message ?: "Import failed"
                    lastSyncMessage = msg
                    onDone(false, msg)
                    return@runOnMain
                }
                lastSyncMessage = "Fetched latest intelligence"
                onDone(true, "Fetched latest intelligence")
            }
        }
    }

    fun startLiveAutopilot(onDone: (Boolean, String) -> Unit) {
        val baseUrl = laptopBaseUrl
        thread {
            val start = LaptopSyncClient.startLiveMic(baseUrl, chunkSeconds = 12, mode = "llm_hf")
            if (start.isFailure) {
                val msg = start.exceptionOrNull()?.message ?: "Failed to start live mic"
                runOnMain {
                    lastSyncMessage = msg
                    addEvent(
                        IncidentEvent(
                            type = EventType.AUTO_SYNC,
                            detail = "Live mode start failed: $msg"
                        )
                    )
                    onDone(false, msg)
                }
                return@thread
            }

            runOnMain {
                lastSyncMessage = "Live mic session started"
                addEvent(
                    IncidentEvent(
                        type = EventType.AUTO_SYNC,
                        detail = "Live mode started on laptop"
                    )
                )
                onDone(true, "Live mic session started")
            }
            startLivePollingLoop()
        }
    }

    fun stopLiveAutopilot(onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        val baseUrl = laptopBaseUrl
        livePolling.set(false)
        thread {
            val stop = LaptopSyncClient.stopLiveMic(baseUrl)
            val ok = stop.isSuccess
            val msg = if (ok) "Live mic session stopped" else (stop.exceptionOrNull()?.message ?: "Failed to stop live mic")
            runOnMain {
                lastSyncMessage = msg
                addEvent(
                    IncidentEvent(
                        type = EventType.AUTO_SYNC,
                        detail = msg
                    )
                )
                onDone(ok, msg)
            }
        }
    }

    private fun startLivePollingLoop() {
        if (!livePolling.compareAndSet(false, true)) return
        val baseUrl = laptopBaseUrl
        thread {
            while (livePolling.get()) {
                val result = LaptopSyncClient.fetchLatestCallIntel(baseUrl)
                if (result.isSuccess) {
                    runOnMain {
                        val importResult = importCallIntel(result.getOrThrow())
                        if (importResult.isSuccess) {
                            lastSyncMessage = "Live update received"
                        }
                    }
                }
                Thread.sleep(4000)
            }
        }
    }

    @Synchronized
    fun addSimulatedEvent(kind: EventType, detail: String) {
        addEventInternal(
            IncidentEvent(
                type = kind,
                detail = detail,
                simulated = true
            )
        )

        addEventInternal(
            IncidentEvent(
                type = EventType.USER_SIMULATED,
                detail = "Simulated ${kind.name}",
                simulated = true
            )
        )
    }

    private fun addEventInternal(event: IncidentEvent) {
        events.add(0, event)
        recomputeAtoRisk()
    }

    private fun recomputeAtoRisk() {
        var score = 0
        val reasons = mutableListOf<String>()
        val callIntelTimes = events
            .asSequence()
            .filter { it.type == EventType.CALL_INTEL }
            .map { it.timestamp }
            .toList()

        if (currentCallRisk >= HIGH_CALL_RISK_THRESHOLD) {
            score += HIGH_CALL_RISK_BONUS
            reasons.add("High call risk detected")
        }

        if (lastCallDurationSec >= LONG_CALL_SECONDS) {
            score += LONG_CALL_BONUS
            reasons.add("Long call duration")
        }

        if (!lastCallerKnown) {
            score += UNKNOWN_CALLER_BONUS
            reasons.add("Unknown caller")
        }

        if (callIntelTimes.isNotEmpty()) {
            val otpWithinWindow = events.any { event ->
                event.type == EventType.OTP_EVENT &&
                    callIntelTimes.any { intelTs ->
                        event.timestamp in intelTs..(intelTs + 10 * 60 * 1000)
                    }
            }
            if (otpWithinWindow) {
                score += OTP_WINDOW_BONUS
                reasons.add("OTP event within 10 minutes of risky call")
            }

            val accountEventsWithinWindow = events.any { event ->
                (event.type == EventType.RESET_EVENT || event.type == EventType.LOGIN_ALERT_EVENT) &&
                    callIntelTimes.any { intelTs ->
                        event.timestamp in intelTs..(intelTs + 30 * 60 * 1000)
                    }
            }
            if (accountEventsWithinWindow) {
                score += ACCOUNT_ALERT_BONUS
                reasons.add("Reset/login alert within 30 minutes")
            }
        }

        currentAtoRisk = score.coerceAtMost(100)
        statusLevel = when (currentAtoRisk) {
            in 0..39 -> StatusLevel.LOW
            in 40..69 -> StatusLevel.MEDIUM
            in 70..89 -> StatusLevel.HIGH
            else -> StatusLevel.CRITICAL
        }
        statusReason = if (reasons.isEmpty()) {
            "No strong correlation yet."
        } else {
            reasons.joinToString(" + ")
        }
    }

    private fun parseTimestamp(raw: Any?): Long {
        return when (raw) {
            is Number -> raw.toLong()
            is String -> {
                raw.toLongOrNull()
                    ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
            }
            else -> System.currentTimeMillis()
        }
    }

    private fun normalizeRisk(raw: Double): Int {
        val normalized = if (raw <= 1.0) raw * 100.0 else raw
        return normalized.coerceIn(0.0, 100.0).roundToInt()
    }

    private fun JSONArray?.toListSafe(): List<String> {
        if (this == null) return emptyList()
        val values = mutableListOf<String>()
        for (i in 0 until length()) {
            values.add(optString(i))
        }
        return values.filter { it.isNotBlank() }
    }

    private fun runOnMain(block: () -> Unit) {
        mainHandler.post(block)
    }
}
