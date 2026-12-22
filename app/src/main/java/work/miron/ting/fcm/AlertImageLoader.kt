package work.miron.ting.fcm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "AlertImageLoader"

private const val MAX_RESPONSE_CODE = 299
private const val MIN_RESPONSE_CODE = 200
private const val READ_BUFFER_BYTES = 8192

private const val IMAGE_TIMEOUT_MS = 3_000
private const val NANOS_PER_MILLISECOND = 1_000_000L
private const val IMAGE_DEADLINE_NANOS = IMAGE_TIMEOUT_MS * NANOS_PER_MILLISECOND
private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024
private const val MAX_BITMAP_DIMENSION = 1024

/**
 * Downloads and decodes an HTTPS image URL into a [Bitmap], returning null on
 * non-HTTPS/invalid schemes, timeouts, HTTP errors, or decode failures.
 */
fun loadAlertBitmap(rawUrl: String): Bitmap? =
    runCatching {
        val trimmed = rawUrl.trim()
        val url = URL(trimmed)
        if (url.protocol.lowercase() != "https") return null

        val conn =
            (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = IMAGE_TIMEOUT_MS
                readTimeout = IMAGE_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
        try {
            if (conn.responseCode !in MIN_RESPONSE_CODE..MAX_RESPONSE_CODE) return null
            val deadlineNanos = System.nanoTime() + IMAGE_DEADLINE_NANOS
            val bytes =
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(READ_BUFFER_BYTES)
                    var total = 0
                    while (true) {
                        if (System.nanoTime() >= deadlineNanos) return null
                        val read = input.read(buf)
                        if (read <= 0) break
                        if (System.nanoTime() >= deadlineNanos) return null
                        total += read
                        if (total > MAX_IMAGE_BYTES) return null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            decodeSampledBitmap(bytes, MAX_BITMAP_DIMENSION)
        } finally {
            conn.disconnect()
        }
    }.onFailure { e ->
        Log.d(TAG, "Failed to load alert image", e)
    }.getOrNull()

internal fun decodeSampledBitmap(
    bytes: ByteArray,
    maxDimension: Int,
): Bitmap? {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
    if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

    var sampleSize = 1
    while (boundsOpts.outWidth / sampleSize > maxDimension || boundsOpts.outHeight / sampleSize > maxDimension) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
}
