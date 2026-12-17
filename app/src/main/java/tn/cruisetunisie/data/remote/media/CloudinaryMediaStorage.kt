package tn.cruisetunisie.data.remote.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Unsigned upload to Cloudinary (free plan, no secret in the app: only the cloud name and an
 * "unsigned" upload preset, both read from local.properties through BuildConfig).
 * multipart/form-data body written by hand with HttpURLConnection so that the progress (0..100)
 * can follow the bytes really sent (setFixedLengthStreamingMode: no buffering of the whole file).
 */
class CloudinaryMediaStorage(
    context: Context,
    private val cloudName: String,
    private val preset: String,
) : MediaStorage {

    private val appContext = context.applicationContext

    override suspend fun upload(uri: Uri, kind: MediaKind, onProgress: (Int) -> Unit): Result<String> =
        withContext(Dispatchers.IO) {
            var tempCopy: File? = null
            try {
                var size = MediaInfo.size(appContext, uri)
                var source: () -> InputStream? = { appContext.contentResolver.openInputStream(uri) }
                if (size < 0) {
                    // Unknown size (some providers): copy to the cache first to know the exact length.
                    val copy = File(appContext.cacheDir, "upload_${UUID.randomUUID()}")
                    val input = appContext.contentResolver.openInputStream(uri)
                        ?: return@withContext Result.Failure(R.string.error_media_unreadable)
                    input.use { ins -> copy.outputStream().use { ins.copyTo(it) } }
                    tempCopy = copy
                    size = copy.length()
                    source = { copy.inputStream() }
                }
                if (size > MediaInfo.maxBytes(kind)) {
                    return@withContext Result.Failure(MediaInfo.tooLargeMessage(kind))
                }
                val mime = MediaInfo.mimeType(appContext, uri, kind)
                val fileName = "media.${MediaInfo.extension(mime, kind)}"
                val url = send(source, size, mime, fileName, kind, onProgress)
                    ?: return@withContext Result.Failure(R.string.error_upload_failed)
                onProgress(100)
                Result.Success(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FileNotFoundException) {
                Result.Failure(R.string.error_media_unreadable, e)
            } catch (e: SecurityException) {
                Result.Failure(R.string.error_media_unreadable, e)
            } catch (e: IOException) {
                Result.Failure(R.string.error_network, e)
            } catch (e: Exception) {
                Result.Failure(R.string.error_upload_failed, e)
            } finally {
                tempCopy?.delete()
            }
        }

    /** Returns secure_url, or null if Cloudinary answered with an error. */
    private suspend fun send(
        source: () -> InputStream?,
        size: Long,
        mime: String,
        fileName: String,
        kind: MediaKind,
        onProgress: (Int) -> Unit,
    ): String? = withContext(Dispatchers.IO) {
        val boundary = "----CruiseTunisie" + UUID.randomUUID().toString().replace("-", "")
        val head = buildString {
            append("--").append(boundary).append(CRLF)
            append("Content-Disposition: form-data; name=\"upload_preset\"").append(CRLF).append(CRLF)
            append(preset).append(CRLF)
            append("--").append(boundary).append(CRLF)
            append("Content-Disposition: form-data; name=\"file\"; filename=\"").append(fileName).append('"').append(CRLF)
            append("Content-Type: ").append(mime).append(CRLF).append(CRLF)
        }.toByteArray(Charsets.UTF_8)
        val tail = "$CRLF--$boundary--$CRLF".toByteArray(Charsets.UTF_8)
        val total = head.size + size + tail.size

        val resourceType = if (kind == MediaKind.IMAGE) "image" else "video"
        val connection = URL("https://api.cloudinary.com/v1_1/$cloudName/$resourceType/upload")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.setFixedLengthStreamingMode(total)

            onProgress(0)
            connection.outputStream.use { out ->
                out.write(head)
                val input = source() ?: throw FileNotFoundException()
                input.use { ins ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var sent = 0L
                    var lastPercent = 0
                    while (true) {
                        ensureActive()
                        val read = ins.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        sent += read
                        // Keep 100 for the moment the server has answered.
                        val percent = if (size > 0) (sent * 100 / size).toInt().coerceIn(0, 99) else 0
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
                out.write(tail)
                out.flush()
            }

            val code = connection.responseCode
            if (code !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body).optString("secure_url").takeIf { it.isNotBlank() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val CRLF = "\r\n"
        const val BUFFER_SIZE = 16 * 1024
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
    }
}
