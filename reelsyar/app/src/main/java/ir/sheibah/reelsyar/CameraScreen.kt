package ir.sheibah.reelsyar

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.view.OrientationEventListener
import android.view.Surface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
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
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

@SuppressLint("MissingPermission")
private fun record(
    context: Context,
    capture: VideoCapture<Recorder>,
    onTick: (Long) -> Unit,
    onDone: (Uri?) -> Unit,
): Recording {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "raw-${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ReelsYar/Raw")
    }
    val options = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        .setContentValues(values)
        .build()
    var pending = capture.output.prepareRecording(context, options)
    if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        pending = pending.withAudioEnabled()
    }
    return pending.start(ContextCompat.getMainExecutor(context)) { event ->
        if (event is VideoRecordEvent.Status) onTick(event.recordingStats.recordedDurationNanos / 1_000_000)
        if (event is VideoRecordEvent.Finalize) {
            val uri = event.outputResults.outputUri
            // حتی اگر ضبط با خطا قطع شود (مثلاً رفتن اپ به پس‌زمینه)، فایل معمولاً سالم است.
            onDone(uri.takeIf { it != Uri.EMPTY })
        }
    }
}

@Composable
fun CameraScreen(settings: Settings, onRecorded: (Uri) -> Unit, onClose: () -> Unit) {
    val activity = LocalContext.current as ComponentActivity
    val view = remember { PreviewView(activity) }
    var front by remember { mutableStateOf(false) }
    var capture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var saved by remember { mutableIntStateOf(0) }

    DisposableEffect(front) {
        val future = ProcessCameraProvider.getInstance(activity)
        var disposed = false
        var listener: OrientationEventListener? = null
        future.addListener({
            if (disposed) return@addListener
            runCatching {
                val provider = future.get()
                val quality = if (settings["quality"] == "UHD") Quality.UHD else Quality.FHD
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.higherQualityOrLowerThan(quality)))
                    .setTargetVideoEncodingBitRate(if (quality == Quality.UHD) 45_000_000 else 20_000_000)
                    .build()
                val video = VideoCapture.withOutput(recorder)
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(view.surfaceProvider)
                provider.unbindAll()
                provider.bindToLifecycle(
                    activity,
                    if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    video,
                )
                listener = object : OrientationEventListener(activity) {
                    override fun onOrientationChanged(orientation: Int) {
                        if (orientation == ORIENTATION_UNKNOWN) return
                        video.targetRotation = when (orientation) {
                            in 45 until 135 -> Surface.ROTATION_270
                            in 135 until 225 -> Surface.ROTATION_180
                            in 225 until 315 -> Surface.ROTATION_90
                            else -> Surface.ROTATION_0
                        }
                    }
                }.also { it.enable() }
                capture = video
            }.onFailure { Toast.makeText(activity, "دوربین باز نشد: ${it.message}", Toast.LENGTH_LONG).show() }
        }, ContextCompat.getMainExecutor(activity))
        onDispose {
            disposed = true
            listener?.disable()
            recording?.stop()
            capture = null
            if (future.isDone) runCatching { future.get().unbindAll() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        Text(
            if (recording != null) "⏺ ${time(elapsed)}" else "ضبط‌شده در این نوبت: $saved",
            modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
            color = MaterialTheme.colorScheme.error,
        )
        Row(
            Modifier.align(Alignment.BottomCenter).padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(onClick = onClose, enabled = recording == null) { Text("بازگشت") }
            Button(
                enabled = capture != null,
                onClick = {
                    val current = recording
                    if (current != null) {
                        current.stop()
                    } else {
                        elapsed = 0
                        recording = record(activity, capture!!, { elapsed = it }) { uri ->
                            recording = null
                            if (uri != null) { saved++; onRecorded(uri) }
                            else Toast.makeText(activity, "ضبط ناموفق بود", Toast.LENGTH_LONG).show()
                        }
                    }
                },
            ) { Text(if (recording == null) "شروع ضبط" else "توقف") }
            FilledTonalButton(onClick = { front = !front }, enabled = recording == null) { Text("چرخش دوربین") }
        }
    }
}
