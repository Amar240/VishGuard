package com.vishguard.android.data

import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object LaptopSyncClient {
    fun triggerMicAnalysis(baseUrl: String, seconds: Int = 12): Result<String> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val connection = (URL("$normalized/analyze_mic").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 120000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            val body = "{\"seconds\":$seconds}"
            OutputStreamWriter(connection.outputStream).use { it.write(body) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = BufferedReader(stream.reader()).use { it.readText() }
            if (code !in 200..299) {
                error("Laptop analyze_mic failed: HTTP $code - $response")
            }
            response
        }
    }

    fun fetchLatestCallIntel(baseUrl: String): Result<String> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val connection = (URL("$normalized/latest_call_intel").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 10000
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = BufferedReader(stream.reader()).use { it.readText() }
            if (code !in 200..299) {
                error("Laptop latest_call_intel failed: HTTP $code - $response")
            }
            response
        }
    }

    fun startLiveMic(baseUrl: String, chunkSeconds: Int = 12, mode: String = "auto"): Result<String> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val connection = (URL("$normalized/start_live_mic").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            val body = "{\"chunk_seconds\":$chunkSeconds,\"mode\":\"$mode\"}"
            OutputStreamWriter(connection.outputStream).use { it.write(body) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = BufferedReader(stream.reader()).use { it.readText() }
            if (code !in 200..299) {
                error("Laptop start_live_mic failed: HTTP $code - $response")
            }
            response
        }
    }

    fun stopLiveMic(baseUrl: String): Result<String> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val connection = (URL("$normalized/stop_live_mic").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 10000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            OutputStreamWriter(connection.outputStream).use { it.write("{}") }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = BufferedReader(stream.reader()).use { it.readText() }
            if (code !in 200..299) {
                error("Laptop stop_live_mic failed: HTTP $code - $response")
            }
            response
        }
    }

    private fun normalizeBaseUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().removeSuffix("/")
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            error("Laptop URL must start with http:// or https://")
        }
        return trimmed
    }
}
