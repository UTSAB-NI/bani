package app.trackapp

import android.Manifest.permission.CAMERA
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.TorchState
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

@Composable
fun CameraScreen(trackerId: Long, startAngle: Long, onDone: () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, CAMERA) == PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    LifecycleResumeEffect(Unit) {
        allowed = granted()
        onPauseOrDispose {}
    }
    if (allowed) Shoot(trackerId, startAngle, onDone) else AskPermission(onDone) { allowed = it }
}

@Composable
private fun AskPermission(onBack: () -> Unit, onResult: (Boolean) -> Unit) {
    val activity = LocalActivity.current as Activity
    val launcher = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        onResult(ok)
        // Android stops showing the prompt after repeated denials; only app settings can grant it then.
        if (!ok && !activity.shouldShowRequestPermissionRationale(CAMERA)) activity.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        )
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Camera") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).padding(24.dp), Arrangement.spacedBy(16.dp)) {
            Text("The camera is used only to take your progress photos. They stay on this phone.")
            GameButton("Allow camera", { launcher.launch(CAMERA) })
        }
    }
}

@Composable
private fun Shoot(trackerId: Long, startAngle: Long, onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val journey by app.journey(trackerId).collectAsStateWithLifecycle()
    val angles = journey?.angles.orEmpty().filter { it.active }
    val photos = journey?.photos.orEmpty()
    val shutter = remember { Animatable(0f) }
    val today = rememberToday()

    var angleId by rememberSaveable { mutableLongStateOf(startAngle) }
    var setupCode by rememberSaveable(angleId) { mutableStateOf(loadSetup(context, angleId)) }
    val setup = CameraSetup.decode(setupCode)
    var shotPath by rememberSaveable { mutableStateOf<String?>(null) }
    var count by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    var saving by remember { mutableStateOf(false) }

    val controller = remember {
        // Preview and photo share one 4:3 frame, so the overlay lines up with what gets saved.
        val fourByThree = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            previewResolutionSelector = fourByThree
            imageCaptureResolutionSelector = fourByThree
            isPinchToZoomEnabled = false // fixed steps keep photos comparable
        }
    }
    DisposableEffect(owner) {
        controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }
    LaunchedEffect(setup.front, setup.flash) {
        // Screen flash is only legal with the front camera, so clear it before switching.
        controller.imageCaptureFlashMode = ImageCapture.FLASH_MODE_OFF
        controller.cameraSelector =
            if (setup.front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        if (setup.flash == Flash.ON) controller.imageCaptureFlashMode =
            if (setup.front) ImageCapture.FLASH_MODE_SCREEN else ImageCapture.FLASH_MODE_ON
    }
    // CameraX drops zoom and torch whenever the camera restarts, so correct them each time it reports in.
    DisposableEffect(owner, setup.zoom, setup.flash) {
        val zoom = Observer<ZoomState> {
            val wanted = setup.zoom.toFloat().coerceIn(it.minZoomRatio, it.maxZoomRatio)
            if (abs(it.zoomRatio - wanted) > 0.01f) controller.setZoomRatio(wanted)
        }
        val torch = Observer<Int> {
            val wanted = setup.flash == Flash.LIGHT
            if ((it == TorchState.ON) != wanted && controller.cameraInfo?.hasFlashUnit() == true) controller.enableTorch(wanted)
        }
        controller.zoomState.observe(owner, zoom)
        controller.torchState.observe(owner, torch)
        onDispose {
            controller.zoomState.removeObserver(zoom)
            controller.torchState.removeObserver(torch)
        }
    }
    // Audible countdown: the screen is out of sight when shooting your own crown.
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }

    fun discard() {
        shotPath?.let { File(it).delete() }
        shotPath = null
    }

    fun shoot() {
        if (job != null) return
        job = scope.launch {
            try {
                for (n in setup.timer downTo 1) {
                    count = n
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 100)
                    delay(1000)
                }
                count = 0
                shotPath = controller.capture(context).path
                launch { shutter.snapTo(0.9f); shutter.animateTo(0f, tween(350)) }
                tone?.startTone(ToneGenerator.TONE_PROP_ACK, 200)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Could not take the photo: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                count = 0
                job = null
            }
        }
    }

    fun keep(shot: File) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                app.photos.keep(shot, angleId)
                saveSetup(context, angleId, setup)
                shotPath = null
                val done = photos.filter { it.day == today }.map { it.angleId }.toSet() + angleId
                nextAngle(angles.map { it.id }, angleId, done)?.let { angleId = it } ?: onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Could not save the photo: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                saving = false
            }
        }
    }

    BackHandler(enabled = shotPath != null) { if (!saving) discard() }

    val shot = shotPath?.let(::File)
    val anglePhotos = photos.filter { it.angleId == angleId } // newest first
    val overlay = when (setup.ghost) {
        Ghost.FIRST -> anglePhotos.lastOrNull()
        Ghost.LAST -> anglePhotos.firstOrNull()
        Ghost.OFF -> null
    }
    val mirrored = remember(overlay) { overlay != null && app.photos.isMirrored(overlay) }

    // A volume key takes the photo too: the button is hard to reach when shooting your own crown.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Scaffold(Modifier.focusRequester(focus).onPreviewKeyEvent {
        val volume = it.key == Key.VolumeUp || it.key == Key.VolumeDown
        if (volume && shot == null && it.type == KeyEventType.KeyDown) shoot()
        volume && shot == null
    }.focusable(), topBar = {
        TopAppBar(
            title = { Text(angles.firstOrNull { it.id == angleId }?.name.orEmpty()) },
            navigationIcon = { BackButton { if (shot == null) onDone() else if (!saving) discard() } },
        )
    }) { inner ->
        val doneToday = photos.filter { it.day == today }.map { it.angleId }.toSet()
        Column(Modifier.fillMaxSize().padding(inner), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                angles.forEach { angle ->
                    FilterChip(
                        angle.id == angleId, { angleId = angle.id },
                        { Text(if (angle.id in doneToday) "${angle.name} ✓" else angle.name) },
                        enabled = shot == null && job == null,
                    )
                }
            }
            Box(Modifier.weight(1f, fill = false).aspectRatio(3f / 4f).clipToBounds(), Alignment.Center) {
                AndroidView(
                    factory = {
                        PreviewView(it).apply {
                            keepScreenOn = true
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            setScreenFlashWindow(activity?.window)
                            this.controller = controller
                        }
                    },
                    Modifier.fillMaxSize(),
                )
                if (shot != null) {
                    AsyncImage(shot, "Photo to review", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else if (overlay != null) {
                    AsyncImage(
                        app.photos.file(overlay), null,
                        // The front preview is a mirror, so flip the overlay only when its photo was saved the other way round.
                        Modifier.fillMaxSize().graphicsLayer { scaleX = if (setup.front != mirrored) -1f else 1f },
                        contentScale = ContentScale.Crop, alpha = 0.35f,
                    )
                }
                AnimatedContent(
                    count,
                    transitionSpec = { (scaleIn(bouncy(), 1.6f) + fadeIn(tween(120))) togetherWith (scaleOut(tween(200), 0.5f) + fadeOut(tween(200))) },
                    label = "countdown",
                ) { if (it > 0) Text("$it", color = Color.White, style = MaterialTheme.typography.displayLarge, fontSize = 96.sp, lineHeight = 100.sp) }
                Canvas(Modifier.fillMaxSize()) { if (shutter.value > 0f) drawRect(Color.White, alpha = shutter.value) }
            }
            if (shot != null) {
                Row(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    OutlinedButton(::discard, enabled = !saving) { Text("Retake") }
                    GameButton("Keep", { keep(shot) }, enabled = !saving)
                }
            } else {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                        @Composable
                        fun tool(name: String, value: String, next: () -> CameraSetup) =
                            Tool(name, value, job == null, Modifier.weight(1f)) { setupCode = next().encode() }
                        tool("Camera", if (setup.front) "Front" else "Back") { setup.flipped() }
                        tool("Flash", setup.flash.label) { setup.nextFlash() }
                        tool("Zoom", "${setup.zoom}x") { setup.copy(zoom = if (setup.zoom == 1) 2 else 1) }
                        tool("Timer", if (setup.timer == 0) "Off" else "${setup.timer}s") {
                            setup.copy(timer = when (setup.timer) { 0 -> 3; 3 -> 10; else -> 0 })
                        }
                        tool("Overlay", setup.ghost.label) {
                            setup.copy(ghost = Ghost.entries[(setup.ghost.ordinal + 1) % Ghost.entries.size])
                        }
                    }
                    // Cancelling is offered only while counting down; a capture in progress must finish.
                    GameButton(
                        if (count > 0) "Cancel" else "Take photo",
                        { if (count > 0) job?.cancel() else shoot() },
                        enabled = job == null || count > 0,
                    )
                }
            }
        }
    }
}

/** A camera setting; each tap moves to its next value. */
@Composable
private fun Tool(name: String, value: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier, enabled, RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

private suspend fun CameraController.capture(context: Context): File {
    val file = File.createTempFile("shot", ".jpg", context.cacheDir)
    return suspendCancellableCoroutine { cont ->
        takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) = cont.resume(file)
                override fun onError(e: ImageCaptureException) {
                    file.delete()
                    cont.resumeWithException(e)
                }
            },
        )
    }
}
