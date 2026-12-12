package io.github.sachin102492.donocam

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.concurrent.Executors

/**
 * Makes the second video of a take: the centre of the recording, cut to the other shape and saved
 * beside the first one. The cut runs on the phone with Media3 Transformer; sound is copied as it is.
 * Call from the main thread; the callbacks come back on the main thread.
 */
@OptIn(UnstableApi::class)
class SecondCut(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private var transformer: Transformer? = null

    fun make(
        source: Uri,
        takeName: String,
        onProgress: (Int) -> Unit,
        onDone: (second: Uri, secondIsLandscape: Boolean) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        val take = readDisplayedSize(source)
        if (take == null) {
            onFailed("The recording could not be read.")
            return
        }
        val target = Framing.secondCut(take)
        val scratch = File(context.cacheDir, "second_cut.mp4")
        scratch.delete()

        val cropToShape = Presentation.createForWidthAndHeight(
            target.width,
            target.height,
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
        )
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(source))
            .setEffects(Effects(emptyList<AudioProcessor>(), listOf<Effect>(cropToShape)))
            .build()

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                transformer = null
                disk.execute {
                    val saved = try {
                        saveToMovies(scratch, Framing.fileName(takeName, target.isLandscape))
                    } catch (e: Exception) {
                        null
                    } finally {
                        scratch.delete()
                    }
                    main.post {
                        if (saved != null) onDone(saved, target.isLandscape)
                        else onFailed("There may not be enough free space.")
                    }
                }
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException,
            ) {
                transformer = null
                scratch.delete()
                onFailed("This phone's video encoder refused the cut (" + exportException.errorCodeName + ").")
            }
        }

        val running = Transformer.Builder(context).addListener(listener).build()
        transformer = running
        running.start(edited, scratch.absolutePath)

        val holder = ProgressHolder()
        val tick = object : Runnable {
            override fun run() {
                val current = transformer ?: return
                if (current.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                main.postDelayed(this, 300)
            }
        }
        main.postDelayed(tick, 300)
    }

    fun cancel() {
        transformer?.cancel()
        transformer = null
    }

    private fun readDisplayedSize(video: Uri): Framing.Size? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, video)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (width == null || height == null || width <= 0 || height <= 0) null
            else Framing.displayed(width, height, rotation)
        } catch (e: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                // Nothing to clean up if the retriever is already gone.
            }
        }
    }

    private fun saveToMovies(file: File, displayName: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Framing.FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("The gallery refused the new video.")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("The new video could not be opened.")
            out.use { stream -> file.inputStream().use { input -> input.copyTo(stream) } }
            val publish = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(uri, publish, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
