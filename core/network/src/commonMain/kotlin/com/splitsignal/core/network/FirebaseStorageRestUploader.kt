package com.splitsignal.core.network

import com.splitsignal.core.domain.telemetry.TelemetryBlobUploader
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter

/**
 * Multiplatform Ktor REST uploader for Firebase Cloud Storage.
 * Uploads Hive-partitioned `.jsonl` telemetry batches to:
 * `https://firebasestorage.googleapis.com/v0/b/$storageBucket/o?uploadType=media&name=$encodedPath`
 *
 * Gracefully falls back to a safe no-op returning `false` when [storageBucket] is blank or
 * when the device is offline, ensuring local gameplay and persistence never fail.
 */
class FirebaseStorageRestUploader(
    private val storageBucket: String = DEFAULT_STORAGE_BUCKET,
    private val httpClient: HttpClient = HttpClient(),
) : TelemetryBlobUploader {

    override suspend fun uploadJsonlBlob(
        objectPath: String,
        jsonlPayload: String,
    ): Boolean {
        val cleanBucket = storageBucket.trim()
        if (cleanBucket.isEmpty() || jsonlPayload.isBlank()) return false

        val encodedName = objectPath.encodeURLParameter()
        val endpoint = "https://firebasestorage.googleapis.com/v0/b/$cleanBucket/o?uploadType=media&name=$encodedName"

        return runCatching {
            val response = httpClient.post(endpoint) {
                contentType(ContentType.parse("application/x-ndjson"))
                setBody(jsonlPayload)
            }
            response.status.value in 200..299
        }.getOrDefault(false)
    }

    companion object {
        const val DEFAULT_STORAGE_BUCKET = "splitsignal-5b6fa.firebasestorage.app"
    }
}
