package tn.cruisetunisie.data.remote.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Fallback when Cloudinary keys are missing: copies the file to filesDir/media/<uuid>.<ext> and returns
 * its file:// URI. Works offline, but the media is only visible on this phone (documented limitation).
 */
class LocalMediaStorage(context: Context) : MediaStorage {

    private val appContext = context.applicationContext

    override suspend fun upload(uri: Uri, kind: MediaKind, onProgress: (Int) -> Unit): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val total = MediaInfo.size(appContext, uri)
                if (total > MediaInfo.maxBytes(kind)) {
                    return@withContext Result.Failure(MediaInfo.tooLargeMessage(kind))
                }
                val mime = MediaInfo.mimeType(appContext, uri, kind)
                val dir = File(appContext.filesDir, "media").apply { mkdirs() }
                val target = File(dir, "${UUID.randomUUID()}.${MediaInfo.extension(mime, kind)}")
                onProgress(0)
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.Failure(R.string.error_media_unreadable)
                input.use { ins ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var copied = 0L
                        var lastPercent = 0
                        while (true) {
                            ensureActive()
                            val read = ins.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            copied += read
                            if (copied > MediaInfo.maxBytes(kind)) {
                                out.close()
                                target.delete()
                                return@withContext Result.Failure(MediaInfo.tooLargeMessage(kind))
                            }
                            if (total > 0) {
                                val percent = (copied * 100 / total).toInt().coerceIn(0, 99)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
                onProgress(100)
                Result.Success(Uri.fromFile(target).toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: FileNotFoundException) {
                Result.Failure(R.string.error_media_unreadable, e)
            } catch (e: SecurityException) {
                Result.Failure(R.string.error_media_unreadable, e)
            } catch (e: Exception) {
                Result.Failure(R.string.error_upload_failed, e)
            }
        }

    private companion object {
        const val BUFFER_SIZE = 16 * 1024
    }
}
