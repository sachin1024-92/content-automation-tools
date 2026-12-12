package io.github.sachin102492.donocam

import android.annotation.SuppressLint
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the screen shows at each moment of a take. */
sealed interface Phase {
    data object Starting : Phase
    data object NoCamera : Phase
    data object Ready : Phase
    data class Recording(val seconds: Long, val landscape: Boolean) : Phase
    data class Exporting(val percent: Int) : Phase
    data class Done(val portrait: Uri, val landscape: Uri) : Phase
    data class Failed(val message: String) : Phase
}

/**
 * Owns the camera for one screen: preview, one recording at a time, then the second cut.
 * Everything here runs on the main thread.
 */
class TakeController(private val activity: ComponentActivity) {

    var phase: Phase by mutableStateOf(Phase.Starting)
        private set

    /** True while the phone is held sideways. Decides the shape of the next take. */
    var sideways: Boolean by mutableStateOf(false)
        private set

    private val mainExecutor = ContextCompat.getMainExecutor(activity)
    private val secondCut = SecondCut(activity.applicationContext)
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var takeName = ""
    private var takeLandscape = false

    private val orientationListener = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == OrientationEventListener.ORIENTATION_UNKNOWN) return
            val rotation = when (orientation) {
                in 45 until 135 -> Surface.ROTATION_270
                in 135 until 225 -> Surface.ROTATION_180
                in 225 until 315 -> Surface.ROTATION_90
                else -> Surface.ROTATION_0
            }
            sideways = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
            // The shape of a take is fixed when it starts, so leave a running recording alone.
            if (recording == null) videoCapture?.targetRotation = rotation
        }
    }

    /** Starts the preview in [previewView] and gets the recorder ready. */
    fun bind(previewView: PreviewView) {
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                val provider = future.get()
                if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    phase = Phase.NoCamera
                    return@addListener
                }
                videoCapture = try {
                    bindWith(provider, previewView, listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD))
                } catch (e: Exception) {
                    // Some phones can't run a 4K recorder next to the preview: drop to Full HD.
                    bindWith(provider, previewView, listOf(Quality.FHD, Quality.HD, Quality.SD))
                }
                orientationListener.enable()
                phase = Phase.Ready
            } catch (e: Exception) {
                phase = Phase.NoCamera
            }
        }, mainExecutor)
    }

    private fun bindWith(
        provider: ProcessCameraProvider,
        previewView: PreviewView,
        qualities: List<Quality>,
    ): VideoCapture<Recorder> {
        // Preview and recording both use 16:9, so the screen shows what the take will hold.
        val sixteenByNine = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .build()
        val preview = Preview.Builder().setResolutionSelector(sixteenByNine).build()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        val recorder = Recorder.Builder()
            .setAspectRatio(AspectRatio.RATIO_16_9)
            .setQualitySelector(
                QualitySelector.fromOrderedList(qualities, FallbackStrategy.higherQualityOrLowerThan(Quality.SD)),
            )
            .build()
        val capture = VideoCapture.withOutput(recorder)
        provider.unbindAll()
        provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        return capture
    }

    /** Starts a take in the shape the phone is held in right now. */
    @SuppressLint("MissingPermission") // withAudioEnabled() is only reached when the caller says the mic is granted.
    fun start(withSound: Boolean) {
        val capture = videoCapture ?: return
        if (recording != null) return
        takeLandscape = sideways
        takeName = "DonoCam_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, Framing.fileName(takeName, takeLandscape))
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Framing.FOLDER)
        }
        val output = MediaStoreOutputOptions
            .Builder(activity.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
        var pending = capture.output.prepareRecording(activity, output)
        if (withSound) pending = pending.withAudioEnabled()
        phase = Phase.Recording(0, takeLandscape)
        recording = pending.start(mainExecutor) { event -> onRecordEvent(event) }
    }

    fun stop() {
        recording?.stop()
    }

    /** Back to the viewfinder after a finished or failed take. */
    fun reset() {
        if (recording == null && videoCapture != null) phase = Phase.Ready
    }

    fun release() {
        orientationListener.disable()
        recording?.stop()
        secondCut.cancel()
    }

    private fun onRecordEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Status -> {
                if (phase is Phase.Recording) {
                    phase = Phase.Recording(event.recordingStats.recordedDurationNanos / 1_000_000_000L, takeLandscape)
                }
            }
            is VideoRecordEvent.Finalize -> {
                recording = null
                if (event.hasError()) {
                    phase = Phase.Failed("The take was not saved. Record for at least a second and try again.")
                } else {
                    makeSecondVideo(event.outputResults.outputUri)
                }
            }
            else -> Unit
        }
    }

    private fun makeSecondVideo(first: Uri) {
        phase = Phase.Exporting(0)
        secondCut.make(
            source = first,
            takeName = takeName,
            onProgress = { percent -> if (phase is Phase.Exporting) phase = Phase.Exporting(percent) },
            onDone = { second, secondIsLandscape ->
                phase = if (secondIsLandscape) Phase.Done(portrait = first, landscape = second)
                else Phase.Done(portrait = second, landscape = first)
            },
            onFailed = { reason ->
                phase = Phase.Failed(
                    "Your " + Framing.shapeName(takeLandscape) + " video is saved in " + Framing.FOLDER +
                        ", but the second one could not be made. " + reason,
                )
            },
        )
    }
}
