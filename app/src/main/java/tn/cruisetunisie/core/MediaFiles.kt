package tn.cruisetunisie.core

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import tn.cruisetunisie.BuildConfig
import tn.cruisetunisie.data.remote.media.MediaKind
import java.io.File
import java.util.UUID

/** Files for the camera / recorder (declared in res/xml/file_paths.xml as cache-path "media/"). */
object MediaFiles {

    const val AUTHORITY_SUFFIX = ".fileprovider"

    /**
     * Creates an empty file in cacheDir/media/ and returns its content:// URI, to pass to
     * ActivityResultContracts.TakePicture / CaptureVideo. Throws IOException if the file can't be created
     * (callers show R.string.error_capture_failed).
     */
    fun newCaptureUri(context: Context, kind: MediaKind): Uri {
        val dir = File(context.cacheDir, "media").apply { mkdirs() }
        val ext = when (kind) {
            MediaKind.IMAGE -> "jpg"
            MediaKind.VIDEO -> "mp4"
            MediaKind.AUDIO -> "m4a"
        }
        val file = File(dir, "capture_${UUID.randomUUID()}.$ext")
        file.createNewFile()
        return FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + AUTHORITY_SUFFIX, file)
    }
}
