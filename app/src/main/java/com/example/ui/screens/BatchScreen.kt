package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.R
import com.example.data.QrEntryEntity
import com.example.data.QrUserPreferences
import com.example.ui.BatchScanItem
import com.example.ui.BatchWebhookState
import com.example.ui.WebhookSubmittedPopup
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.util.HistoryExportFormat
import com.example.util.HistoryExporter
import com.example.util.QrCodeEngine
import com.example.util.QrSystemActions
import com.example.util.WebhookEngine
import com.example.util.WebhookPayloadContext
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchScreen(
    items: List<BatchScanItem>,
    savedScannedEntries: List<QrEntryEntity>,
    isActive: Boolean,
    preferences: QrUserPreferences,
    webhookTestState: BatchWebhookState,
    duplicateNotice: String?,
    submittedPopup: WebhookSubmittedPopup?,
    onBatchQrDecoded: (String) -> Unit,
    onToggleActive: () -> Unit,
    onClearSession: () -> Unit,
    onClearDuplicateNotice: () -> Unit,
    onClearSubmittedPopup: () -> Unit,
    onSaveBatchTitle: (String) -> Unit,
    onRetryWebhook: (BatchScanItem) -> Unit,
    onSaveWebhookConfig: (Boolean, String) -> Unit,
    onTestWebhook: (String) -> Unit,
    onClearTestState: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isTorchOn by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var canSwitchCamera by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var showWebhookSheet by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var pendingExportEntries by remember { mutableStateOf<List<QrEntryEntity>>(emptyList()) }
    var batchTitleDraft by remember { mutableStateOf(preferences.batchTitle) }
    var batchTitleHydrated by remember { mutableStateOf(preferences.batchTitle.isNotEmpty()) }
    val authorName = stringResource(R.string.app_author_name)
    val appVersion = BuildConfig.VERSION_NAME

    val saveBatchCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null && pendingExportEntries.isNotEmpty()) {
            val csv = HistoryExporter.serialize(
                pendingExportEntries,
                HistoryExportFormat.CSV,
                authorName,
                appVersion
            )
            val ok = HistoryExporter.writeToUri(context, uri, csv)
            val msg = if (ok) {
                context.getString(R.string.history_export_saved, "CSV")
            } else {
                context.getString(R.string.history_export_failed)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(preferences.batchTitle) {
        if (!batchTitleHydrated && preferences.batchTitle.isNotEmpty()) {
            batchTitleDraft = preferences.batchTitle
            batchTitleHydrated = true
        }
    }

    LaunchedEffect(duplicateNotice) {
        if (!duplicateNotice.isNullOrBlank()) {
            Toast.makeText(context, duplicateNotice, Toast.LENGTH_SHORT).show()
            onClearDuplicateNotice()
        }
    }

    LaunchedEffect(submittedPopup?.eventId) {
        if (submittedPopup != null) {
            delay(2000L)
            onClearSubmittedPopup()
        }
    }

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
    ) { granted -> hasCameraPermission = granted }

    val webhookConfigured = preferences.webhookEnabled && preferences.webhookTemplate.isNotBlank()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 14.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Batch Scan",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "${items.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = if (webhookConfigured) "Webhook ON" else "10m duplicate guard",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (webhookConfigured) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = {
                            onClearTestState()
                            showWebhookSheet = true
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("batch_webhook_setup_button")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_send),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Webhook")
                    }
                    if (items.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.testTag("batch_clear_session_button")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete_sweep),
                                contentDescription = stringResource(R.string.action_clear),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Batch Title input + title-based CSV Export button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = batchTitleDraft,
                    onValueChange = {
                        batchTitleDraft = it
                        onSaveBatchTitle(it)
                    },
                    placeholder = { Text("Batch title (saved with each scan)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    trailingIcon = {
                        if (batchTitleDraft.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    batchTitleDraft = ""
                                    onSaveBatchTitle("")
                                }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_overlay_close),
                                    contentDescription = stringResource(R.string.action_clear),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("batch_title_input")
                )
                FilledTonalButton(
                    onClick = { showExportSheet = true },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("batch_export_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = stringResource(R.string.batch_export_action),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.history_export_action),
                        maxLines = 1
                    )
                }
            }

            // Compact continuous camera viewport
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(212.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF071210))
            ) {
                if (hasCameraPermission) {
                    BatchCameraPreview(
                        isActive = isActive,
                        useFrontCamera = useFrontCamera,
                        onCameraAvailability = { hasFront, hasBack ->
                            canSwitchCamera = hasFront && hasBack
                            if (useFrontCamera && !hasFront) useFrontCamera = false
                        },
                        onCameraReady = { cam ->
                            cameraRef = cam
                            hasFlash = cam.cameraInfo.hasFlashUnit()
                            if (!hasFlash) isTorchOn = false
                        },
                        onQrDecoded = onBatchQrDecoded
                    )
                    BatchViewfinderCorners()

                    // Live status chip + Pause/Flash controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = if (isActive) Color(0xCC0B4F47) else Color(0xCC451A03),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { onToggleActive() }
                                .testTag("batch_pause_resume_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    painter = painterResource(if (isActive) R.drawable.ic_pause else R.drawable.ic_play),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isActive) "Scanning" else "Paused",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = if (useFrontCamera) MaterialTheme.colorScheme.primary else Color(0xCC11221F),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = canSwitchCamera) {
                                        if (isTorchOn) {
                                            cameraRef?.cameraControl?.enableTorch(false)
                                            isTorchOn = false
                                        }
                                        useFrontCamera = !useFrontCamera
                                    }
                                    .testTag("batch_camera_switch_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_camera_switch),
                                        contentDescription = stringResource(
                                            if (useFrontCamera) R.string.scan_back_camera
                                            else R.string.scan_front_camera
                                        ),
                                        tint = when {
                                            useFrontCamera -> MaterialTheme.colorScheme.onPrimary
                                            canSwitchCamera -> Color.White
                                            else -> Color.White.copy(alpha = 0.4f)
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (hasFlash) {
                                Surface(
                                    color = if (isTorchOn) Color(0xFFF59E0B) else Color(0xCC11221F),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            val next = !isTorchOn
                                            isTorchOn = next
                                            cameraRef?.cameraControl?.enableTorch(next)
                                        }
                                        .testTag("batch_flash_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(
                                                if (isTorchOn) R.drawable.ic_overlay_flash_on
                                                else R.drawable.ic_overlay_flash_off
                                            ),
                                            contentDescription = stringResource(
                                                if (isTorchOn) R.string.scan_flash_on else R.string.scan_flash_off
                                            ),
                                            tint = if (isTorchOn) Color(0xFF2B1700) else Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = stringResource(R.string.scan_camera_permission_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.scan_grant_permission))
                        }
                    }
                }
            }

            // Webhook status banner
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .clickable {
                        onClearTestState()
                        showWebhookSheet = true
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        painter = painterResource(if (webhookConfigured) R.drawable.ic_check_circle else R.drawable.ic_code),
                        contentDescription = null,
                        tint = if (webhookConfigured) SuccessGreen else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (webhookConfigured) {
                            val parsed = WebhookEngine.parseTemplate(
                                preferences.webhookTemplate,
                                WebhookPayloadContext("sample", "TEXT", 1)
                            ).getOrNull()
                            if (parsed != null) "${parsed.method} · ${parsed.url}" else "Webhook configured"
                        } else {
                            "Tap to configure cURL / JS template webhook (\${data})"
                        },
                        fontFamily = if (webhookConfigured) JetBrainsMonoFontFamily else null,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (webhookConfigured) "Edit" else "Setup",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Live Batch Scan feed
            if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painter = painterResource(R.drawable.ic_batch),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No scans yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Point at QR codes. Duplicates are skipped for 10 min.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items, key = { it.id }) { item ->
                        BatchItemCard(
                            item = item,
                            onCopy = { QrSystemActions.copyToClipboard(context, item.content) },
                            onRetry = { onRetryWebhook(item) }
                        )
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }

        // Compact 2-second popup shown only on HTTP 200 webhook responses
        AnimatedVisibility(
            visible = submittedPopup != null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .widthIn(max = 420.dp)
        ) {
            val popup = submittedPopup
            if (popup != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("webhook_submitted_popup")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check_circle),
                            contentDescription = null,
                            tint = SuccessGreen,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Data submitted · ${popup.statusLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = popup.data,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showWebhookSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var draftEnabled by remember(preferences.webhookEnabled) { mutableStateOf(preferences.webhookEnabled) }
        var draftTemplate by remember(preferences.webhookTemplate) { mutableStateOf(preferences.webhookTemplate) }

        val previewParsed = remember(draftTemplate) {
            if (draftTemplate.isBlank()) null
            else WebhookEngine.parseTemplate(
                draftTemplate,
                WebhookPayloadContext(data = "hello-qr", format = "TEXT", count = 1)
            )
        }

        ModalBottomSheet(
            onDismissRequest = { showWebhookSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Webhook Trigger",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Paste a URL or curl command using \${data} placeholders.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draftEnabled,
                        onCheckedChange = { draftEnabled = it },
                        modifier = Modifier.testTag("webhook_enable_switch")
                    )
                }

                // Template literal placeholder chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WebhookEngine.PLACEHOLDERS.forEach { token ->
                        SuggestionChip(
                            onClick = { draftTemplate += token },
                            label = {
                                Text(
                                    text = token,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = draftTemplate,
                    onValueChange = { draftTemplate = it },
                    placeholder = {
                        Text(
                            text = WebhookEngine.SAMPLE_TEMPLATE,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp
                        )
                    },
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    ),
                    minLines = 4,
                    maxLines = 7,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("webhook_template_input")
                )

                var showHelp by remember { mutableStateOf(true) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            QrSystemActions.readClipboardText(context)?.let { draftTemplate = it }
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Paste", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { draftTemplate = WebhookEngine.SAMPLE_TEMPLATE },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Load cURL", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showHelp = !showHelp },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("webhook_help_toggle")
                    ) {
                        Icon(painterResource(R.drawable.ic_info), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (showHelp) "Hide" else "Help", maxLines = 1)
                    }
                }

                if (showHelp) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webhook_help_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Variables",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = """
                                    ${'$'}{data}  QR text (URL-encoded / JSON-escaped)
                                    ${'$'}{title} Batch title
                                    ${'$'}{raw}   Unescaped QR text
                                    ${'$'}{format} URL, WIFI, TEXT, etc.
                                    ${'$'}{iso}   UTC ISO-8601 time
                                    ${'$'}{timestamp} Unix time (ms)
                                    ${'$'}{count} Batch scan #
                                    ${'$'}{device} Phone model
                                """.trimIndent(),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "GET: https://host/hook?code=\${data}&title=\${title}\n" +
                                    "cURL: -X, -H, -d/--data/--data-raw, smart quotes & \\ line breaks supported. Both http:// and https:// work.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Parsed preview
                if (previewParsed != null) {
                    previewParsed.onSuccess { req ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${req.method} · ${req.headers.size} header(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SuccessGreen
                                )
                                Text(
                                    text = req.url,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!req.body.isNullOrBlank()) {
                                    Text(
                                        text = req.body,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }.onFailure { err ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err.message ?: "Invalid template",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                // Live test webhook status
                when (webhookTestState) {
                    BatchWebhookState.Idle -> Unit
                    BatchWebhookState.Sending -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Sending test request…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is BatchWebhookState.Done -> {
                        val res = webhookTestState.result
                        Surface(
                            color = if (res.success) SuccessGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${res.displayStatus} · ${res.durationMs}ms",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (res.success) SuccessGreen else MaterialTheme.colorScheme.error
                                )
                                if (res.responsePreview.isNotBlank()) {
                                    Text(
                                        text = res.responsePreview,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onTestWebhook(draftTemplate) },
                        enabled = draftTemplate.isNotBlank() && webhookTestState != BatchWebhookState.Sending,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("webhook_test_button")
                    ) {
                        Text("Test")
                    }
                    Button(
                        onClick = {
                            onSaveWebhookConfig(draftEnabled, draftTemplate)
                            Toast.makeText(context, "Webhook saved", Toast.LENGTH_SHORT).show()
                            showWebhookSheet = false
                        },
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .testTag("webhook_save_button")
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear batch scans?") },
            text = { Text("This clears the current list and resets the 10-minute duplicate guard. Saved History entries stay untouched.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearSession()
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showExportSheet) {
        BatchExportSheet(
            savedScannedEntries = savedScannedEntries,
            activeBatchTitle = batchTitleDraft,
            onDismiss = { showExportSheet = false },
            onSaveCsv = { entries, titleFilter ->
                showExportSheet = false
                pendingExportEntries = entries
                saveBatchCsvLauncher.launch(
                    HistoryExporter.suggestedBatchFileName(titleFilter, HistoryExportFormat.CSV)
                )
            },
            onShareCsv = { entries, titleFilter ->
                showExportSheet = false
                HistoryExporter.shareExportFile(
                    context = context,
                    entries = entries,
                    format = HistoryExportFormat.CSV,
                    author = authorName,
                    appVersion = appVersion,
                    fileNameOverride = HistoryExporter.suggestedBatchFileName(titleFilter, HistoryExportFormat.CSV)
                )
            }
        )
    }
}

@Composable
private fun BatchItemCard(
    item: BatchScanItem,
    onCopy: () -> Unit,
    onRetry: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "#${item.sequenceNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = item.format,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item.title.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                when (val state = item.webhookState) {
                    BatchWebhookState.Idle -> Unit
                    BatchWebhookState.Sending -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text("Sending…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    is BatchWebhookState.Done -> {
                        val res = state.result
                        Surface(
                            color = if (res.success) SuccessGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    painter = painterResource(if (res.success) R.drawable.ic_check_circle else R.drawable.ic_error),
                                    contentDescription = null,
                                    tint = if (res.success) SuccessGreen else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (res.statusCode != null) {
                                        "${res.displayStatus} · ${res.durationMs}ms"
                                    } else {
                                        res.displayStatus
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (res.success) SuccessGreen else MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.content,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(10.dp)
                )
                IconButton(onClick = onCopy) {
                    Icon(
                        painter = painterResource(R.drawable.ic_content_copy),
                        contentDescription = stringResource(R.string.action_copy),
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (item.webhookState is BatchWebhookState.Done && !item.webhookState.result.success) {
                    IconButton(onClick = onRetry) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = "Retry",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchCameraPreview(
    isActive: Boolean,
    useFrontCamera: Boolean,
    onCameraAvailability: (hasFront: Boolean, hasBack: Boolean) -> Unit,
    onCameraReady: (Camera) -> Unit,
    onQrDecoded: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentActive by rememberUpdatedState(isActive)
    val currentOnDecoded by rememberUpdatedState(onQrDecoded)
    val currentOnAvailability by rememberUpdatedState(onCameraAvailability)
    val currentOnCameraReady by rememberUpdatedState(onCameraReady)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    DisposableEffect(lifecycleOwner, useFrontCamera) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                val hasFront = runCatching {
                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                }.getOrDefault(false)
                val hasBack = runCatching {
                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                }.getOrDefault(false)
                currentOnAvailability(hasFront, hasBack)

                val lensSelector = when {
                    useFrontCamera && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                    hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                    hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> CameraSelector.DEFAULT_BACK_CAMERA
                }

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val selector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(960, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    )
                    .build()
                val analyzer = ImageAnalysis.Builder()
                    .setResolutionSelector(selector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analyzer.setAnalyzer(executor) { imageProxy ->
                    try {
                        if (currentActive) {
                            val result = QrCodeEngine.decodeImageProxy(imageProxy)
                            if (!result.isNullOrBlank()) {
                                ContextCompat.getMainExecutor(context).execute {
                                    currentOnDecoded(result)
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }
                provider.unbindAll()
                val cam = provider.bindToLifecycle(
                    lifecycleOwner,
                    lensSelector,
                    preview,
                    analyzer
                )
                previewView.post {
                    if (previewView.width > 0 && previewView.height > 0) {
                        val center = previewView.meteringPointFactory.createPoint(
                            previewView.width / 2f,
                            previewView.height / 2f
                        )
                        val action = FocusMeteringAction.Builder(
                            center,
                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                        runCatching { cam.cameraControl.startFocusAndMetering(action) }
                    }
                }
                currentOnCameraReady(cam)
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching { future.get().unbindAll() }
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

@Composable
private fun BatchViewfinderCorners() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val boxSide = minOf(size.width, size.height) * 0.62f
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) / 2f - 10f
        val right = left + boxSide
        val bottom = top + boxSide
        val len = boxSide * 0.2f
        val color = Color(0xFF2DD4BF)
        val stroke = 6f

        drawLine(color, Offset(left, top), Offset(left + len, top), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, top), Offset(left, top + len), stroke, StrokeCap.Round)
        drawLine(color, Offset(right - len, top), Offset(right, top), stroke, StrokeCap.Round)
        drawLine(color, Offset(right, top), Offset(right, top + len), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, bottom - len), Offset(left, bottom), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, bottom), Offset(left + len, bottom), stroke, StrokeCap.Round)
        drawLine(color, Offset(right - len, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
        drawLine(color, Offset(right, bottom - len), Offset(right, bottom), stroke, StrokeCap.Round)
    }
}
