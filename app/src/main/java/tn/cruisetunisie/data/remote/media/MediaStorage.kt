package tn.cruisetunisie.data.remote.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result

/** Kind of media file; Cloudinary stores AUDIO under the "video" resource type. */
enum class MediaKind { IMAGE, VIDEO, AUDIO }

/**
 * Uploads a picked or captured file and returns a URL that Coil / Media3 can open.
 * Two implementations: [CloudinaryMediaStorage] (online, keys in local.properties) and
 * [LocalMediaStorage] (fallback: copy in the app's private storage).
 */
interface MediaStorage {
    /** [onProgress] receives 0..100 while the file is sent (called from a background thread). */
    suspend fun upload(uri: Uri, kind: MediaKind, onProgress: (Int) -> Unit): Result<String>
}

/** Shared helpers for both implementations (size, mime type, extension, limits). */
internal object MediaInfo {

    const val MAX_IMAGE_BYTES = 10L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 100L * 1024 * 1024

    fun maxBytes(kind: MediaKind): Long = if (kind == MediaKind.IMAGE) MAX_IMAGE_BYTES else MAX_VIDEO_BYTES

    /** Size in bytes, or -1 when the provider does not tell it. */
    fun size(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") return uri.path?.let { java.io.File(it).length() } ?: -1L
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val index = c.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && c.moveToFirst() && !c.isNull(index)) c.getLong(index) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    fun mimeType(context: Context, uri: Uri, kind: MediaKind): String =
        context.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                MimeTypeMap.getFileExtensionFromUrl(uri.toString()).lowercase(),
            )
            ?: defaultMime(kind)

    fun extension(mime: String, kind: MediaKind): String =
        MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: when (kind) {
            MediaKind.IMAGE -> "jpg"
            MediaKind.VIDEO -> "mp4"
            MediaKind.AUDIO -> "m4a"
        }

    private fun defaultMime(kind: MediaKind): String = when (kind) {
        MediaKind.IMAGE -> "image/jpeg"
        MediaKind.VIDEO -> "video/mp4"
        MediaKind.AUDIO -> "audio/mp4"
    }

    /** French message for a size error. */
    fun tooLargeMessage(kind: MediaKind): Int =
        if (kind == MediaKind.IMAGE) R.string.error_media_image_too_large else R.string.error_media_video_too_large
}
