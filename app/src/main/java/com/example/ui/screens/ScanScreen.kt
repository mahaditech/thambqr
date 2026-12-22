package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.util.concurrent.TimeUnit
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.ScanResultState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ScannerScrim
import com.example.ui.theme.SuccessGreen
import com.example.util.QrCodeEngine
import com.example.util.QrSystemActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    autoCopyEnabled: Boolean,
    isOverlayRunning: Boolean,
    latestScan: ScanResultState?,
    onQrDecoded: (String, Boolean) -> Unit,
    onDismissScan: () -> Unit,
    onToggleAutoCopy: (Boolean) -> Unit,
    onToggleOverlay: () -> Unit,
    onShowQrOverlay: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isTorchOn by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var canSwitchCamera by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    // Re-check camera permission when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            val source = ImageDecoder.createSource(context.contentResolver, uri)
                            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                decoder.isMutableRequired = true
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                        }
                        QrCodeEngine.decodeBitmap(bitmap)
                    }.getOrNull()
                }
                if (!decoded.isNullOrBlank()) {
                    onQrDecoded(decoded, true)
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.scan_no_qr_in_image),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06100E))
    ) {
        if (hasCameraPermission) {
            CameraPreviewWithAnalyzer(
                isPaused = latestScan != null,
                useFrontCamera = useFrontCamera,
                onCameraAvailability = { hasFront, hasBack ->
                    canSwitchCamera = hasFront && hasBack
                    if (useFrontCamera && !hasFront) useFrontCamera = false
                },
                onCameraReady = { camera ->
                    boundCamera = camera
                    hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                    if (!hasFlashUnit) isTorchOn = false
                },
                onQrDetected = { decoded -> onQrDecoded(decoded, false) }
            )
            ScannerReticleOverlay()
        } else {
            CameraPermissionFallback(
                onRequestCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                onPickImage = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )
        }

        // Top controls bar (respects status bar inset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = Color(0xB3091715),
                shape = RoundedCornerShape(50),
                modifier = Modifier.height(48.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_overlay_scan),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.scan_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = if (autoCopyEnabled) Color(0xCC0B4F47) else Color(0xB3091715),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { onToggleAutoCopy(!autoCopyEnabled) }
                        .testTag("scan_autocopy_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_content_copy),
                            contentDescription = null,
                            tint = if (autoCopyEnabled) Color(0xFF99F6E4) else Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (autoCopyEnabled) "Auto" else "Manual",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }

                Surface(
                    color = if (isOverlayRunning) MaterialTheme.colorScheme.primary else Color(0xB3091715),
                    shape = CircleShape,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onToggleOverlay() }
                        .testTag("scan_overlay_toggle")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_layers),
                            contentDescription = stringResource(R.string.overlay_title),
                            tint = if (isOverlayRunning) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // Bottom camera controls: Flash + Gallery Picker + hint
        if (hasCameraPermission) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    color = Color(0xA6081412),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = stringResource(R.string.scan_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Flash / Torch toggle
                    Surface(
                        color = if (isTorchOn) Color(0xFFF59E0B) else Color(0xCC11221F),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(54.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = hasFlashUnit) {
                                val next = !isTorchOn
                                isTorchOn = next
                                boundCamera?.cameraControl?.enableTorch(next)
                            }
                            .testTag("scan_flash_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(if (isTorchOn) R.drawable.ic_overlay_flash_on else R.drawable.ic_overlay_flash_off),
                                contentDescription = stringResource(
                                    if (isTorchOn) R.string.scan_flash_on else R.string.scan_flash_off
                                ),
                                tint = if (isTorchOn) Color(0xFF2B1700) else Color.White.copy(
                                    alpha = if (hasFlashUnit) 1f else 0.45f
                                ),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isTorchOn) "ON" else "Flash",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                color = if (isTorchOn) Color(0xFF2B1700) else Color.White.copy(
                                    alpha = if (hasFlashUnit) 1f else 0.45f
                                )
                            )
                        }
                    }

                    // Front / Back camera switch toggle
                    Surface(
                        color = if (useFrontCamera) MaterialTheme.colorScheme.primary else Color(0xCC11221F),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canSwitchCamera) {
                                if (isTorchOn) {
                                    boundCamera?.cameraControl?.enableTorch(false)
                                    isTorchOn = false
                                }
                                useFrontCamera = !useFrontCamera
                            }
                            .testTag("scan_camera_switch_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_camera_switch),
                                contentDescription = stringResource(
                                    if (useFrontCamera) R.string.scan_back_camera else R.string.scan_front_camera
                                ),
                                tint = when {
                                    useFrontCamera -> MaterialTheme.colorScheme.onPrimary
                                    canSwitchCamera -> Color.White
                                    else -> Color.White.copy(alpha = 0.4f)
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Scan from image (Android Photo Picker — zero storage permission!)
                    Surface(
                        color = Color(0xCC11221F),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(54.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .testTag("scan_gallery_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_photo_library),
                                contentDescription = stringResource(R.string.scan_pick_image),
                                tint = Color(0xFF5EEAD4),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Gallery",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    if (latestScan != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissScan,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scan_result_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = latestScan.format,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (latestScan.autoCopied) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = SuccessGreen.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_check_circle),
                                contentDescription = null,
                                tint = SuccessGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.scan_copied_badge),
                                style = MaterialTheme.typography.labelMedium,
                                color = SuccessGreen
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val parsedContact = remember(latestScan.content) {
                    QrCodeEngine.parseContactPayload(latestScan.content)
                }

                if (parsedContact != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (parsedContact.name.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_person_add),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = parsedContact.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            if (parsedContact.phone.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_phone),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = parsedContact.phone,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            QrSystemActions.openPayload(
                                                context,
                                                "tel:${Uri.encode(parsedContact.phone)}"
                                            )
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("scan_result_call_button")
                                    ) {
                                        Text(stringResource(R.string.action_call))
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                QrSystemActions.saveContact(
                                    context,
                                    parsedContact.name,
                                    parsedContact.phone
                                )
                            },
                            modifier = Modifier
                                .weight(1.25f)
                                .height(48.dp)
                                .testTag("scan_result_save_contact_button")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_person_add),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_save_contact), maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                val copyValue = buildString {
                                    if (parsedContact.name.isNotBlank()) append(parsedContact.name)
                                    if (parsedContact.name.isNotBlank() && parsedContact.phone.isNotBlank()) append("\n")
                                    if (parsedContact.phone.isNotBlank()) append(parsedContact.phone)
                                }.ifBlank { latestScan.content }
                                QrSystemActions.copyToClipboard(context, copyValue)
                            },
                            modifier = Modifier
                                .weight(0.95f)
                                .height(48.dp)
                                .testTag("scan_result_copy_button")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_content_copy),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_copy), maxLines = 1)
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = latestScan.content,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(16.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { QrSystemActions.openPayload(context, latestScan.content) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_result_open_button")
                        ) {
                            Icon(painter = painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_open))
                        }
                        FilledTonalButton(
                            onClick = { QrSystemActions.copyToClipboard(context, latestScan.content) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_result_copy_button")
                        ) {
                            Icon(painter = painterResource(R.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_copy))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { QrSystemActions.shareText(context, latestScan.content) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("scan_result_share_button")
                    ) {
                        Icon(painter = painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_share))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismissScan()
                            onShowQrOverlay(latestScan.content)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("scan_result_overlay_button")
                    ) {
                        Icon(painter = painterResource(R.drawable.ic_layers), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Overlay")
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewWithAnalyzer(
    isPaused: Boolean,
    useFrontCamera: Boolean,
    onCameraAvailability: (hasFront: Boolean, hasBack: Boolean) -> Unit,
    onCameraReady: (Camera) -> Unit,
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentIsPaused by rememberUpdatedState(isPaused)
    val currentOnQrDetected by rememberUpdatedState(onQrDetected)
    val currentOnAvailability by rememberUpdatedState(onCameraAvailability)
    val currentOnCameraReady by rememberUpdatedState(onCameraReady)
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(Unit) {
        onDispose { analyzerExecutor.shutdown() }
    }

    DisposableEffect(lifecycleOwner, useFrontCamera) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                val hasFront = runCatching {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                }.getOrDefault(false)
                val hasBack = runCatching {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                }.getOrDefault(false)
                currentOnAvailability(hasFront, hasBack)

                val selector = when {
                    useFrontCamera && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                    hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                    hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> CameraSelector.DEFAULT_BACK_CAMERA
                }

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(960, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
                val analyzer = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analyzer.setAnalyzer(analyzerExecutor) { imageProxy ->
                    try {
                        if (!currentIsPaused) {
                            val result = QrCodeEngine.decodeImageProxy(imageProxy)
                            if (!result.isNullOrBlank()) {
                                ContextCompat.getMainExecutor(context).execute {
                                    currentOnQrDetected(result)
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    analyzer
                )
                cameraRef = camera
                // Enable continuous center-weighted auto-focus for crisp fast QR lock
                previewView.post {
                    if (previewView.width > 0 && previewView.height > 0) {
                        val centerPoint = previewView.meteringPointFactory.createPoint(
                            previewView.width / 2f,
                            previewView.height / 2f
                        )
                        val action = FocusMeteringAction.Builder(
                            centerPoint,
                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                        runCatching { camera.cameraControl.startFocusAndMetering(action) }
                    }
                }
                currentOnCameraReady(camera)
            }
        }
        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            cameraRef = null
            runCatching { cameraProviderFuture.get().unbindAll() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val cam = cameraRef ?: return@detectTapGestures
                    val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                        .setAutoCancelDuration(2, TimeUnit.SECONDS)
                        .build()
                    runCatching { cam.cameraControl.startFocusAndMetering(action) }
                }
            }
    )
}

@Composable
private fun ScannerReticleOverlay() {
    val infiniteTransition = rememberInfiniteTransition(label = "laser_beam")
    val beamProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "beam_y"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val frameSize = (minOf(size.width, size.height) * 0.68f).coerceAtMost(840f)
        val left = (size.width - frameSize) / 2f
        val top = (size.height - frameSize) / 2f - 40f
        val right = left + frameSize
        val bottom = top + frameSize
        val cornerRadius = 38f

        val cutoutPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top, right, bottom),
                    cornerRadius = CornerRadius(cornerRadius, cornerRadius)
                )
            )
        }

        clipPath(cutoutPath, clipOp = ClipOp.Difference) {
            drawRect(ScannerScrim)
        }

        // Animated glowing teal laser line inside reticle
        val beamY = top + 28f + (frameSize - 56f) * beamProgress
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color(0xFF2DD4BF), Color(0xFF99F6E4), Color(0xFF2DD4BF), Color.Transparent),
                startX = left + 20f,
                endX = right - 20f
            ),
            start = Offset(left + 20f, beamY),
            end = Offset(right - 20f, beamY),
            strokeWidth = 6f,
            cap = StrokeCap.Round
        )

        // Crisp rounded corner brackets
        val bracketColor = Color(0xFF2DD4BF)
        val stroke = Stroke(width = 10f, cap = StrokeCap.Round)
        val len = frameSize * 0.16f

        // Top-left
        drawPath(Path().apply {
            moveTo(left, top + len)
            lineTo(left, top + cornerRadius)
            quadraticTo(left, top, left + cornerRadius, top)
            lineTo(left + len, top)
        }, color = bracketColor, style = stroke)
        // Top-right
        drawPath(Path().apply {
            moveTo(right - len, top)
            lineTo(right - cornerRadius, top)
            quadraticTo(right, top, right, top + cornerRadius)
            lineTo(right, top + len)
        }, color = bracketColor, style = stroke)
        // Bottom-left
        drawPath(Path().apply {
            moveTo(left, bottom - len)
            lineTo(left, bottom - cornerRadius)
            quadraticTo(left, bottom, left + cornerRadius, bottom)
            lineTo(left + len, bottom)
        }, color = bracketColor, style = stroke)
        // Bottom-right
        drawPath(Path().apply {
            moveTo(right - len, bottom)
            lineTo(right - cornerRadius, bottom)
            quadraticTo(right, bottom, right, bottom - cornerRadius)
            lineTo(right, bottom - len)
        }, color = bracketColor, style = stroke)
    }
}

@Composable
private fun CameraPermissionFallback(
    onRequestCamera: () -> Unit,
    onPickImage: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1F1D), Color(0xFF07110F))
                )
            )
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                color = Color(0xFF0F3A35),
                shape = CircleShape,
                modifier = Modifier.size(88.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_camera),
                        contentDescription = null,
                        tint = Color(0xFF2DD4BF),
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = stringResource(R.string.scan_camera_permission_title),
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.scan_camera_permission_body),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFAAC7C2),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onRequestCamera,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF2DD4BF),
                    contentColor = Color(0xFF003730)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("grant_camera_permission_button")
            ) {
                Text(stringResource(R.string.scan_grant_permission), fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onPickImage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("fallback_gallery_scan_button")
            ) {
                Icon(painter = painterResource(R.drawable.ic_photo_library), contentDescription = null, tint = Color(0xFF5EEAD4), modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.scan_pick_image), color = Color.White)
            }
        }
    }
}
