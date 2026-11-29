package io.github.serogee.hive.ui.rooms

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import io.github.serogee.hive.core.api.JoinLink
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.common.HiveIconButton
import io.github.serogee.hive.ui.theme.HEXAGON_RATIO
import io.github.serogee.hive.ui.theme.HexagonShape
import io.github.serogee.hive.ui.theme.Honey
import java.util.concurrent.Executors

/** Shown when a scanned QR code is not a Hive join link. */
const val NOT_A_SESSION = "This QR code is not a Hive session."

/**
 * Scans the QR code in a Host's lobby with the back camera. The bundled ML Kit scanner reads it on the
 * phone, also without internet. A valid code goes to [onScanned] once.
 */
@Composable
fun ScanScreen(onScanned: (JoinLink) -> Unit, onTypeCode: () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var asked by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (allowed) Color.Black else MaterialTheme.colorScheme.background),
    ) {
        when {
            allowed -> CameraScanner(onScanned, onTypeCode)
            asked -> CameraDenied(
                onAskAgain = { permission.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                onTypeCode = onTypeCode,
            )
        }
    }
}

@Composable
private fun CameraDenied(onAskAgain: () -> Unit, onOpenSettings: () -> Unit, onTypeCode: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text("Hive cannot use the camera", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Hive uses the camera only to read the QR code in the Host's lobby. Allow the camera to scan, or type the code instead.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HiveButton("Allow the camera", onClick = onAskAgain, modifier = Modifier.fillMaxWidth())
        HiveButton("Open app settings", onClick = onOpenSettings, modifier = Modifier.fillMaxWidth(), style = HiveButtonStyle.SECONDARY)
        HiveButton("Type the code instead", onClick = onTypeCode, modifier = Modifier.fillMaxWidth(), style = HiveButtonStyle.SECONDARY)
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraScanner(onScanned: (JoinLink) -> Unit, onTypeCode: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val scanned by rememberUpdatedState(onScanned)

    // ML Kit calls back on the main thread, so the state changes here are safe.
    val onCode: (String) -> Unit = { raw ->
        if (!done) {
            val link = JoinLink.parse(raw)
            if (link != null) {
                done = true
                scanned(link)
            } else {
                invalid = true
            }
        }
    }
    val latestOnCode by rememberUpdatedState(onCode)

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        providerFuture.addListener({
            val cameras = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
            provider = cameras
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val image = proxy.image
                if (image == null) {
                    proxy.close()
                    return@setAnalyzer
                }
                scanner.process(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let { latestOnCode(it) } }
                    .addOnCompleteListener { proxy.close() }
            }
            cameras.unbindAll()
            camera = runCatching {
                cameras.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.getOrNull()
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            scanner.close()
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

    // The honeycomb frame shows where to hold the code.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .width(240.dp)
                .height((240 / HEXAGON_RATIO).dp)
                .border(4.dp, Honey, HexagonShape),
        )
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HiveIconButton(Icons.Outlined.Close, "Close", onTypeCode)
            if (camera?.cameraInfo?.hasFlashUnit() == true) {
                HiveIconButton(
                    if (torchOn) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn,
                    if (torchOn) "Turn the light off" else "Turn the light on",
                    onClick = {
                        torchOn = !torchOn
                        camera?.cameraControl?.enableTorch(torchOn)
                    },
                )
            }
        }
        Box(Modifier.weight(1f))
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Point the camera at the QR code in the Host's lobby.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (invalid) {
                Text(
                    NOT_A_SESSION,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Honey,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            HiveButton("Type the code instead", onClick = onTypeCode, modifier = Modifier.fillMaxWidth(), style = HiveButtonStyle.SECONDARY)
        }
    }
}
