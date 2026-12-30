package app.yingjian.android

import androidx.camera.core.*
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

@Composable
internal fun TicketCamera(close: () -> Unit, captured: (File) -> Unit, failed: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val camera = remember { LifecycleCameraController(context) }
    val executor = remember { ContextCompat.getMainExecutor(context) }
    var shooting by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle, camera) {
        var active = true
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        val init = camera.initializationFuture
        init.addListener({
            if (active) {
                try {
                    init.get()
                    camera.cameraSelector = if (camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                        CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    camera.bindToLifecycle(lifecycle)
                    ready = true
                } catch (_: Exception) { failed() }
            }
        }, executor)
        onDispose { active = false; camera.unbind() }
    }
    fun shoot() {
        val file = try { File.createTempFile("paper-", ".jpg", context.cacheDir) }
            catch (_: Exception) { failed(); return }
        shooting = true
        try {
            camera.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) = captured(file)
                    override fun onError(exception: ImageCaptureException) { file.delete(); failed() }
                })
        } catch (_: Exception) { file.delete(); failed() }
    }
    Dialog(onDismissRequest = { if (!shooting) close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        val back = backProgress(enabled = !shooting, onBack = close)
        Column(Modifier.fillMaxSize().slideDownOnBack(back).background(Color.Black).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("将整张电影票放入取景框", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
            AndroidView({ viewContext -> PreviewView(viewContext).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FIT_CENTER
                controller = camera
            } }, Modifier.weight(1f).fillMaxWidth().testTag("cameraPreview"))
            Box(Modifier.fillMaxWidth().height(112.dp), contentAlignment = Alignment.Center) {
                TextButton(close, Modifier.align(Alignment.CenterStart).padding(start = 12.dp), enabled = !shooting,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                    Text("取消")
                }
                Box(Modifier.size(76.dp).border(3.dp, Color.White, CircleShape).padding(6.dp)
                    .clip(CircleShape).background(if (ready && !shooting) Color.White else Color.Gray)
                    .semantics { contentDescription = "拍摄" }.testTag("shutter")
                    .clickable(interactionSource = null, indication = ripple(color = Color.Black), enabled = ready && !shooting) { shoot() })
            }
        }
    }
}
