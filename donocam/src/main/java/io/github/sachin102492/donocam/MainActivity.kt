package io.github.sachin102492.donocam

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

/**
 * Dono Cam: record once, get two videos. The take is saved in the shape the phone was held in,
 * and the centre of it is cut to the other shape. Both land in Movies/DonoCam.
 */
class MainActivity : ComponentActivity() {

    private lateinit var controller: TakeController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller = TakeController(this)
        setContent { DonoCamApp(controller) }
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }
}

private val Accent = Color(0xFFFFC857)
private val RecordRed = Color(0xFFFF5252)
private val Scrim = Color(0xB3000000)

@Composable
private fun DonoCamApp(controller: TakeController) {
    val context = LocalContext.current
    var cameraGranted by remember { mutableStateOf(isGranted(context, Manifest.permission.CAMERA)) }
    var micGranted by remember { mutableStateOf(isGranted(context, Manifest.permission.RECORD_AUDIO)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        cameraGranted = result[Manifest.permission.CAMERA] ?: cameraGranted
        micGranted = result[Manifest.permission.RECORD_AUDIO] ?: micGranted
    }
    val askBoth: () -> Unit = {
        ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }
    LaunchedEffect(Unit) {
        if (!cameraGranted) askBoth()
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, onPrimary = Color.Black)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            if (cameraGranted) {
                CameraScreen(controller, micGranted)
            } else {
                PermissionScreen(onAllow = askBoth)
            }
        }
    }
}

@Composable
private fun CameraScreen(controller: TakeController, micGranted: Boolean) {
    val context = LocalContext.current
    val phase = controller.phase
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PreviewView(viewContext).apply {
                    // Show the whole frame, so nothing that gets recorded is hidden off-screen.
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    controller.bind(this)
                }
            },
        )
        if (phase is Phase.Ready || phase is Phase.Recording) {
            SharedBandGuide()
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Hint(phase, controller.sideways, micGranted)
            Controls(
                phase = phase,
                onRecord = { controller.start(micGranted) },
                onStop = { controller.stop() },
                onAgain = { controller.reset() },
                onPlay = { video -> play(context, video) },
            )
        }
    }
}

/** Dashed box over the part of the frame that ends up in both videos. */
@Composable
private fun SharedBandGuide() {
    Canvas(Modifier.fillMaxSize()) {
        // The preview is a 9:16 frame fitted inside the screen and centred.
        val frameWidth = minOf(size.width, size.height * 9f / 16f)
        val frameHeight = frameWidth * 16f / 9f
        val left = (size.width - frameWidth) / 2f
        val top = (size.height - frameHeight) / 2f
        val (bandTop, bandBottom) = Framing.sharedBand(frameWidth, frameHeight)
        drawRect(
            color = Accent,
            topLeft = Offset(left, top + bandTop),
            size = Size(frameWidth, bandBottom - bandTop),
            style = Stroke(width = 3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(22f, 16f))),
        )
    }
}

@Composable
private fun Hint(phase: Phase, sideways: Boolean, micGranted: Boolean) {
    val text = when (phase) {
        Phase.Starting -> "Starting the camera"
        Phase.NoCamera -> "No back camera was found on this device."
        Phase.Ready -> {
            val shape = if (sideways) {
                "Held sideways: this take is landscape. The dashed box is also saved as a portrait video."
            } else {
                "Held upright: this take is portrait. The dashed box is also saved as a landscape video."
            }
            if (micGranted) shape else "$shape\nThe microphone is off, so videos will have no sound."
        }
        is Phase.Recording -> "Recording " + Framing.shapeName(phase.landscape) + "  " + Framing.clock(phase.seconds)
        is Phase.Exporting -> "Making the second video: " + phase.percent + "%"
        is Phase.Done -> "Saved 2 videos in " + Framing.FOLDER
        is Phase.Failed -> phase.message
    }
    Text(
        text = text,
        color = Color.White,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .background(Scrim, RoundedCornerShape(12.dp))
            .padding(12.dp),
    )
}

@Composable
private fun Controls(
    phase: Phase,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onAgain: () -> Unit,
    onPlay: (Uri) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (phase) {
            Phase.Ready -> RecordButton(recording = false, onClick = onRecord)
            is Phase.Recording -> RecordButton(recording = true, onClick = onStop)
            is Phase.Exporting -> LinearProgressIndicator(
                progress = { phase.percent / 100f },
                modifier = Modifier.fillMaxWidth().height(8.dp),
            )
            is Phase.Done -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { onPlay(phase.portrait) }) { Text("Play portrait") }
                    Button(onClick = { onPlay(phase.landscape) }) { Text("Play landscape") }
                }
                OutlinedButton(onClick = onAgain) { Text("New take") }
            }
            is Phase.Failed -> OutlinedButton(onClick = onAgain) { Text("Back to camera") }
            Phase.Starting, Phase.NoCamera -> Spacer(Modifier.height(84.dp))
        }
    }
}

@Composable
private fun RecordButton(recording: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White, CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = if (recording) "Stop recording" else "Start recording",
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(if (recording) 32.dp else 64.dp)
                .clip(if (recording) RoundedCornerShape(8.dp) else CircleShape)
                .background(RecordRed),
        )
    }
}

@Composable
private fun PermissionScreen(onAllow: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Dono Cam needs the camera",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "One take saves two videos, portrait and landscape. Your videos stay on your phone.",
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAllow) { Text("Allow camera and microphone") }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "If nothing happens, turn the camera on for Dono Cam in Settings > Apps.",
            color = Color(0xFFB8C7C2),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun play(context: Context, video: Uri) {
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(video, "video/mp4")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(view)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No video player found. Open Movies/DonoCam in your gallery.", Toast.LENGTH_LONG).show()
    }
}
